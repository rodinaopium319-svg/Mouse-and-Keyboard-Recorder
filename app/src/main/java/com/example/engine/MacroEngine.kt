package com.example.engine

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import com.example.MainActivity
import com.example.data.db.MacroRepository
import com.example.data.model.FloatingMode
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.RecorderStatus
import com.example.data.model.RepeatMode
import com.example.data.model.ShortcutAction
import com.example.data.model.TimingMode
import com.example.data.model.WindowsKeyboardLayout
import com.example.service.FloatingOverlayService
import com.example.service.KeyboardMacroAccessibilityService
import com.example.service.MacroFastInputMethodService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

sealed interface EngineUiEvent {
    data class ToastMessage(val message: String) : EngineUiEvent
    data object RequestOverlayPermission : EngineUiEvent
    data object OpenMainWindow : EngineUiEvent
}

class MacroEngine(
    private val appContext: Context,
    val repository: MacroRepository,
    val shortcutManager: ShortcutManager,
    private val nanoClock: () -> Long = { System.nanoTime() },
    private val delayProvider: suspend (Long) -> Unit = { ms -> delay(ms) },
    private val externalCommandExecutor: ((KeyboardCommand, MacroPlaybackSettings) -> Boolean)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _recordings = MutableStateFlow<List<MacroRecording>>(emptyList())
    val recordings: StateFlow<List<MacroRecording>> = _recordings.asStateFlow()

    private val _selectedRecordingId = MutableStateFlow<String?>(null)
    val selectedRecordingId: StateFlow<String?> = _selectedRecordingId.asStateFlow()

    private val _activeRecording = MutableStateFlow(MacroRecording())
    val activeRecording: StateFlow<MacroRecording> = _activeRecording.asStateFlow()

    private val _playbackSettings = MutableStateFlow(MacroPlaybackSettings())
    val playbackSettings: StateFlow<MacroPlaybackSettings> = _playbackSettings.asStateFlow()

    private val _recorderStatus = MutableStateFlow(RecorderStatus.IDLE)
    val recorderStatus: StateFlow<RecorderStatus> = _recorderStatus.asStateFlow()

    private val _playbackStatus = MutableStateFlow(PlaybackStatus.IDLE)
    val playbackStatus: StateFlow<PlaybackStatus> = _playbackStatus.asStateFlow()

    private val _floatingMode = MutableStateFlow(FloatingMode.HIDDEN)
    val floatingMode: StateFlow<FloatingMode> = _floatingMode.asStateFlow()

    private val _accessibilityConnected = MutableStateFlow(false)
    val accessibilityConnected: StateFlow<Boolean> = _accessibilityConnected.asStateFlow()

    private val _overlayPermissionGranted = MutableStateFlow(false)
    val overlayPermissionGranted: StateFlow<Boolean> = _overlayPermissionGranted.asStateFlow()

    private val _fastImeEnabled = MutableStateFlow(false)
    val fastImeEnabled: StateFlow<Boolean> = _fastImeEnabled.asStateFlow()

    private val _fastImeSelected = MutableStateFlow(false)
    val fastImeSelected: StateFlow<Boolean> = _fastImeSelected.asStateFlow()

    private val _currentStepIndex = MutableStateFlow(-1)
    val currentStepIndex: StateFlow<Int> = _currentStepIndex.asStateFlow()

    private val _currentIteration = MutableStateFlow(0)
    val currentIteration: StateFlow<Int> = _currentIteration.asStateFlow()

    private val _statusText = MutableStateFlow("Ready (Keyboard-Only Mode)")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _benchmarkMetrics = MutableStateFlow(PlaybackBenchmarkMetrics())
    val benchmarkMetrics: StateFlow<PlaybackBenchmarkMetrics> = _benchmarkMetrics.asStateFlow()

    // In-app capture & playback test pad text
    private val _inAppCaptureText = MutableStateFlow("")
    val inAppCaptureText: StateFlow<String> = _inAppCaptureText.asStateFlow()

    private val _inAppPlaybackPreviewText = MutableStateFlow("")
    val inAppPlaybackPreviewText: StateFlow<String> = _inAppPlaybackPreviewText.asStateFlow()

    private val _isMainActivityForeground = MutableStateFlow(false)
    val isMainActivityForeground: StateFlow<Boolean> = _isMainActivityForeground.asStateFlow()

    private val _uiEvents = MutableSharedFlow<EngineUiEvent>(extraBufferCapacity = 16)
    val uiEvents: SharedFlow<EngineUiEvent> = _uiEvents.asSharedFlow()

    private var lastRecordEventTimeMs: Long = 0L
    private var lastHardwareKeyHandledAtMs: Long = 0L
    private var lastProcessedKeySignature: String = ""
    private var lastProcessedKeyResult: Boolean = false
    private val consumedHotkeyDownTimes = mutableSetOf<Long>()
    private var playbackJob: Job? = null

    init {
        refreshSystemPermissions()
        scope.launch {
            val loadedSettings = repository.loadGlobalSettings()
            _playbackSettings.value = loadedSettings
            repository.allRecordings.collect { list ->
                _recordings.value = list
                val currentSel = _selectedRecordingId.value
                if (currentSel == null && list.isNotEmpty()) {
                    selectRecording(list.first().id)
                } else if (currentSel != null) {
                    list.firstOrNull { it.id == currentSel }?.let { updated ->
                        if (_recorderStatus.value == RecorderStatus.IDLE) {
                            _activeRecording.value = updated
                        }
                    }
                }
            }
        }
        scope.launch {
            if (repository.getCount() == 0) {
                seedInitialExamples()
            }
        }
    }

    private suspend fun seedInitialExamples() {
        val dir = _playbackSettings.value.recordDirectoryLabel
        val sample1 = MacroRecording(
            id = UUID.randomUUID().toString(),
            name = "Quick Greeting Macro",
            locationPath = "$dir/Quick Greeting Macro.rsmk",
            commands = listOf(
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "H", textValue = "H", delayBeforeMs = 80L, timestampMs = 80L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "e", textValue = "e", delayBeforeMs = 70L, timestampMs = 150L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "l", textValue = "l", delayBeforeMs = 65L, timestampMs = 215L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "l", textValue = "l", delayBeforeMs = 65L, timestampMs = 280L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "o", textValue = "o", delayBeforeMs = 75L, timestampMs = 355L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 90L, timestampMs = 445L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "W", textValue = "W", delayBeforeMs = 85L, timestampMs = 530L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "o", textValue = "o", delayBeforeMs = 70L, timestampMs = 600L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "r", textValue = "r", delayBeforeMs = 65L, timestampMs = 665L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "l", textValue = "l", delayBeforeMs = 65L, timestampMs = 730L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "d", textValue = "d", delayBeforeMs = 70L, timestampMs = 800L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = 120L, timestampMs = 920L)
            ),
            settings = MacroPlaybackSettings(recordDirectoryLabel = dir)
        )
        val sample2 = MacroRecording(
            id = UUID.randomUUID().toString(),
            name = "Arabic Reply Template",
            locationPath = "$dir/Arabic Reply Template.rsmk",
            commands = listOf(
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "م", textValue = "م", delayBeforeMs = 90L, timestampMs = 90L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ر", textValue = "ر", delayBeforeMs = 80L, timestampMs = 170L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ح", textValue = "ح", delayBeforeMs = 80L, timestampMs = 250L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ب", textValue = "ب", delayBeforeMs = 80L, timestampMs = 330L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ا", textValue = "ا", delayBeforeMs = 80L, timestampMs = 410L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 100L, timestampMs = 510L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ب", textValue = "ب", delayBeforeMs = 85L, timestampMs = 595L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "ك", textValue = "ك", delayBeforeMs = 85L, timestampMs = 680L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "م", textValue = "م", delayBeforeMs = 85L, timestampMs = 765L)
            ),
            settings = MacroPlaybackSettings(recordDirectoryLabel = dir)
        )
        repository.saveRecording(sample1)
        repository.saveRecording(sample2)
    }

    fun refreshSystemPermissions() {
        runCatching {
            _overlayPermissionGranted.value = Settings.canDrawOverlays(appContext)
            _accessibilityConnected.value = KeyboardMacroAccessibilityService.isRunning()
            _fastImeEnabled.value = MacroFastInputMethodService.isImeEnabled(appContext)
            _fastImeSelected.value = MacroFastInputMethodService.isImeSelected(appContext)
        }
    }

    fun setAccessibilityConnected(connected: Boolean) {
        _accessibilityConnected.value = connected
    }

    fun setMainActivityForeground(foreground: Boolean) {
        _isMainActivityForeground.value = foreground
    }

    fun selectRecording(id: String) {
        val found = _recordings.value.firstOrNull { it.id == id } ?: return
        _selectedRecordingId.value = found.id
        _activeRecording.value = found
        _playbackSettings.value = found.settings.copy(
            recordDirectoryLabel = _playbackSettings.value.recordDirectoryLabel
        )
        _statusText.value = "Selected: ${found.name} (${found.commands.size} keys)"
    }

    fun createNewRecording(name: String? = null) {
        if (_recorderStatus.value != RecorderStatus.IDLE) stopRecording()
        val index = _recordings.value.size + 1
        val finalName = name?.trim()?.takeIf { it.isNotEmpty() } ?: "Recording_$index"
        val dir = _playbackSettings.value.recordDirectoryLabel
        val newRec = MacroRecording(
            id = UUID.randomUUID().toString(),
            name = finalName,
            locationPath = "$dir/$finalName.rsmk",
            commands = emptyList(),
            settings = _playbackSettings.value
        )
        _activeRecording.value = newRec
        _selectedRecordingId.value = newRec.id
        _inAppCaptureText.value = ""
        scope.launch {
            repository.saveRecording(newRec)
            _statusText.value = "Created: $finalName"
        }
    }

    fun saveActiveRecording() {
        val current = _activeRecording.value.copy(
            settings = _playbackSettings.value,
            updatedAt = System.currentTimeMillis()
        )
        _activeRecording.value = current
        scope.launch {
            repository.saveRecording(current)
            _statusText.value = "Saved: ${current.name} (${current.commands.size} keys)"
            _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Saved ${current.name}"))
        }
    }

    fun saveRecordingAs(newName: String) {
        val safeName = newName.trim().ifEmpty { "Recording_${System.currentTimeMillis() % 10000}" }
        val dir = _playbackSettings.value.recordDirectoryLabel
        val copyRec = _activeRecording.value.copy(
            id = UUID.randomUUID().toString(),
            name = safeName,
            locationPath = "$dir/$safeName.rsmk",
            settings = _playbackSettings.value,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        _activeRecording.value = copyRec
        _selectedRecordingId.value = copyRec.id
        scope.launch {
            repository.saveRecording(copyRec)
            _statusText.value = "Saved As: $safeName"
        }
    }

    fun renameRecording(id: String, newName: String) {
        val dir = _playbackSettings.value.recordDirectoryLabel
        scope.launch {
            repository.renameRecording(id, newName, dir)
            if (_activeRecording.value.id == id) {
                _activeRecording.value = _activeRecording.value.copy(
                    name = newName.trim(),
                    locationPath = "$dir/${newName.trim()}.rsmk"
                )
            }
            _statusText.value = "Renamed to ${newName.trim()}"
        }
    }

    fun deleteRecording(id: String) {
        scope.launch {
            repository.deleteRecording(id)
            if (_selectedRecordingId.value == id) {
                val next = _recordings.value.firstOrNull { it.id != id }
                if (next != null) {
                    selectRecording(next.id)
                } else {
                    _selectedRecordingId.value = null
                    _activeRecording.value = MacroRecording()
                }
            }
            _statusText.value = "Recording deleted"
        }
    }

    fun importRecordingJson(rawJson: String, fallbackName: String): Boolean {
        val dir = _playbackSettings.value.recordDirectoryLabel
        val imported = repository.importFromJson(rawJson, fallbackName, dir) ?: return false
        scope.launch {
            repository.saveRecording(imported)
            _selectedRecordingId.value = imported.id
            _activeRecording.value = imported
            _statusText.value = "Imported: ${imported.name} (${imported.commands.size} commands)"
        }
        return true
    }

    fun inspectAndImportBytes(
        bytes: ByteArray,
        fileName: String,
        keyboardLayout: WindowsKeyboardLayout = _playbackSettings.value.defaultWindowsLayout
    ): ImportFileOutcome {
        val dir = _playbackSettings.value.recordDirectoryLabel
        val outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = bytes,
            fileName = fileName,
            directoryLabel = dir,
            repository = repository,
            keyboardLayout = keyboardLayout
        )
        when (outcome) {
            is ImportFileOutcome.AndroidRecordingImported -> {
                val imported = outcome.recording
                scope.launch {
                    repository.saveRecording(imported)
                    _selectedRecordingId.value = imported.id
                    _activeRecording.value = imported
                    _statusText.value = "Imported Android Recording: ${imported.name} (${imported.commands.size} commands)"
                }
            }
            is ImportFileOutcome.WindowsBinaryImported -> {
                val imported = outcome.recording
                val rep = outcome.report
                scope.launch {
                    repository.saveRecording(imported)
                    _selectedRecordingId.value = imported.id
                    _activeRecording.value = imported
                    _statusText.value = "Imported Windows .rsmk v${rep.formatVersion} (${rep.detectedKeyboardLayout.label}): ${imported.name} (${rep.convertedCommandCount} keys, ${rep.mouseOrNonKeyboardSkippedCount} mouse skipped)"
                }
            }
            else -> Unit
        }
        return outcome
    }

    fun remapExistingWindowsImport(
        existingId: String,
        rawBinaryBytes: ByteArray,
        fileName: String,
        keyboardLayout: WindowsKeyboardLayout
    ): ImportFileOutcome.WindowsBinaryImported? {
        if (rawBinaryBytes.isEmpty()) return null
        val dir = _playbackSettings.value.recordDirectoryLabel
        val parsed = WindowsRsmkBinaryParser.parse(
            bytes = rawBinaryBytes,
            fileName = fileName,
            directoryLabel = dir,
            keyboardLayout = keyboardLayout
        )
        if (parsed !is WindowsRsmkParseResult.Success) return null
        val updatedRecording = parsed.recording.copy(id = existingId)
        scope.launch {
            repository.saveRecording(updatedRecording)
            if (_selectedRecordingId.value == existingId || _activeRecording.value.id == existingId) {
                _selectedRecordingId.value = existingId
                _activeRecording.value = updatedRecording
            }
            _statusText.value = "Re-mapped '${updatedRecording.name}' using ${keyboardLayout.label} (${updatedRecording.commands.size} keys)"
        }
        return ImportFileOutcome.WindowsBinaryImported(
            recording = updatedRecording,
            report = parsed.report,
            rawBinaryBytes = rawBinaryBytes
        )
    }

    fun exportActiveRecordingJson(): String {
        return repository.exportToJson(_activeRecording.value.copy(settings = _playbackSettings.value))
    }

    fun exportActiveRecordingWindowsBinary(targetVersion: Int = 2): WindowsRsmkExportResult {
        return WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(
            recording = _activeRecording.value.copy(settings = _playbackSettings.value),
            targetVersion = targetVersion
        )
    }

    fun updateSettings(transform: (MacroPlaybackSettings) -> MacroPlaybackSettings) {
        val updated = transform(_playbackSettings.value)
        _playbackSettings.value = updated
        _activeRecording.value = _activeRecording.value.copy(settings = updated)
        scope.launch {
            repository.saveGlobalSettings(updated)
        }
    }

    fun updateTimingModeLive(mode: TimingMode) {
        updateSettings { cur ->
            if (mode == TimingMode.ORIGINAL_TIMING) {
                val mult = cur.speedMultiplier()
                cur.copy(
                    timingMode = TimingMode.ORIGINAL_TIMING,
                    customStepDelayMs = null,
                    speedMultiplierX = mult,
                    speedSliderPosition = cur.multiplierToSliderPosition(mult)
                )
            } else {
                val ms = (cur.customStepDelayMs ?: cur.sliderPositionToCustomMs(cur.speedSliderPosition)).coerceIn(0L, 60_000L)
                cur.copy(
                    timingMode = TimingMode.CUSTOM_SPEED,
                    customStepDelayMs = ms,
                    speedSliderPosition = cur.customMsToSliderPosition(ms)
                )
            }
        }
    }

    fun updateSpeedSliderLive(position: Float) {
        val clampedPos = position.coerceIn(0f, 1f)
        updateSettings { cur ->
            if (cur.timingMode == TimingMode.CUSTOM_SPEED || cur.customStepDelayMs != null) {
                val snappedMs = cur.sliderPositionToCustomMs(clampedPos)
                cur.copy(
                    timingMode = TimingMode.CUSTOM_SPEED,
                    speedSliderPosition = cur.customMsToSliderPosition(snappedMs),
                    customStepDelayMs = snappedMs
                )
            } else {
                val snappedMult = cur.sliderPositionToMultiplier(clampedPos)
                cur.copy(
                    timingMode = TimingMode.ORIGINAL_TIMING,
                    speedMultiplierX = snappedMult,
                    speedSliderPosition = cur.multiplierToSliderPosition(snappedMult),
                    customStepDelayMs = null
                )
            }
        }
    }

    fun updateSpeedMultiplierXLive(multiplierX: Float?) {
        updateSettings { cur ->
            val safeMult = (multiplierX ?: 1.0f).coerceIn(
                MacroPlaybackSettings.MIN_SPEED_MULTIPLIER_X,
                MacroPlaybackSettings.MAX_SPEED_MULTIPLIER_X
            )
            cur.copy(
                timingMode = TimingMode.ORIGINAL_TIMING,
                speedMultiplierX = safeMult,
                speedSliderPosition = cur.multiplierToSliderPosition(safeMult),
                customStepDelayMs = null
            )
        }
    }

    fun updateCustomSpeedMsLive(ms: Long?) {
        updateSettings { cur ->
            if (ms == null) {
                cur.copy(
                    timingMode = TimingMode.ORIGINAL_TIMING,
                    customStepDelayMs = null,
                    speedMultiplierX = 1.0f,
                    speedSliderPosition = 0.0f
                )
            } else {
                val safeMs = ms.coerceIn(0L, 60_000L)
                cur.copy(
                    timingMode = TimingMode.CUSTOM_SPEED,
                    customStepDelayMs = safeMs,
                    speedSliderPosition = cur.customMsToSliderPosition(safeMs)
                )
            }
        }
    }

    fun updateSpeedRangeLive(minMs: Long, maxMs: Long, stepMs: Long) {
        updateSettings { cur ->
            val safeMin = minMs.coerceIn(0L, 10_000L)
            val safeMax = maxMs.coerceIn(safeMin + 1L, 60_000L)
            val safeStep = stepMs.coerceIn(1L, (safeMax - safeMin).coerceAtLeast(1L))
            val updated = cur.copy(
                speedMinMs = safeMin,
                speedMaxMs = safeMax,
                speedStepMs = safeStep
            )
            val activeMs = updated.customStepDelayMs
            if (updated.timingMode == TimingMode.CUSTOM_SPEED && activeMs != null) {
                updated.copy(speedSliderPosition = updated.customMsToSliderPosition(activeMs))
            } else {
                updated
            }
        }
    }

    // --- Recording Controls ---

    fun startRecording(clearExisting: Boolean = false) {
        if (_playbackStatus.value != PlaybackStatus.IDLE) stopPlayback()
        if (_recorderStatus.value == RecorderStatus.RECORDING) return

        if (_selectedRecordingId.value == null) {
            val index = _recordings.value.size + 1
            val name = "Recording_$index"
            val dir = _playbackSettings.value.recordDirectoryLabel
            val fresh = MacroRecording(
                name = name,
                locationPath = "$dir/$name.rsmk",
                settings = _playbackSettings.value
            )
            _activeRecording.value = fresh
            _selectedRecordingId.value = fresh.id
        } else if (clearExisting) {
            _activeRecording.value = _activeRecording.value.copy(commands = emptyList())
        }

        _inAppCaptureText.value = ""
        lastRecordEventTimeMs = System.currentTimeMillis()
        _recorderStatus.value = RecorderStatus.RECORDING
        _statusText.value = "Recording keyboard events..."
        _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Recording Started"))
    }

    fun pauseRecording() {
        if (_recorderStatus.value != RecorderStatus.RECORDING) return
        _recorderStatus.value = RecorderStatus.RECORDING_PAUSED
        _statusText.value = "Recording Paused (${_activeRecording.value.commands.size} keys)"
        _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Recording Paused"))
    }

    fun resumeRecording() {
        if (_recorderStatus.value != RecorderStatus.RECORDING_PAUSED) return
        lastRecordEventTimeMs = System.currentTimeMillis()
        _recorderStatus.value = RecorderStatus.RECORDING
        _statusText.value = "Recording Resumed..."
        _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Recording Resumed"))
    }

    fun stopRecording() {
        if (_recorderStatus.value == RecorderStatus.IDLE) return
        _recorderStatus.value = RecorderStatus.IDLE
        saveActiveRecording()
        _statusText.value = "Recording Stopped (${_activeRecording.value.commands.size} keys saved)"
        _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Recording Stopped & Saved"))
    }

    fun updateInAppCaptureText(newText: String) {
        val oldText = _inAppCaptureText.value
        _inAppCaptureText.value = newText
        if (_recorderStatus.value != RecorderStatus.RECORDING) return
        // Avoid double recording if a hardware KeyEvent just recorded this exact keystroke
        if (System.currentTimeMillis() - lastHardwareKeyHandledAtMs < 60L) return
        recordTextDelta(oldText, newText)
    }

    fun clearInAppTests() {
        _inAppCaptureText.value = ""
        _inAppPlaybackPreviewText.value = ""
    }

    fun recordTextDelta(oldText: String, newText: String) {
        if (_recorderStatus.value != RecorderStatus.RECORDING) return
        if (oldText == newText) return

        var prefix = 0
        val minLen = minOf(oldText.length, newText.length)
        while (prefix < minLen && oldText[prefix] == newText[prefix]) {
            prefix++
        }
        val deletedCount = oldText.length - prefix
        val insertedText = newText.substring(prefix)

        repeat(deletedCount) {
            appendRecordedCommand(
                type = KeyActionType.SPECIAL_KEY,
                keyCode = KeyEvent.KEYCODE_DEL,
                keyLabel = "Backspace",
                textValue = "",
                modifiers = 0
            )
        }
        insertedText.forEach { ch ->
            when (ch) {
                '\n' -> appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_ENTER, "Enter", "\n", 0)
                ' ' -> appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_SPACE, "Space", " ", 0)
                '\t' -> appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_TAB, "Tab", "\t", 0)
                else -> appendRecordedCommand(KeyActionType.TEXT_CHAR, 0, ch.toString(), ch.toString(), 0)
            }
        }
    }

    fun recordHardwareKeyEvent(event: KeyEvent) {
        if (_recorderStatus.value != RecorderStatus.RECORDING) return
        if (event.action != KeyEvent.ACTION_DOWN) return
        if (KeyboardKeyMapper.isModifierOnlyKey(event.keyCode)) return

        lastHardwareKeyHandledAtMs = System.currentTimeMillis()
        val mods = KeyboardKeyMapper.extractModifiers(event)

        if (mods != 0 && (mods and (KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_ALT or KeyboardKeyMapper.MOD_META)) != 0) {
            val label = KeyboardKeyMapper.formatCombo(mods, event.keyCode)
            appendRecordedCommand(
                type = KeyActionType.SHORTCUT,
                keyCode = event.keyCode,
                keyLabel = label,
                textValue = "",
                modifiers = mods
            )
            return
        }

        when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_ENTER, "Enter", "\n", mods)
            KeyEvent.KEYCODE_SPACE ->
                appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_SPACE, "Space", " ", mods)
            KeyEvent.KEYCODE_DEL ->
                appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_DEL, "Backspace", "", mods)
            KeyEvent.KEYCODE_TAB ->
                appendRecordedCommand(KeyActionType.SPECIAL_KEY, KeyEvent.KEYCODE_TAB, "Tab", "\t", mods)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_INSERT,
            KeyEvent.KEYCODE_ESCAPE,
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> {
                val label = KeyboardKeyMapper.keyCodeToLabel(event.keyCode)
                appendRecordedCommand(KeyActionType.SPECIAL_KEY, event.keyCode, label, "", mods)
            }
            else -> {
                val unicode = event.unicodeChar
                if (unicode != 0 && !Character.isISOControl(unicode)) {
                    val ch = unicode.toChar().toString()
                    appendRecordedCommand(KeyActionType.TEXT_CHAR, event.keyCode, ch, ch, 0)
                } else {
                    val label = KeyboardKeyMapper.keyCodeToLabel(event.keyCode)
                    appendRecordedCommand(KeyActionType.SPECIAL_KEY, event.keyCode, label, "", mods)
                }
            }
        }
    }

    fun recordQuickSpecialKey(keyCode: Int, keyLabel: String, textValue: String = "", modifiers: Int = 0) {
        if (_recorderStatus.value != RecorderStatus.RECORDING) {
            startRecording()
        }
        val type = if (modifiers != 0) KeyActionType.SHORTCUT else KeyActionType.SPECIAL_KEY
        appendRecordedCommand(type, keyCode, keyLabel, textValue, modifiers)
    }

    private fun appendRecordedCommand(
        type: KeyActionType,
        keyCode: Int,
        keyLabel: String,
        textValue: String,
        modifiers: Int
    ) {
        val now = System.currentTimeMillis()
        val gap = if (_activeRecording.value.commands.isEmpty()) 80L else (now - lastRecordEventTimeMs).coerceIn(15L, 30_000L)
        lastRecordEventTimeMs = now
        val currentCmds = _activeRecording.value.commands
        val lastTimestamp = currentCmds.lastOrNull()?.timestampMs ?: 0L
        val cmd = KeyboardCommand(
            type = type,
            keyCode = keyCode,
            keyLabel = keyLabel,
            textValue = textValue,
            modifiers = modifiers,
            delayBeforeMs = gap,
            timestampMs = lastTimestamp + gap
        )
        _activeRecording.value = _activeRecording.value.copy(
            commands = currentCmds + cmd,
            updatedAt = now
        )
        _statusText.value = "Recording... (${currentCmds.size + 1} keys)"
    }

    // --- Editor Operations ---

    fun updateCommands(newCommands: List<KeyboardCommand>) {
        var runningTs = 0L
        val recalculated = newCommands.map { cmd ->
            runningTs += cmd.delayBeforeMs.coerceAtLeast(0L)
            cmd.copy(timestampMs = runningTs)
        }
        _activeRecording.value = _activeRecording.value.copy(
            commands = recalculated,
            updatedAt = System.currentTimeMillis()
        )
        saveActiveRecording()
    }

    // --- Playback Controls ---

    fun playOnce() {
        startPlaybackInternal(forceSingleRun = true)
    }

    fun startRepeat() {
        startPlaybackInternal(forceSingleRun = false)
    }

    fun pausePlayback() {
        if (_playbackStatus.value == PlaybackStatus.PLAYING) {
            _playbackStatus.value = PlaybackStatus.PAUSED
            _statusText.value = "Playback Paused (Step ${_currentStepIndex.value + 1})"
            _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Playback Paused"))
        }
    }

    fun resumePlayback() {
        if (_playbackStatus.value == PlaybackStatus.PAUSED) {
            _playbackStatus.value = PlaybackStatus.PLAYING
            _statusText.value = "Playback Resumed"
            _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Playback Resumed"))
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _playbackStatus.value = PlaybackStatus.IDLE
        _currentStepIndex.value = -1
        _currentIteration.value = 0
        _benchmarkMetrics.value = _benchmarkMetrics.value.copy(isRunning = false)
        _statusText.value = "Playback Stopped"
    }

    private fun startPlaybackInternal(forceSingleRun: Boolean) {
        if (_recorderStatus.value != RecorderStatus.IDLE) stopRecording()
        val commands = _activeRecording.value.commands
        if (commands.isEmpty()) {
            _statusText.value = "No keyboard commands recorded to play."
            _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Record or add keyboard commands first"))
            return
        }
        playbackJob?.cancel()
        _playbackStatus.value = PlaybackStatus.PLAYING
        _currentStepIndex.value = -1
        _currentIteration.value = 0

        playbackJob = scope.launch {
            val initialSettings = _playbackSettings.value
            if (initialSettings.preStartDelayMs > 0L) {
                _statusText.value = "Starting in ${initialSettings.preStartDelayMs}ms..."
                if (!waitRespectingPauseAndCancel(initialSettings.preStartDelayMs)) return@launch
            }

            val startWallMs = System.currentTimeMillis()
            var iteration = 0

            while (true) {
                val liveSettings = _playbackSettings.value
                val shouldContinue = when {
                    forceSingleRun -> iteration < 1
                    liveSettings.repeatMode == RepeatMode.ONCE -> iteration < 1
                    liveSettings.repeatMode == RepeatMode.COUNT -> iteration < liveSettings.repeatCount.coerceAtLeast(1)
                    liveSettings.repeatMode == RepeatMode.DURATION -> {
                        val maxMs = liveSettings.repeatDurationValue.coerceAtLeast(1) * liveSettings.repeatDurationUnit.millisMultiplier
                        iteration == 0 || (System.currentTimeMillis() - startWallMs) < maxMs
                    }
                    liveSettings.repeatMode == RepeatMode.CONTINUOUS -> true
                    else -> iteration < 1
                }
                if (!shouldContinue) break

                iteration++
                _currentIteration.value = iteration

                val passMetrics = executePlaybackPass(
                    commands = commands,
                    iteration = iteration,
                    readPlaybackStatus = { _playbackStatus.value },
                    readSettings = { _playbackSettings.value },
                    nanoClock = nanoClock,
                    delayProvider = delayProvider,
                    waitForPostSendClear = {
                        val acc = KeyboardMacroAccessibilityService.instance
                        if (acc != null && !_isMainActivityForeground.value) {
                            var waitClearLoops = 0
                            while (acc.isWaitingForPostSendClear() && waitClearLoops < 15) {
                                if (_playbackStatus.value != PlaybackStatus.PLAYING) break
                                delayProvider(15L)
                                waitClearLoops++
                            }
                        }
                    },
                    onBatchDispatch = { chunk, batchText, stepSettings ->
                        dispatchBatch(chunk, batchText, stepSettings)
                    },
                    onProgressUpdate = { stepIdx, cmdLabel, stepSettings, metrics ->
                        _currentStepIndex.value = stepIdx
                        val pathTag = if (metrics.executionPathLabel != "Idle") " [${metrics.executionPathLabel}]" else ""
                        _statusText.value = "Playing #$iteration • Step ${stepIdx + 1}/${commands.size}: $cmdLabel (${stepSettings.speedDisplayLabel()}$pathTag)"
                        _benchmarkMetrics.value = metrics
                    }
                )
                if (passMetrics == null) {
                    _benchmarkMetrics.value = _benchmarkMetrics.value.copy(isRunning = false)
                    return@launch
                }
                _benchmarkMetrics.value = passMetrics

                // Delay between repeats if another iteration may follow
                val afterSettings = _playbackSettings.value
                val hasMorePotential = when {
                    forceSingleRun -> false
                    afterSettings.repeatMode == RepeatMode.ONCE -> false
                    afterSettings.repeatMode == RepeatMode.COUNT -> iteration < afterSettings.repeatCount.coerceAtLeast(1)
                    afterSettings.repeatMode == RepeatMode.DURATION -> {
                        val maxMs = afterSettings.repeatDurationValue.coerceAtLeast(1) * afterSettings.repeatDurationUnit.millisMultiplier
                        (System.currentTimeMillis() - startWallMs) < maxMs
                    }
                    afterSettings.repeatMode == RepeatMode.CONTINUOUS -> true
                    else -> false
                }
                if (hasMorePotential && afterSettings.delayBetweenRepeatsEnabled) {
                    val maxGap = afterSettings.repeatGapTotalMs()
                    val actualGap = if (afterSettings.randomDelayEnabled && maxGap > 0L) {
                        Random.nextLong(0L, maxGap + 1L)
                    } else {
                        maxGap
                    }
                    if (actualGap > 0L) {
                        _statusText.value = "Waiting ${actualGap}ms before repeat #${iteration + 1}..."
                        if (!waitRespectingPauseAndCancel(actualGap)) return@launch
                    }
                }
            }

            _playbackStatus.value = PlaybackStatus.IDLE
            _currentStepIndex.value = -1
            _benchmarkMetrics.value = _benchmarkMetrics.value.copy(isRunning = false)
            val finalSettings = _playbackSettings.value
            val metricsSnapshot = _benchmarkMetrics.value
            val achievedSummary = if (metricsSnapshot.actualAchievedMultiplierX > 0f && !metricsSnapshot.isCustomDelayMode) {
                String.format(
                    java.util.Locale.US,
                    " • Measured %.1fX (%dms)",
                    metricsSnapshot.actualAchievedMultiplierX,
                    metricsSnapshot.actualElapsedMs
                )
            } else {
                ""
            }
            _statusText.value = "Playback finished ($iteration pass${if (iteration > 1) "es" else ""}$achievedSummary)"
            if (finalSettings.stopPlaybackWhenFinished) {
                _uiEvents.tryEmit(EngineUiEvent.ToastMessage("Playback completed (${iteration}x)"))
            }
            if (!finalSettings.doNotActivateWindowWhenStopped && !_isMainActivityForeground.value && _floatingMode.value == FloatingMode.HIDDEN) {
                _uiEvents.tryEmit(EngineUiEvent.OpenMainWindow)
            }
        }
    }

    private suspend fun waitRespectingPauseAndCancel(
        totalMs: Long,
        onPausedNanos: (Long) -> Unit = {}
    ): Boolean {
        return waitRespectingPauseAndCancel(
            totalMs = totalMs,
            readPlaybackStatus = { _playbackStatus.value },
            nanoClock = nanoClock,
            delayProvider = delayProvider,
            onPausedNanos = onPausedNanos
        )
    }

    private fun dispatchBatch(
        chunk: List<KeyboardCommand>,
        batchText: String?,
        settings: MacroPlaybackSettings
    ): String {
        if (chunk.isEmpty()) return "Idle"

        if (chunk.size > 1 && batchText != null) {
            val customExecutor = externalCommandExecutor
            if (customExecutor != null && !_isMainActivityForeground.value) {
                for (c in chunk) customExecutor(c, settings)
                return "Custom Hook"
            }
            if (!_isMainActivityForeground.value) {
                val ime = MacroFastInputMethodService.instance?.takeIf { it.isInputConnectionReady() }
                if (ime != null && ime.commitTextBatch(batchText)) {
                    return "Hybrid IME"
                }
                val acc = KeyboardMacroAccessibilityService.instance
                if (acc != null && acc.insertBatchText(batchText)) {
                    return "Acc Batch"
                }
            }
            _inAppPlaybackPreviewText.value += batchText
            return "In-App Preview"
        }

        val cmd = chunk.first()
        if (cmd.type == KeyActionType.DELAY) return "Delay"

        val customExecutor = externalCommandExecutor
        if (customExecutor != null && !_isMainActivityForeground.value) {
            if (customExecutor(cmd, settings)) return "Custom Hook"
        }

        if (!_isMainActivityForeground.value) {
            val ime = MacroFastInputMethodService.instance?.takeIf { it.isInputConnectionReady() }
            val acc = KeyboardMacroAccessibilityService.instance
            if (ime != null && ime.executeCommand(cmd, settings, acc)) {
                return "Hybrid IME"
            }
            if (acc != null && acc.executeCommand(cmd, settings)) {
                return "Acc Key-by-Key"
            }
        }

        applyToInAppPreview(cmd)
        return "In-App Preview"
    }

    private fun applyToInAppPreview(cmd: KeyboardCommand) {
        val current = _inAppPlaybackPreviewText.value
        val updated = when (cmd.type) {
            KeyActionType.TEXT_CHAR -> current + cmd.textValue
            KeyActionType.SPECIAL_KEY -> when (cmd.keyCode) {
                KeyEvent.KEYCODE_DEL -> if (current.isNotEmpty()) current.dropLast(1) else current
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> current + "\n"
                KeyEvent.KEYCODE_SPACE -> current + " "
                KeyEvent.KEYCODE_TAB -> current + "    "
                else -> current
            }
            KeyActionType.SHORTCUT -> current
            KeyActionType.DELAY -> current
        }
        _inAppPlaybackPreviewText.value = updated
    }

    // --- Floating Window Controls ---

    fun setFloatingMode(mode: FloatingMode) {
        refreshSystemPermissions()
        if (mode != FloatingMode.HIDDEN && !Settings.canDrawOverlays(appContext)) {
            _uiEvents.tryEmit(EngineUiEvent.RequestOverlayPermission)
            return
        }
        _floatingMode.value = mode
        val intent = Intent(appContext, FloatingOverlayService::class.java).apply {
            action = when (mode) {
                FloatingMode.HIDDEN -> FloatingOverlayService.ACTION_HIDE
                FloatingMode.EXPANDED -> FloatingOverlayService.ACTION_SHOW_EXPANDED
                FloatingMode.MINI -> FloatingOverlayService.ACTION_SHOW_MINI
            }
        }
        if (mode == FloatingMode.HIDDEN) {
            appContext.startService(intent)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }
        }
    }

    fun openMainWindowFromService() {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        appContext.startActivity(intent)
    }

    // --- Global & In-App Hotkey Routing ---

    fun handleKeyEvent(event: KeyEvent, fromAccessibilityService: Boolean): Boolean {
        val signature = "${event.downTime}:${event.eventTime}:${event.keyCode}:${event.action}"
        if (signature == lastProcessedKeySignature) {
            return lastProcessedKeyResult
        }

        // Consume ACTION_UP matching a hotkey that was consumed on ACTION_DOWN
        if (event.action == KeyEvent.ACTION_UP && consumedHotkeyDownTimes.remove(event.downTime)) {
            lastProcessedKeySignature = signature
            lastProcessedKeyResult = true
            return true
        }

        // Update live tester / shortcut capture first
        if (shortcutManager.reportKeyEventForTesterAndCapture(event)) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                consumedHotkeyDownTimes.add(event.downTime)
            }
            lastProcessedKeySignature = signature
            lastProcessedKeyResult = true
            return true
        }

        // Check assigned hotkey action
        val matchedAction = shortcutManager.matchAction(event)
        if (matchedAction != null) {
            consumedHotkeyDownTimes.add(event.downTime)
            executeShortcutAction(matchedAction)
            lastProcessedKeySignature = signature
            lastProcessedKeyResult = true
            return true
        }

        // Manual keyboard stop check during playback
        if (_playbackStatus.value == PlaybackStatus.PLAYING &&
            event.action == KeyEvent.ACTION_DOWN &&
            !KeyboardKeyMapper.isModifierOnlyKey(event.keyCode) &&
            !_playbackSettings.value.doNotStopOnManualKey
        ) {
            if (fromAccessibilityService) {
                stopPlayback()
                _statusText.value = "Stopped on manual keyboard input"
            }
        }

        // Record hardware key events when recording is active
        if (_recorderStatus.value == RecorderStatus.RECORDING && event.action == KeyEvent.ACTION_DOWN) {
            recordHardwareKeyEvent(event)
        }

        lastProcessedKeySignature = signature
        lastProcessedKeyResult = false
        return false // Never block normal typing!
    }

    fun executeShortcutAction(action: ShortcutAction) {
        when (action) {
            ShortcutAction.START_RECORDING -> startRecording()
            ShortcutAction.PAUSE_RECORDING -> pauseRecording()
            ShortcutAction.RESUME_RECORDING -> resumeRecording()
            ShortcutAction.STOP_RECORDING -> stopRecording()
            ShortcutAction.START_PLAYBACK -> playOnce()
            ShortcutAction.PAUSE_PLAYBACK -> pausePlayback()
            ShortcutAction.RESUME_PLAYBACK -> resumePlayback()
            ShortcutAction.STOP_PLAYBACK -> stopPlayback()
            ShortcutAction.REPEAT_PLAYBACK -> startRepeat()
            ShortcutAction.TOGGLE_FLOATING_WINDOW -> {
                val next = if (_floatingMode.value == FloatingMode.HIDDEN) FloatingMode.EXPANDED else FloatingMode.HIDDEN
                setFloatingMode(next)
            }
            ShortcutAction.MINIMIZE_WINDOW -> setFloatingMode(FloatingMode.MINI)
            ShortcutAction.RESTORE_WINDOW -> {
                if (_floatingMode.value == FloatingMode.MINI) {
                    setFloatingMode(FloatingMode.EXPANDED)
                } else {
                    openMainWindowFromService()
                }
            }
        }
    }

    companion object {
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

        internal fun isBatchablePlainTextCommand(cmd: KeyboardCommand): Boolean {
            if (cmd.modifiers != 0) return false
            return when (cmd.type) {
                KeyActionType.TEXT_CHAR -> cmd.textValue.isNotEmpty()
                KeyActionType.SPECIAL_KEY -> cmd.keyCode == KeyEvent.KEYCODE_SPACE && cmd.textValue == " "
                else -> false
            }
        }

        internal suspend fun executePlaybackPass(
            commands: List<KeyboardCommand>,
            iteration: Int = 1,
            readPlaybackStatus: () -> PlaybackStatus,
            readSettings: () -> MacroPlaybackSettings,
            nanoClock: () -> Long,
            delayProvider: suspend (Long) -> Unit,
            waitForPostSendClear: suspend () -> Unit = {},
            onStepDispatch: (KeyboardCommand, MacroPlaybackSettings) -> Unit = { _, _ -> },
            onBatchDispatch: ((List<KeyboardCommand>, String?, MacroPlaybackSettings) -> String)? = null,
            onProgressUpdate: (Int, String, MacroPlaybackSettings, PlaybackBenchmarkMetrics) -> Unit = { _, _, _, _ -> }
        ): PlaybackBenchmarkMetrics? {
            if (commands.isEmpty()) return null
            val initialSettings = readSettings()
            val passRef1xMs = commands.sumOf { initialSettings.effectiveBaseDelayMs(it.delayBeforeMs) }
            val initialExpectedTargetMs = kotlin.math.round(
                commands.sumOf { initialSettings.computeStepDelayDoubleMs(it.delayBeforeMs) }
            ).toLong()

            onProgressUpdate(
                0,
                commands.first().keyLabel,
                initialSettings,
                PlaybackBenchmarkMetrics(
                    requestedMultiplierX = initialSettings.speedMultiplier(),
                    isCustomDelayMode = initialSettings.timingMode == TimingMode.CUSTOM_SPEED || initialSettings.customStepDelayMs != null,
                    reference1xDurationMs = passRef1xMs,
                    expectedTargetDurationMs = initialExpectedTargetMs,
                    actualElapsedMs = 0L,
                    actualAchievedMultiplierX = 0f,
                    completedCommands = 0,
                    totalCommands = commands.size,
                    dispatchedBatches = 0,
                    executionPathLabel = "Starting",
                    isRunning = true,
                    lastPassTimestampMs = System.currentTimeMillis()
                )
            )

            val passStartNs = nanoClock()
            var pausedTotalNs = 0L
            var targetDeadlineNs = 0.0
            var expectedTargetAccumMs = 0.0
            var lastUiProgressUpdateNs = 0L
            var dispatchedBatches = 0
            var lastExecPath = "Idle"

            var index = 0
            while (index < commands.size) {
                if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    val pauseStartNs = nanoClock()
                    while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                        delayProvider(40L)
                    }
                    pausedTotalNs += (nanoClock() - pauseStartNs).coerceAtLeast(0L)
                }
                if (readPlaybackStatus() != PlaybackStatus.PLAYING) {
                    return null
                }

                // Read live settings before each chunk so speed / batching updates apply mid-run!
                val stepSettings = readSettings()
                val maxBatch = if (onBatchDispatch != null || stepSettings.smartBatchText) {
                    stepSettings.effectiveMaxBatchChars().coerceAtLeast(1)
                } else {
                    1
                }

                var endExclusive = index + 1
                if (maxBatch > 1 && isBatchablePlainTextCommand(commands[index])) {
                    while (endExclusive < commands.size &&
                        (endExclusive - index) < maxBatch &&
                        isBatchablePlainTextCommand(commands[endExclusive])
                    ) {
                        endExclusive++
                    }
                }

                val chunk = commands.subList(index, endExclusive)
                val batchText = if (chunk.size > 1) {
                    buildString(chunk.size) {
                        for (c in chunk) append(c.textValue)
                    }
                } else {
                    null
                }

                var chunkDelayDoubleMs = 0.0
                for (c in chunk) {
                    chunkDelayDoubleMs += stepSettings.computeStepDelayDoubleMs(c.delayBeforeMs)
                }
                expectedTargetAccumMs += chunkDelayDoubleMs
                targetDeadlineNs += chunkDelayDoubleMs * 1_000_000.0

                val activeBeforeWaitNs = (nanoClock() - passStartNs - pausedTotalNs).coerceAtLeast(0L)
                val waitNsNeeded = (targetDeadlineNs - activeBeforeWaitNs.toDouble()).coerceAtLeast(0.0)
                val waitMsNeeded = kotlin.math.floor(waitNsNeeded / 1_000_000.0).toLong().coerceAtLeast(0L)

                if (waitMsNeeded > 0L) {
                    val ok = waitRespectingPauseAndCancel(
                        totalMs = waitMsNeeded,
                        readPlaybackStatus = readPlaybackStatus,
                        nanoClock = nanoClock,
                        delayProvider = delayProvider
                    ) { pausedDeltaNs ->
                        pausedTotalNs += pausedDeltaNs
                    }
                    if (!ok) return null
                }

                if (chunk.first().type != KeyActionType.DELAY) {
                    waitForPostSendClear()
                }
                if (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                    val pauseStartNs = nanoClock()
                    while (readPlaybackStatus() == PlaybackStatus.PAUSED) {
                        delayProvider(40L)
                    }
                    pausedTotalNs += (nanoClock() - pauseStartNs).coerceAtLeast(0L)
                }
                if (readPlaybackStatus() != PlaybackStatus.PLAYING) return null

                dispatchedBatches++
                lastExecPath = if (onBatchDispatch != null) {
                    onBatchDispatch(chunk, batchText, stepSettings)
                } else {
                    for (cmdInChunk in chunk) {
                        onStepDispatch(cmdInChunk, stepSettings)
                    }
                    if (chunk.size > 1) "Batch" else "Key-by-Key"
                }

                val completedCount = endExclusive
                val postDispatchActiveNs = (nanoClock() - passStartNs - pausedTotalNs).coerceAtLeast(0L)
                // Rebase deadline clock only if actual execution slipped >50ms behind schedule
                if (postDispatchActiveNs.toDouble() - targetDeadlineNs > 50_000_000.0) {
                    targetDeadlineNs = postDispatchActiveNs.toDouble()
                }

                val isLast = endExclusive >= commands.size
                val shouldRefreshUi = waitMsNeeded >= 10L ||
                    index == 0 ||
                    isLast ||
                    (postDispatchActiveNs - lastUiProgressUpdateNs) >= 40_000_000L

                if (shouldRefreshUi) {
                    lastUiProgressUpdateNs = postDispatchActiveNs
                    val activeElapsedMs = (postDispatchActiveNs / 1_000_000L).coerceAtLeast(0L)
                    val partialRef1xMs = commands.take(completedCount).sumOf { stepSettings.effectiveBaseDelayMs(it.delayBeforeMs) }
                    val liveMeasuredX = if (activeElapsedMs > 0L && partialRef1xMs > 0L) {
                        (partialRef1xMs.toDouble() / activeElapsedMs.toDouble()).toFloat()
                    } else {
                        0f
                    }
                    val stepLabel = if (chunk.size > 1) "Batch(${chunk.size})" else chunk.first().keyLabel
                    onProgressUpdate(
                        endExclusive - 1,
                        stepLabel,
                        stepSettings,
                        PlaybackBenchmarkMetrics(
                            requestedMultiplierX = stepSettings.speedMultiplier(),
                            isCustomDelayMode = stepSettings.timingMode == TimingMode.CUSTOM_SPEED || stepSettings.customStepDelayMs != null,
                            reference1xDurationMs = passRef1xMs,
                            expectedTargetDurationMs = kotlin.math.round(expectedTargetAccumMs).toLong(),
                            actualElapsedMs = activeElapsedMs,
                            actualAchievedMultiplierX = liveMeasuredX,
                            completedCommands = completedCount,
                            totalCommands = commands.size,
                            dispatchedBatches = dispatchedBatches,
                            executionPathLabel = lastExecPath,
                            isRunning = !isLast,
                            lastPassTimestampMs = System.currentTimeMillis()
                        )
                    )
                }

                if (waitMsNeeded == 0L) {
                    yield()
                }
                index = endExclusive
            }

            val passEndActiveNs = (nanoClock() - passStartNs - pausedTotalNs).coerceAtLeast(0L)
            val finalActualMs = (passEndActiveNs / 1_000_000L).coerceAtLeast(0L)
            val endSettings = readSettings()
            val finalAchievedX = if (passRef1xMs > 0L && passEndActiveNs > 0L) {
                (passRef1xMs.toDouble() * 1_000_000.0 / passEndActiveNs.toDouble()).toFloat()
            } else {
                0f
            }
            return PlaybackBenchmarkMetrics(
                requestedMultiplierX = endSettings.speedMultiplier(),
                isCustomDelayMode = endSettings.timingMode == TimingMode.CUSTOM_SPEED || endSettings.customStepDelayMs != null,
                reference1xDurationMs = passRef1xMs,
                expectedTargetDurationMs = kotlin.math.round(expectedTargetAccumMs).toLong(),
                actualElapsedMs = finalActualMs,
                actualAchievedMultiplierX = finalAchievedX,
                completedCommands = commands.size,
                totalCommands = commands.size,
                dispatchedBatches = dispatchedBatches,
                executionPathLabel = lastExecPath,
                isRunning = false,
                lastPassTimestampMs = System.currentTimeMillis()
            )
        }
    }
}
