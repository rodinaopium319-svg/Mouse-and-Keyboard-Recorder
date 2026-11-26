package com.example.engine

import android.view.KeyEvent
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.TimingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

enum class TypingEngineState {
    IDLE,
    RUNNING,
    PAUSED,
    STOPPED,
    COMPLETED,
    CONNECTION_LOST
}

data class FastTypingSnapshot(
    val state: TypingEngineState = TypingEngineState.IDLE,
    val currentCommandIndex: Int = 0,
    val totalCommands: Int = 0,
    val graphemeUnitsExecuted: Int = 0,
    val messagesSentCount: Int = 0,
    val imeCallCount: Int = 0,
    val accessibilityCallCount: Int = 0,
    val executionPathLabel: String = "Idle",
    val stoppedReason: String? = null,
    val metrics: PlaybackBenchmarkMetrics = PlaybackBenchmarkMetrics()
)

/**
 * RSMKFastTypingEngine: Hybrid IME + Grapheme Cluster character-by-character execution engine.
 *
 * Adapted from Arabic SwiftKey Auto Typer's AutoTyperEngine and integrated cleanly with RSMK:
 * - Splits text cleanly into Unicode Grapheme Clusters via GraphemeClusterer (no UTF-16 breaking).
 * - Dispatches every Grapheme Cluster independently via InputConnection.commitText(grapheme, 1)
 *   with zero word merging / zero smart batching / zero repeated-character collapsing.
 * - Preserves real key events (KeyDown/KeyUp, Shortcuts, Enter vs Shift+Enter) on a separate path.
 * - Locks onto target (packageName, fieldId) and monitors InputConnection readiness per step so focus
 *   loss or app switches stop execution safely instead of typing into an unintended field.
 * - Uses nanosecond deadline tracking via RsmkSpeedManager (live mid-run speed updates + pause/resume
 *   without losing exact queue position).
 */
class RSMKFastTypingEngine(
    val speedManager: RsmkSpeedManager = RsmkSpeedManager(),
    private val nanoClock: () -> Long = { System.nanoTime() },
    private val delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val playbackDispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    private val scope = CoroutineScope(SupervisorJob() + playbackDispatcher)
    private val _snapshot = MutableStateFlow(FastTypingSnapshot())
    val snapshot: StateFlow<FastTypingSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var liveSettings: MacroPlaybackSettings = MacroPlaybackSettings()

    @Volatile
    private var desiredPlaybackStatus: PlaybackStatus = PlaybackStatus.IDLE

    private var activeJob: Job? = null
    private var pausedAtCommandIndex: Int = 0
    private var queuedCommands: List<KeyboardCommand> = emptyList()

    fun updateLiveSettings(settings: MacroPlaybackSettings) {
        liveSettings = settings
    }

    /**
     * Standalone coroutine-managed playback with queue preservation across Pause / Resume / Stop.
     */
    fun startTyping(
        commands: List<KeyboardCommand>,
        settings: MacroPlaybackSettings,
        startFromIndex: Int = 0,
        imeTargetProvider: () -> ImeTextTarget?,
        accBridge: AccessibilityEventBridge? = null,
        onInAppFallback: ((KeyboardCommand) -> Unit)? = null,
        requireActiveInputConnection: Boolean = true
    ) {
        activeJob?.cancel()
        val normalized = GraphemeClusterer.normalizeCommandsToGraphemes(commands)
        queuedCommands = normalized
        liveSettings = settings
        if (normalized.isEmpty()) {
            _snapshot.value = FastTypingSnapshot(
                state = TypingEngineState.COMPLETED,
                totalCommands = 0
            )
            return
        }

        pausedAtCommandIndex = startFromIndex.coerceIn(0, normalized.size)
        desiredPlaybackStatus = PlaybackStatus.PLAYING
        launchFromIndex(
            commands = normalized,
            startIndex = pausedAtCommandIndex,
            imeTargetProvider = imeTargetProvider,
            accBridge = accBridge,
            onInAppFallback = onInAppFallback,
            requireActiveInputConnection = requireActiveInputConnection
        )
    }

    fun pauseTyping() {
        if (desiredPlaybackStatus == PlaybackStatus.PLAYING) {
            desiredPlaybackStatus = PlaybackStatus.PAUSED
            _snapshot.value = _snapshot.value.copy(state = TypingEngineState.PAUSED)
        }
    }

    fun resumeTyping(
        imeTargetProvider: (() -> ImeTextTarget?)? = null,
        accBridge: AccessibilityEventBridge? = null,
        onInAppFallback: ((KeyboardCommand) -> Unit)? = null,
        requireActiveInputConnection: Boolean = true
    ) {
        if (desiredPlaybackStatus == PlaybackStatus.PAUSED) {
            desiredPlaybackStatus = PlaybackStatus.PLAYING
            if (activeJob?.isActive != true && imeTargetProvider != null && pausedAtCommandIndex < queuedCommands.size) {
                launchFromIndex(
                    commands = queuedCommands,
                    startIndex = pausedAtCommandIndex,
                    imeTargetProvider = imeTargetProvider,
                    accBridge = accBridge,
                    onInAppFallback = onInAppFallback,
                    requireActiveInputConnection = requireActiveInputConnection
                )
            } else {
                _snapshot.value = _snapshot.value.copy(state = TypingEngineState.RUNNING)
            }
        }
    }

    fun stopTyping() {
        desiredPlaybackStatus = PlaybackStatus.IDLE
        activeJob?.cancel()
        activeJob = null
        pausedAtCommandIndex = 0
        _snapshot.value = _snapshot.value.copy(
            state = TypingEngineState.STOPPED,
            metrics = _snapshot.value.metrics.copy(isRunning = false)
        )
    }

    private fun launchFromIndex(
        commands: List<KeyboardCommand>,
        startIndex: Int,
        imeTargetProvider: () -> ImeTextTarget?,
        accBridge: AccessibilityEventBridge?,
        onInAppFallback: ((KeyboardCommand) -> Unit)?,
        requireActiveInputConnection: Boolean
    ) {
        activeJob = scope.launch {
            try {
                val subList = if (startIndex == 0) commands else commands.subList(startIndex, commands.size)
                val result = executePass(
                    commands = subList,
                    readPlaybackStatus = { desiredPlaybackStatus },
                    readSettings = { liveSettings },
                    nanoClock = nanoClock,
                    delayProvider = delayProvider,
                    imeTargetProvider = imeTargetProvider,
                    accBridge = accBridge,
                    onInAppFallback = onInAppFallback,
                    requireActiveInputConnection = requireActiveInputConnection,
                    onProgressUpdate = { idx, _, _, metrics ->
                        val absCompleted = startIndex + metrics.completedCommands
                        pausedAtCommandIndex = startIndex + idx
                        val curSnap = _snapshot.value
                        val nextState = if (desiredPlaybackStatus == PlaybackStatus.PAUSED) {
                            TypingEngineState.PAUSED
                        } else {
                            TypingEngineState.RUNNING
                        }
                        _snapshot.value = curSnap.copy(
                            state = nextState,
                            currentCommandIndex = startIndex + idx,
                            totalCommands = commands.size,
                            graphemeUnitsExecuted = metrics.graphemeUnitsExecuted,
                            messagesSentCount = metrics.messagesSentCount,
                            imeCallCount = metrics.imeCallCount,
                            accessibilityCallCount = metrics.accessibilityCallCount,
                            executionPathLabel = metrics.executionPathLabel,
                            metrics = metrics.copy(
                                completedCommands = absCompleted,
                                totalCommands = commands.size
                            )
                        )
                    }
                )
                if (result == null) {
                    _snapshot.value = _snapshot.value.copy(
                        state = TypingEngineState.STOPPED,
                        metrics = _snapshot.value.metrics.copy(isRunning = false)
                    )
                } else if (result.stoppedReason != null) {
                    desiredPlaybackStatus = PlaybackStatus.IDLE
                    pausedAtCommandIndex = (startIndex + result.completedCommands).coerceAtMost(commands.size)
                    _snapshot.value = FastTypingSnapshot(
                        state = TypingEngineState.CONNECTION_LOST,
                        currentCommandIndex = pausedAtCommandIndex,
                        totalCommands = commands.size,
                        graphemeUnitsExecuted = result.graphemeUnitsExecuted,
                        messagesSentCount = result.messagesSentCount,
                        imeCallCount = result.imeCallCount,
                        accessibilityCallCount = result.accessibilityCallCount,
                        executionPathLabel = result.executionPathLabel,
                        stoppedReason = result.stoppedReason,
                        metrics = result
                    )
                } else {
                    desiredPlaybackStatus = PlaybackStatus.IDLE
                    pausedAtCommandIndex = commands.size
                    _snapshot.value = FastTypingSnapshot(
                        state = TypingEngineState.COMPLETED,
                        currentCommandIndex = commands.size,
                        totalCommands = commands.size,
                        graphemeUnitsExecuted = result.graphemeUnitsExecuted,
                        messagesSentCount = result.messagesSentCount,
                        imeCallCount = result.imeCallCount,
                        accessibilityCallCount = result.accessibilityCallCount,
                        executionPathLabel = result.executionPathLabel,
                        metrics = result
                    )
                }
            } catch (_: CancellationException) {
                _snapshot.value = _snapshot.value.copy(
                    state = TypingEngineState.STOPPED,
                    metrics = _snapshot.value.metrics.copy(isRunning = false)
                )
            }
        }
    }

    companion object {
        /**
         * Executes a single pass over [commands] strictly Grapheme-Cluster-by-Grapheme-Cluster.
         *
         * Can be driven either via Hybrid IME (`imeTargetProvider` + optional `accBridge`) OR via
         * an explicit test/callback dispatcher (`onStepDispatch` / `onStepDispatchWithPath`).
         */
        suspend fun executePass(
            commands: List<KeyboardCommand>,
            speedManager: RsmkSpeedManager = RsmkSpeedManager(),
            readPlaybackStatus: () -> PlaybackStatus,
            readSettings: () -> MacroPlaybackSettings,
            nanoClock: () -> Long,
            delayProvider: suspend (Long) -> Unit,
            imeTargetProvider: (() -> ImeTextTarget?)? = null,
            accBridge: AccessibilityEventBridge? = null,
            onInAppFallback: ((KeyboardCommand) -> Unit)? = null,
            requireActiveInputConnection: Boolean = false,
            waitForPostSendClear: (suspend () -> Unit)? = null,
            onStepDispatch: ((KeyboardCommand, MacroPlaybackSettings) -> Unit)? = null,
            onStepDispatchWithPath: ((KeyboardCommand, MacroPlaybackSettings) -> String)? = null,
            onProgressUpdate: (Int, String, MacroPlaybackSettings, PlaybackBenchmarkMetrics) -> Unit = { _, _, _, _ -> }
        ): PlaybackBenchmarkMetrics? {
            if (commands.isEmpty()) return null
            val normalizedCommands = GraphemeClusterer.normalizeCommandsToGraphemes(commands)
            if (normalizedCommands.isEmpty()) return null

            val initialSettings = readSettings()
            val passRef1xMs = speedManager.computeReference1xMs(normalizedCommands, initialSettings)
            val initialExpectedTargetMs = speedManager.computeExpectedTargetMs(normalizedCommands, initialSettings)

            onProgressUpdate(
                0,
                normalizedCommands.first().keyLabel,
                initialSettings,
                PlaybackBenchmarkMetrics(
                    requestedMultiplierX = if (speedManager.isCustomDelayMode(initialSettings)) 1.0f else initialSettings.speedMultiplier(),
                    isCustomDelayMode = speedManager.isCustomDelayMode(initialSettings),
                    reference1xDurationMs = passRef1xMs,
                    expectedTargetDurationMs = initialExpectedTargetMs,
                    actualElapsedMs = 0L,
                    actualAchievedMultiplierX = 0f,
                    completedCommands = 0,
                    totalCommands = normalizedCommands.size,
                    messagesSentCount = 0,
                    avgMsPerKey = 0f,
                    graphemeUnitsExecuted = 0,
                    imeCallCount = 0,
                    accessibilityCallCount = 0,
                    executionPathLabel = "Starting",
                    isRunning = true,
                    lastPassTimestampMs = System.currentTimeMillis()
                )
            )

            val passStartNs = nanoClock()
            val deadlineClock = RsmkSpeedManager.DeadlineClock(passStartNs)
            var partialRef1xMs = 0L
            var lastUiProgressUpdateNs = 0L

            var graphemeUnitsExecuted = 0
            var messagesSentCount = 0
            var imeCallCount = 0
            var accessibilityCallCount = 0
            var lastDispatchedWasSend = false
            var lastPreSendText: String? = null
            var lastExecPath = "Idle"

            // Field-lock identity captured from initial valid InputConnection (AutoTyperEngine safety)
            var lockedPackageName = ""
            var lockedFieldId = 0
            var hadImeLock = false

            for (index in normalizedCommands.indices) {
                coroutineContext.ensureActive()

                if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    val pauseStartNs = nanoClock()
                    while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                        delayProvider(40L)
                    }
                    deadlineClock.addPausedNanos((nanoClock() - pauseStartNs).coerceAtLeast(0L))
                }
                if (readPlaybackStatus() != PlaybackStatus.PLAYING) {
                    return null
                }

                val cmd = normalizedCommands[index]
                val stepSettings = readSettings()
                partialRef1xMs += stepSettings.effectiveBaseDelayMs(cmd.delayBeforeMs)

                val stepDelayMs = speedManager.computeStepDelayDoubleMs(cmd, stepSettings)
                val waitMsNeeded = deadlineClock.scheduleNextStep(stepDelayMs, nanoClock())

                if (waitMsNeeded > 0L) {
                    val ok = waitRespectingPauseAndCancel(
                        totalMs = waitMsNeeded,
                        readPlaybackStatus = readPlaybackStatus,
                        nanoClock = nanoClock,
                        delayProvider = delayProvider
                    ) { pausedDeltaNs ->
                        deadlineClock.addPausedNanos(pausedDeltaNs)
                    }
                    if (!ok) return null
                }

                // Wait for composer clear ONLY right after a Send action so message N+1 never loses char 1
                if (lastDispatchedWasSend && cmd.type != KeyActionType.DELAY) {
                    if (waitForPostSendClear != null) {
                        waitForPostSendClear()
                    } else if (imeTargetProvider != null) {
                        RsmkEditorSendHandler.awaitPostSendClear(
                            imeTargetProvider = imeTargetProvider,
                            accBridge = accBridge,
                            preSendText = lastPreSendText,
                            delayProvider = delayProvider,
                            isPlaying = { readPlaybackStatus() == PlaybackStatus.PLAYING }
                        )
                    }
                }

                if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    val pauseStartNs = nanoClock()
                    while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                        delayProvider(40L)
                    }
                    deadlineClock.addPausedNanos((nanoClock() - pauseStartNs).coerceAtLeast(0L))
                }
                if (readPlaybackStatus() != PlaybackStatus.PLAYING) return null

                var isSendCmd = false
                if (onStepDispatchWithPath != null) {
                    lastExecPath = onStepDispatchWithPath(cmd, stepSettings)
                    isSendCmd = RsmkEditorSendHandler.isSendActionCommand(cmd, stepSettings)
                    if (cmd.type == KeyActionType.TEXT_CHAR || (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.modifiers == 0)) {
                        graphemeUnitsExecuted++
                    }
                } else if (onStepDispatch != null) {
                    onStepDispatch(cmd, stepSettings)
                    lastExecPath = "Key-by-Key"
                    isSendCmd = RsmkEditorSendHandler.isSendActionCommand(cmd, stepSettings)
                    if (cmd.type == KeyActionType.TEXT_CHAR || (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.modifiers == 0)) {
                        graphemeUnitsExecuted++
                    }
                } else {
                    // Hybrid execution path: Text via ImeTextTarget.commitText(grapheme, 1), UI/Send via separated General handler
                    val stepResult = dispatchHybridStep(
                        cmd = cmd,
                        settings = stepSettings,
                        imeTargetProvider = imeTargetProvider,
                        accBridge = accBridge,
                        onInAppFallback = onInAppFallback,
                        lockedPackageName = lockedPackageName,
                        lockedFieldId = lockedFieldId,
                        hadImeLock = hadImeLock,
                        requireActiveInputConnection = requireActiveInputConnection,
                        delayProvider = delayProvider,
                        onImeLocked = { pkg, fId ->
                            lockedPackageName = pkg
                            lockedFieldId = fId
                            hadImeLock = true
                        },
                        onCapturePreSendText = { txt -> lastPreSendText = txt }
                    )

                    imeCallCount += stepResult.imeCalls
                    accessibilityCallCount += stepResult.accCalls
                    lastExecPath = stepResult.pathLabel

                    if (stepResult.connectionLostReason != null) {
                        val activeEndNs = (nanoClock() - passStartNs - deadlineClock.pausedTotalNs).coerceAtLeast(0L)
                        val actualMs = (activeEndNs / 1_000_000L).coerceAtLeast(0L)
                        val achievedX = if (partialRef1xMs > 0L && activeEndNs > 0L) {
                            (partialRef1xMs.toDouble() * 1_000_000.0 / activeEndNs.toDouble()).toFloat()
                        } else 0f
                        val avgKey = if (index > 0 && activeEndNs > 0L) {
                            (activeEndNs.toDouble() / 1_000_000.0 / index.toDouble()).toFloat()
                        } else 0f
                        return PlaybackBenchmarkMetrics(
                            requestedMultiplierX = if (speedManager.isCustomDelayMode(stepSettings)) 1.0f else stepSettings.speedMultiplier(),
                            isCustomDelayMode = speedManager.isCustomDelayMode(stepSettings),
                            reference1xDurationMs = passRef1xMs,
                            expectedTargetDurationMs = kotlin.math.round(deadlineClock.expectedTargetAccumMs).toLong(),
                            actualElapsedMs = actualMs,
                            actualAchievedMultiplierX = achievedX,
                            completedCommands = index,
                            totalCommands = normalizedCommands.size,
                            messagesSentCount = messagesSentCount,
                            avgMsPerKey = avgKey,
                            graphemeUnitsExecuted = graphemeUnitsExecuted,
                            imeCallCount = imeCallCount,
                            accessibilityCallCount = accessibilityCallCount,
                            executionPathLabel = lastExecPath,
                            stoppedReason = stepResult.connectionLostReason,
                            isRunning = false,
                            lastPassTimestampMs = System.currentTimeMillis()
                        )
                    }

                    if (stepResult.countedGrapheme) {
                        graphemeUnitsExecuted++
                    }
                    isSendCmd = stepResult.isSendAction
                }

                if (isSendCmd) {
                    messagesSentCount++
                }
                lastDispatchedWasSend = isSendCmd

                val completedCount = index + 1
                val postDispatchActiveNs = deadlineClock.onPostDispatch(nanoClock())
                val isLast = completedCount >= normalizedCommands.size
                val shouldRefreshUi = waitMsNeeded >= 10L ||
                    index == 0 ||
                    isLast ||
                    (postDispatchActiveNs - lastUiProgressUpdateNs) >= 40_000_000L

                if (shouldRefreshUi) {
                    lastUiProgressUpdateNs = postDispatchActiveNs
                    val activeElapsedMs = (postDispatchActiveNs / 1_000_000L).coerceAtLeast(0L)
                    val liveMeasuredX = if (postDispatchActiveNs > 0L && partialRef1xMs > 0L) {
                        (partialRef1xMs.toDouble() * 1_000_000.0 / postDispatchActiveNs.toDouble()).toFloat()
                    } else 0f
                    val liveAvgMsPerKey = if (completedCount > 0 && postDispatchActiveNs > 0L) {
                        (postDispatchActiveNs.toDouble() / 1_000_000.0 / completedCount.toDouble()).toFloat()
                    } else 0f

                    onProgressUpdate(
                        index,
                        cmd.keyLabel,
                        stepSettings,
                        PlaybackBenchmarkMetrics(
                            requestedMultiplierX = if (speedManager.isCustomDelayMode(stepSettings)) 1.0f else stepSettings.speedMultiplier(),
                            isCustomDelayMode = speedManager.isCustomDelayMode(stepSettings),
                            reference1xDurationMs = passRef1xMs,
                            expectedTargetDurationMs = kotlin.math.round(deadlineClock.expectedTargetAccumMs).toLong(),
                            actualElapsedMs = activeElapsedMs,
                            actualAchievedMultiplierX = liveMeasuredX,
                            completedCommands = completedCount,
                            totalCommands = normalizedCommands.size,
                            messagesSentCount = messagesSentCount,
                            avgMsPerKey = liveAvgMsPerKey,
                            graphemeUnitsExecuted = graphemeUnitsExecuted,
                            imeCallCount = imeCallCount,
                            accessibilityCallCount = accessibilityCallCount,
                            executionPathLabel = lastExecPath,
                            isRunning = !isLast,
                            lastPassTimestampMs = System.currentTimeMillis()
                        )
                    )
                }
            }

            val passEndActiveNs = (nanoClock() - passStartNs - deadlineClock.pausedTotalNs).coerceAtLeast(0L)
            val finalActualMs = (passEndActiveNs / 1_000_000L).coerceAtLeast(0L)
            val endSettings = readSettings()
            val finalAchievedX = if (passRef1xMs > 0L && passEndActiveNs > 0L) {
                (passRef1xMs.toDouble() * 1_000_000.0 / passEndActiveNs.toDouble()).toFloat()
            } else 0f
            val finalAvgMsPerKey = if (normalizedCommands.isNotEmpty() && passEndActiveNs > 0L) {
                (passEndActiveNs.toDouble() / 1_000_000.0 / normalizedCommands.size.toDouble()).toFloat()
            } else 0f

            return PlaybackBenchmarkMetrics(
                requestedMultiplierX = if (speedManager.isCustomDelayMode(endSettings)) 1.0f else endSettings.speedMultiplier(),
                isCustomDelayMode = speedManager.isCustomDelayMode(endSettings),
                reference1xDurationMs = passRef1xMs,
                expectedTargetDurationMs = kotlin.math.round(deadlineClock.expectedTargetAccumMs).toLong(),
                actualElapsedMs = finalActualMs,
                actualAchievedMultiplierX = finalAchievedX,
                completedCommands = normalizedCommands.size,
                totalCommands = normalizedCommands.size,
                messagesSentCount = messagesSentCount,
                avgMsPerKey = finalAvgMsPerKey,
                graphemeUnitsExecuted = graphemeUnitsExecuted,
                imeCallCount = imeCallCount,
                accessibilityCallCount = accessibilityCallCount,
                executionPathLabel = lastExecPath,
                isRunning = false,
                lastPassTimestampMs = System.currentTimeMillis()
            )
        }

        private data class HybridStepInternalResult(
            val pathLabel: String,
            val imeCalls: Int = 0,
            val accCalls: Int = 0,
            val countedGrapheme: Boolean = false,
            val isSendAction: Boolean = false,
            val connectionLostReason: String? = null
        )

        private suspend fun dispatchHybridStep(
            cmd: KeyboardCommand,
            settings: MacroPlaybackSettings,
            imeTargetProvider: (() -> ImeTextTarget?)?,
            accBridge: AccessibilityEventBridge?,
            onInAppFallback: ((KeyboardCommand) -> Unit)?,
            lockedPackageName: String,
            lockedFieldId: Int,
            hadImeLock: Boolean,
            requireActiveInputConnection: Boolean,
            delayProvider: suspend (Long) -> Unit,
            onImeLocked: (String, Int) -> Unit,
            onCapturePreSendText: (String?) -> Unit
        ): HybridStepInternalResult {
            if (cmd.type == KeyActionType.DELAY) {
                return HybridStepInternalResult(pathLabel = "Delay")
            }

            // 1. Validate / Reconnect InputConnection cleanly (inspired by AutoTyperEngine.awaitValidStepTarget)
            var imeTarget = resolveStableImeTarget(
                imeTargetProvider = imeTargetProvider,
                lockedPackageName = lockedPackageName,
                lockedFieldId = lockedFieldId,
                hadImeLock = hadImeLock,
                delayProvider = delayProvider
            )

            if (imeTarget != null) {
                if (imeTarget.isPasswordField()) {
                    return HybridStepInternalResult(
                        pathLabel = "Blocked (Password Field)",
                        connectionLostReason = "Stopped safely: password field detected."
                    )
                }
                if (!hadImeLock) {
                    onImeLocked(imeTarget.packageName, imeTarget.fieldId)
                } else if (!imeTarget.matchesSameField(lockedPackageName, lockedFieldId)) {
                    return HybridStepInternalResult(
                        pathLabel = "RSMKFastIME (Focus Changed)",
                        connectionLostReason = "Stopped safely: editor focus changed from '$lockedPackageName' to '${imeTarget.packageName}'."
                    )
                }

                // Separate TEXT_CHAR / Space grapheme typing vs General events & Send!
                if (cmd.type == KeyActionType.TEXT_CHAR) {
                    var ok = imeTarget.commitText(cmd.textValue, 1)
                    var imeCalls = 1
                    if (!ok) {
                        val reconnected = resolveStableImeTarget(
                            imeTargetProvider = imeTargetProvider,
                            lockedPackageName = lockedPackageName,
                            lockedFieldId = lockedFieldId,
                            hadImeLock = true,
                            delayProvider = delayProvider
                        )
                        if (reconnected != null && !reconnected.isPasswordField() && reconnected.matchesSameField(lockedPackageName, lockedFieldId)) {
                            ok = reconnected.commitText(cmd.textValue, 1)
                            imeCalls++
                        }
                    }
                    if (!ok) {
                        return HybridStepInternalResult(
                            pathLabel = "RSMKFastIME (Disconnected)",
                            imeCalls = imeCalls,
                            connectionLostReason = "Stopped safely: InputConnection rejected grapheme '${cmd.textValue}'."
                        )
                    }
                    return HybridStepInternalResult(
                        pathLabel = "RSMKFastIME (1-by-1)",
                        imeCalls = imeCalls,
                        countedGrapheme = true
                    )
                }

                // If this command will Send a message, snapshot current composer text quickly via IME for post-send verify
                val isSend = RsmkEditorSendHandler.isSendActionCommand(cmd, settings)
                if (isSend) {
                    onCapturePreSendText(imeTarget.readComposerText())
                }

                val outcome = RsmkEditorSendHandler.dispatchGeneralCommandOnIme(cmd, settings, imeTarget, accBridge)
                if (!outcome.success) {
                    return HybridStepInternalResult(
                        pathLabel = outcome.pathLabel,
                        imeCalls = outcome.usedImeCalls,
                        accCalls = outcome.usedAccessibilityCalls,
                        connectionLostReason = "Stopped safely: failed to dispatch '${cmd.keyLabel}' (${outcome.pathLabel})."
                    )
                }
                return HybridStepInternalResult(
                    pathLabel = outcome.pathLabel,
                    imeCalls = outcome.usedImeCalls,
                    accCalls = outcome.usedAccessibilityCalls,
                    countedGrapheme = (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.modifiers == 0),
                    isSendAction = outcome.isSendAction
                )
            }

            // If IME was locked (or explicitly required) and InputConnection is now lost -> stop safely!
            if (hadImeLock || requireActiveInputConnection) {
                return HybridStepInternalResult(
                    pathLabel = "RSMKFastIME (Lost)",
                    connectionLostReason = "Stopped safely: InputConnection lost during playback."
                )
            }

            // 2. Non-IME Accessibility fallback (when user hasn't enabled/selected Macro Fast IME)
            if (accBridge != null && accBridge.executeCommand(cmd, settings)) {
                return HybridStepInternalResult(
                    pathLabel = "Acc Fallback (1-by-1)",
                    accCalls = 1,
                    countedGrapheme = (cmd.type == KeyActionType.TEXT_CHAR || (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.modifiers == 0)),
                    isSendAction = RsmkEditorSendHandler.isSendActionCommand(cmd, settings)
                )
            }

            // 3. In-app preview pad fallback
            if (onInAppFallback != null) {
                onInAppFallback(cmd)
                return HybridStepInternalResult(
                    pathLabel = "In-App Preview",
                    countedGrapheme = (cmd.type == KeyActionType.TEXT_CHAR || (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.modifiers == 0)),
                    isSendAction = RsmkEditorSendHandler.isSendActionCommand(cmd, settings)
                )
            }

            return HybridStepInternalResult(
                pathLabel = "No Target",
                connectionLostReason = "Stopped safely: no active InputConnection or Accessibility target."
            )
        }

        private suspend fun resolveStableImeTarget(
            imeTargetProvider: (() -> ImeTextTarget?)?,
            lockedPackageName: String,
            lockedFieldId: Int,
            hadImeLock: Boolean,
            delayProvider: suspend (Long) -> Unit
        ): ImeTextTarget? {
            if (imeTargetProvider == null) return null
            val immediate = imeTargetProvider()
            if (immediate != null && immediate.isConnectionActive()) {
                return immediate
            }
            if (!hadImeLock) return null
            // Brief reconnect check (max 3x5ms = 15ms) ONLY if connection momentarily cycled during Send
            for (attempt in 0 until 3) {
                delayProvider(5L)
                val retry = imeTargetProvider()
                if (retry != null && retry.isConnectionActive()) {
                    if (retry.matchesSameField(lockedPackageName, lockedFieldId)) {
                        return retry
                    }
                    return retry // Caller checks matchesSameField and reports focus-change safety stop
                }
            }
            return null
        }

        internal suspend fun waitRespectingPauseAndCancel(
            totalMs: Long,
            readPlaybackStatus: () -> PlaybackStatus,
            nanoClock: () -> Long,
            delayProvider: suspend (Long) -> Unit,
            onPausedNanos: (Long) -> Unit = {}
        ): Boolean {
            if (readPlaybackStatus() == PlaybackStatus.IDLE) return false
            if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                val pauseStart = nanoClock()
                while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    delayProvider(40L)
                }
                onPausedNanos((nanoClock() - pauseStart).coerceAtLeast(0L))
            }
            if (totalMs <= 0L) {
                return readPlaybackStatus() != PlaybackStatus.IDLE
            }
            var remaining = totalMs
            while (remaining > 0L) {
                if (readPlaybackStatus() == PlaybackStatus.IDLE) return false
                if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    val pauseStart = nanoClock()
                    while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                        delayProvider(40L)
                    }
                    onPausedNanos((nanoClock() - pauseStart).coerceAtLeast(0L))
                    continue
                }
                val chunk = minOf(remaining, 25L)
                delayProvider(chunk)
                remaining -= chunk
            }
            if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                val pauseStart = nanoClock()
                while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    delayProvider(40L)
                }
                onPausedNanos((nanoClock() - pauseStart).coerceAtLeast(0L))
            }
            return readPlaybackStatus() == PlaybackStatus.PLAYING
        }
    }
}
