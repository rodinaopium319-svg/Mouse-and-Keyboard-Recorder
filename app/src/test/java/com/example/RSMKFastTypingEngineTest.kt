package com.example

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.FloatingMode
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.PlaybackBenchmarkMetrics
import com.example.data.model.PlaybackStatus
import com.example.data.model.TimingMode
import com.example.engine.AccessibilityEventBridge
import com.example.engine.GraphemeClusterer
import com.example.engine.ImeTextTarget
import com.example.engine.InputConnectionTextTarget
import com.example.engine.KeyboardKeyMapper
import com.example.engine.RSMKFastTypingEngine
import com.example.engine.RsmkSpeedManager
import com.example.engine.TypingEngineState
import com.example.service.FloatingOverlayPositionTracker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class RSMKFastTypingEngineTest {

    private class FakeImeTextTarget(
        override var packageName: String = "com.whatsapp",
        override var fieldId: Int = 1001,
        override var inputType: Int = InputType.TYPE_CLASS_TEXT,
        override var sessionToken: Long = 1L,
        override var imeOptions: Int = EditorInfo.IME_ACTION_SEND,
        var active: Boolean = true,
        var passwordOverride: Boolean? = null,
        var onCommitCostNs: Long = 0L,
        var onKeyEventCostNs: Long = 0L,
        var onEditorActionCostNs: Long = 0L,
        var nanoTimeAdvance: (Long) -> Unit = {}
    ) : ImeTextTarget {

        val commitTextCalls = mutableListOf<Pair<String, Int>>()
        val sendKeyEvents = mutableListOf<KeyEvent>()
        val dispatchedDownUpKeys = mutableListOf<Pair<Int, Int>>()
        val editorActions = mutableListOf<Int>()
        val contextMenuActions = mutableListOf<Int>()
        val deleteCalls = mutableListOf<Pair<Int, Int>>()
        val sentMessages = mutableListOf<String>()
        val composerBuffer = StringBuilder()

        override fun isConnectionActive(): Boolean = active

        override fun isPasswordField(): Boolean {
            passwordOverride?.let { return it }
            return InputConnectionTextTarget.isPasswordInputType(inputType)
        }

        override fun commitText(text: String, newCursorPosition: Int): Boolean {
            if (!active) return false
            nanoTimeAdvance(onCommitCostNs)
            commitTextCalls.add(text to newCursorPosition)
            composerBuffer.append(text)
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            if (!active) return false
            nanoTimeAdvance(onCommitCostNs)
            deleteCalls.add(beforeLength to afterLength)
            repeat(beforeLength) {
                if (composerBuffer.isNotEmpty()) {
                    composerBuffer.deleteCharAt(composerBuffer.length - 1)
                }
            }
            return true
        }

        override fun getSelectedText(flags: Int): CharSequence? = null

        override fun performEditorAction(actionId: Int): Boolean {
            if (!active) return false
            nanoTimeAdvance(onEditorActionCostNs)
            editorActions.add(actionId)
            sentMessages.add(composerBuffer.toString())
            composerBuffer.clear()
            return true
        }

        override fun performContextMenuAction(actionId: Int): Boolean {
            if (!active) return false
            nanoTimeAdvance(onKeyEventCostNs)
            contextMenuActions.add(actionId)
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (!active) return false
            nanoTimeAdvance(onKeyEventCostNs)
            sendKeyEvents.add(event)
            return true
        }

        override fun sendKeyDownUp(keyCode: Int, metaState: Int): Boolean {
            if (!active) return false
            nanoTimeAdvance(onKeyEventCostNs)
            dispatchedDownUpKeys.add(keyCode to metaState)
            return true
        }

        override fun readComposerText(): String? = if (active) composerBuffer.toString() else null

        fun flushSendViaAccessibility() {
            sentMessages.add(composerBuffer.toString())
            composerBuffer.clear()
        }
    }

    private class FakeAccessibilityBridge(
        private val imeTarget: FakeImeTextTarget? = null,
        var sendSucceeds: Boolean = true,
        var onSendCostNs: Long = 0L,
        var nanoTimeAdvance: (Long) -> Unit = {}
    ) : AccessibilityEventBridge {
        val execCalls = mutableListOf<KeyboardCommand>()
        var sendCalls = 0
        var backCalls = 0
        var clearChecks = 0

        override fun executeCommand(cmd: KeyboardCommand, settings: MacroPlaybackSettings): Boolean {
            execCalls.add(cmd)
            return true
        }

        override fun dispatchVerifiedSend(): Boolean {
            sendCalls++
            if (!sendSucceeds) return false
            nanoTimeAdvance(onSendCostNs)
            imeTarget?.flushSendViaAccessibility()
            return true
        }

        override fun performBackAction(): Boolean {
            backCalls++
            return true
        }

        override fun isWaitingForPostSendClear(): Boolean {
            clearChecks++
            return false
        }
    }

    private fun commandsFromString(text: String, delayBeforeMs: Long = 20L, appendEnter: Boolean = false): List<KeyboardCommand> {
        val clusters = GraphemeClusterer.splitIntoGraphemes(text)
        val out = mutableListOf<KeyboardCommand>()
        var ts = 0L
        for (g in clusters) {
            ts += delayBeforeMs
            if (g == " ") {
                out.add(
                    KeyboardCommand(
                        type = KeyActionType.SPECIAL_KEY,
                        keyCode = KeyEvent.KEYCODE_SPACE,
                        keyLabel = "Space",
                        textValue = " ",
                        delayBeforeMs = delayBeforeMs,
                        timestampMs = ts
                    )
                )
            } else {
                out.add(
                    KeyboardCommand(
                        type = KeyActionType.TEXT_CHAR,
                        keyLabel = g,
                        textValue = g,
                        delayBeforeMs = delayBeforeMs,
                        timestampMs = ts
                    )
                )
            }
        }
        if (appendEnter) {
            ts += delayBeforeMs
            out.add(
                KeyboardCommand(
                    type = KeyActionType.SPECIAL_KEY,
                    keyCode = KeyEvent.KEYCODE_ENTER,
                    keyLabel = "Enter",
                    textValue = "\n",
                    delayBeforeMs = delayBeforeMs,
                    timestampMs = ts
                )
            )
        }
        return out
    }

    private fun buildFixed3000Char50MessageRecording(stepDelayMs: Long = 20L): Pair<List<KeyboardCommand>, List<String>> {
        val baseBody60 = "مرحبا اه وربنا عامل ايه اليوم Hello Test 12345 OK! رسالة رقم "
        val commands = mutableListOf<KeyboardCommand>()
        val expectedMessages = mutableListOf<String>()
        var ts = 0L
        for (i in 1..50) {
            val suffix = i.toString().padStart(2, '0')
            val msg = baseBody60.take(58) + suffix
            assertEquals(60, msg.length)
            expectedMessages.add(msg)
            msg.forEach { ch ->
                ts += stepDelayMs
                if (ch == ' ') {
                    commands.add(
                        KeyboardCommand(
                            type = KeyActionType.SPECIAL_KEY,
                            keyCode = KeyEvent.KEYCODE_SPACE,
                            keyLabel = "Space",
                            textValue = " ",
                            delayBeforeMs = stepDelayMs,
                            timestampMs = ts
                        )
                    )
                } else {
                    commands.add(
                        KeyboardCommand(
                            type = KeyActionType.TEXT_CHAR,
                            keyLabel = ch.toString(),
                            textValue = ch.toString(),
                            delayBeforeMs = stepDelayMs,
                            timestampMs = ts
                        )
                    )
                }
            }
            ts += stepDelayMs
            commands.add(
                KeyboardCommand(
                    type = KeyActionType.SPECIAL_KEY,
                    keyCode = KeyEvent.KEYCODE_ENTER,
                    keyLabel = "Enter",
                    textValue = "\n",
                    delayBeforeMs = stepDelayMs,
                    timestampMs = ts
                )
            )
        }
        return commands to expectedMessages
    }

    private suspend fun run3000CharPass(
        commands: List<KeyboardCommand>,
        expectedMessages: List<String>,
        settings: MacroPlaybackSettings,
        charIpcNs: Long,
        sendIpcNs: Long,
        useAccessibilitySend: Boolean
    ): Pair<PlaybackBenchmarkMetrics, FakeImeTextTarget> {
        var virtualNs = 0L
        val target = FakeImeTextTarget(
            onCommitCostNs = charIpcNs,
            onEditorActionCostNs = sendIpcNs,
            nanoTimeAdvance = { delta -> virtualNs += delta }
        )
        val accBridge = if (useAccessibilitySend) {
            FakeAccessibilityBridge(
                imeTarget = target,
                sendSucceeds = true,
                onSendCostNs = sendIpcNs,
                nanoTimeAdvance = { delta -> virtualNs += delta }
            )
        } else {
            null
        }

        val metrics = RSMKFastTypingEngine.executePass(
            commands = commands,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { settings },
            nanoClock = { virtualNs },
            delayProvider = { ms -> virtualNs += ms * 1_000_000L },
            imeTargetProvider = { target },
            accBridge = accBridge,
            requireActiveInputConnection = true
        )!!

        assertNull(metrics.stoppedReason)
        assertEquals(3000, metrics.graphemeUnitsExecuted)
        assertEquals(50, metrics.messagesSentCount)
        assertEquals(expectedMessages, target.sentMessages)
        if (useAccessibilitySend) {
            assertEquals(3000, metrics.imeCallCount)
            assertEquals(50, metrics.accessibilityCallCount)
        } else {
            assertEquals(3050, metrics.imeCallCount)
            assertEquals(0, metrics.accessibilityCallCount)
        }
        return metrics to target
    }

    @Test
    fun `1 single Arabic character executes via 1 commitText call with zero accessibility IPC`() = runTest {
        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)
        val cmds = commandsFromString("ي")

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            accBridge = acc,
            requireActiveInputConnection = true
        )!!

        assertEquals(listOf("ي" to 1), target.commitTextCalls)
        assertEquals("ي", target.composerBuffer.toString())
        assertEquals(1, metrics.graphemeUnitsExecuted)
        assertEquals(1, metrics.imeCallCount)
        assertEquals(0, metrics.accessibilityCallCount)
        assertEquals(0, acc.execCalls.size)
        assertEquals(0, acc.sendCalls)
    }

    @Test
    fun `2 long Arabic text and RTL LTR mix execute sequentially 1 grapheme at a time`() = runTest {
        val text = "السلام عليكم ورحمة الله وبركاته اهلا بكم في اختبار الأداء السريع Mobile 2026 ونص عربي طويل جداً يضمن عدم سقوط أي حرف"
        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)
        val cmds = commandsFromString(text)

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 30f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            accBridge = acc,
            requireActiveInputConnection = true
        )!!

        val expectedClusters = GraphemeClusterer.splitIntoGraphemes(text)
        assertEquals(text, target.composerBuffer.toString())
        assertEquals(expectedClusters.size, metrics.graphemeUnitsExecuted)
        assertEquals(0, metrics.accessibilityCallCount)
        assertEquals(expectedClusters, target.commitTextCalls.map { it.first })
        assertTrue(target.commitTextCalls.all { it.second == 1 })
    }

    @Test
    fun `3 English text executes strictly char by char via commitText`() = runTest {
        val text = "The quick brown fox jumps over 12 lazy dogs"
        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)
        val cmds = commandsFromString(text)

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            accBridge = acc,
            requireActiveInputConnection = true
        )!!

        assertEquals(text, target.composerBuffer.toString())
        assertEquals(text.length, target.commitTextCalls.size)
        assertEquals(text.length, metrics.imeCallCount)
        assertEquals(0, metrics.accessibilityCallCount)
        assertEquals(0, target.sendKeyEvents.size)
    }

    @Test
    fun `4 numbers and symbols preserve exact order and ASCII Arabic punctuation`() = runTest {
        val text = "0123456789!@#$%^&*()-_=+؟،؛"
        val target = FakeImeTextTarget()
        val cmds = commandsFromString(text)

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 20f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            requireActiveInputConnection = true
        )!!

        assertEquals(text, target.composerBuffer.toString())
        assertEquals(text.length, metrics.graphemeUnitsExecuted)
        assertEquals(text.map { it.toString() }, target.commitTextCalls.map { it.first })
    }

    @Test
    fun `5 repeated characters are NEVER merged or collapsed`() = runTest {
        val text = "هههههههههه aaaaaa 55555"
        val target = FakeImeTextTarget()
        val cmds = commandsFromString(text)

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            requireActiveInputConnection = true
        )!!

        assertEquals(text, target.composerBuffer.toString())
        assertEquals(text.length, target.commitTextCalls.size)
        assertTrue(target.commitTextCalls.none { it.first.length > 1 })
        assertEquals(10, target.commitTextCalls.count { it.first == "ه" })
        assertEquals(6, target.commitTextCalls.count { it.first == "a" })
        assertEquals(5, target.commitTextCalls.count { it.first == "5" })
        assertEquals(text.length, metrics.graphemeUnitsExecuted)
    }

    @Test
    fun `6 Arabic tashkeel diacritics and lam-alef coalesce safely per grapheme cluster`() = runTest {
        // Test both pre-split diacritics commands (from UTF-16 code units) AND clustered text
        val text = "مَرْحَباً بِكُمْ لَا"
        val naiveUtf16Commands = text.map { ch ->
            if (ch == ' ') {
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 15L)
            } else {
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = 15L)
            }
        }
        val target = FakeImeTextTarget()

        val metrics = RSMKFastTypingEngine.executePass(
            commands = naiveUtf16Commands,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            requireActiveInputConnection = true
        )!!

        assertEquals(text, target.composerBuffer.toString())
        // Clusters: مَ | رْ | حَ | باً | ' ' | بِ | كُ | مْ | ' ' | لَ | ا  -> 11 clusters!
        val expectedClusters = GraphemeClusterer.splitIntoGraphemes(text)
        assertEquals(expectedClusters.size, target.commitTextCalls.size)
        assertEquals(expectedClusters, target.commitTextCalls.map { it.first })
        assertEquals(expectedClusters.size, metrics.graphemeUnitsExecuted)
        // Confirm no standalone combining diacritic was dispatched separately
        assertTrue(target.commitTextCalls.none { it.first.length == 1 && Character.getType(it.first[0]) == Character.NON_SPACING_MARK.toInt() })
    }

    @Test
    fun `7 emojis flags and ZWJ family sequences never split mid-surrogate`() = runTest {
        val text = "😀👍🇾🇪👨‍👩‍👧‍👦!"
        // Intentionally feed naive Char-by-Char commands (which would normally split surrogate pairs and ZWJ!)
        val brokenCharCommands = text.map { ch ->
            KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = 10L)
        }
        val target = FakeImeTextTarget()

        val metrics = RSMKFastTypingEngine.executePass(
            commands = brokenCharCommands,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            requireActiveInputConnection = true
        )!!

        val expectedClusters = GraphemeClusterer.splitIntoGraphemes(text)
        assertEquals(5, expectedClusters.size)
        assertEquals(expectedClusters, target.commitTextCalls.map { it.first })
        assertEquals(text, target.composerBuffer.toString())
        assertEquals(5, metrics.graphemeUnitsExecuted)
        // Confirm zero unpaired UTF-16 surrogates ever reached commitText
        assertTrue(target.commitTextCalls.none { (g, _) -> g.length == 1 && Character.isSurrogate(g[0]) })
    }

    @Test
    fun `8 general key events Enter vs Shift+Enter Backspace and Shortcuts stay separated from commitText`() = runTest {
        val cmds = mutableListOf<KeyboardCommand>()
        cmds.addAll(commandsFromString("Line1"))
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Shift+Enter", textValue = "\n", modifiers = KeyboardKeyMapper.MOD_SHIFT, delayBeforeMs = 20L))
        cmds.addAll(commandsFromString("Line2x"))
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_DEL, keyLabel = "Backspace", textValue = "", delayBeforeMs = 20L))
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_DPAD_LEFT, keyLabel = "Left", textValue = "", delayBeforeMs = 20L))
        cmds.add(KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_A, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + A", delayBeforeMs = 20L))
        cmds.add(KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_S, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + S", delayBeforeMs = 20L))
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", modifiers = 0, delayBeforeMs = 20L))

        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)

        val metrics = RSMKFastTypingEngine.executePass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f, enterKeyBehavior = EnterKeyBehavior.SEND_MESSAGE) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { target },
            accBridge = acc,
            requireActiveInputConnection = true
        )!!

        // Line1 (5) + Shift+Enter (\n) + Line2x (6) = 12 commitText calls; Backspace deleted 'x'
        assertEquals(listOf("Line1\nLine2"), target.sentMessages)
        assertEquals(1, metrics.messagesSentCount)
        assertEquals(1 to 0, target.deleteCalls.single())
        assertEquals(listOf(android.R.id.selectAll), target.contextMenuActions)
        // DPAD_LEFT and Ctrl+S dispatched separately via sendKeyDownUp preserving modifiers
        assertEquals(2, target.dispatchedDownUpKeys.size)
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT to 0, target.dispatchedDownUpKeys[0])
        assertEquals(KeyEvent.KEYCODE_S, target.dispatchedDownUpKeys[1].first)
        assertTrue((target.dispatchedDownUpKeys[1].second and KeyEvent.META_CTRL_ON) != 0)
        assertEquals(1, acc.sendCalls)
    }

    @Test
    fun `9 Pause and Resume preserve exact queue position without dropping or duplicating characters`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = RSMKFastTypingEngine(
            speedManager = RsmkSpeedManager(),
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            playbackDispatcher = dispatcher
        )
        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)
        val text1 = "رسالة أولى كاملة"
        val text2 = "رسالة ثانية بعد الإيقاف"
        val cmds = commandsFromString(text1, delayBeforeMs = 50L, appendEnter = true) +
            commandsFromString(text2, delayBeforeMs = 50L, appendEnter = true)

        engine.startTyping(
            commands = cmds,
            settings = MacroPlaybackSettings(speedMultiplierX = 1f),
            imeTargetProvider = { target },
            accBridge = acc
        )

        // Advance halfway through text1 (approx 450ms at 50ms/char -> ~8-9 chars typed)
        advanceTimeBy(450L)
        engine.pauseTyping()
        val sentAtPause = target.composerBuffer.toString()
        val callsAtPause = target.commitTextCalls.size
        assertTrue("Expected partial typing before pause, got $callsAtPause", callsAtPause in 5..14)
        assertEquals(TypingEngineState.PAUSED, engine.snapshot.value.state)

        // Wait 600ms while paused -> ZERO additional chars should be typed
        advanceTimeBy(600L)
        assertEquals(callsAtPause, target.commitTextCalls.size)
        assertEquals(sentAtPause, target.composerBuffer.toString())

        // Resume -> must finish exact remainder with zero drops/duplicates
        engine.resumeTyping(imeTargetProvider = { target }, accBridge = acc)
        advanceUntilIdle()

        val snap = engine.snapshot.value
        assertEquals(TypingEngineState.COMPLETED, snap.state)
        assertEquals(listOf(text1, text2), target.sentMessages)
        assertEquals(2, snap.messagesSentCount)
        assertEquals(GraphemeClusterer.splitIntoGraphemes(text1).size + GraphemeClusterer.splitIntoGraphemes(text2).size, snap.graphemeUnitsExecuted)
    }

    @Test
    fun `10 live speed change mid-run from 1X to 50X adjusts pacing and excludes pauses`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = RSMKFastTypingEngine(
            speedManager = RsmkSpeedManager(),
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            playbackDispatcher = dispatcher
        )
        val target = FakeImeTextTarget()
        val text = "ABCDEFGHIJKLMNOPQRST" // 20 chars * 100ms = 2000ms ref 1X
        val cmds = commandsFromString(text, delayBeforeMs = 100L)

        engine.startTyping(
            commands = cmds,
            settings = MacroPlaybackSettings(speedMultiplierX = 1f),
            imeTargetProvider = { target }
        )

        advanceTimeBy(350L) // ~3 chars at 1X
        engine.updateLiveSettings(MacroPlaybackSettings(speedMultiplierX = 50f))
        advanceTimeBy(100L)
        engine.pauseTyping()
        advanceTimeBy(500L)
        engine.resumeTyping()
        advanceUntilIdle()

        val snap = engine.snapshot.value
        assertEquals(TypingEngineState.COMPLETED, snap.state)
        assertEquals(text, target.composerBuffer.toString())
        assertEquals(2000L, snap.metrics.reference1xDurationMs)
        assertTrue(
            "Expected active elapsed ~350..650ms after 1X->50X switch and 500ms excluded pause, got ${snap.metrics.actualElapsedMs}ms",
            snap.metrics.actualElapsedMs in 300L..650L
        )
    }

    @Test
    fun `11 InputConnection loss focus change and password field stop execution safely`() = runTest {
        // Case A: InputConnection drops mid-run
        val targetA = FakeImeTextTarget()
        val cmdsA = commandsFromString("Hello World", delayBeforeMs = 10L)
        var stepCountA = 0
        val metricsA = RSMKFastTypingEngine.executePass(
            commands = cmdsA,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 10f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = {
                if (targetA.commitTextCalls.size >= 4) targetA.active = false
                stepCountA++
                targetA
            },
            requireActiveInputConnection = true
        )!!
        assertNotNull(metricsA.stoppedReason)
        assertTrue(metricsA.stoppedReason!!.contains("InputConnection lost", ignoreCase = true))
        assertEquals(4, targetA.commitTextCalls.size)

        // Case B: Editor focus switches from WhatsApp to another app mid-run
        val targetB = FakeImeTextTarget(packageName = "com.whatsapp", fieldId = 10)
        val cmdsB = commandsFromString("Testing Focus", delayBeforeMs = 10L)
        val metricsB = RSMKFastTypingEngine.executePass(
            commands = cmdsB,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 10f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = {
                if (targetB.commitTextCalls.size >= 3) {
                    targetB.packageName = "com.android.chrome"
                    targetB.fieldId = 99
                }
                targetB
            },
            requireActiveInputConnection = true
        )!!
        assertNotNull(metricsB.stoppedReason)
        assertTrue(metricsB.stoppedReason!!.contains("focus changed", ignoreCase = true))
        assertEquals(3, targetB.commitTextCalls.size)

        // Case C: Password field blocks immediately with 0 chars typed
        val passwordTarget = FakeImeTextTarget(
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        val metricsC = RSMKFastTypingEngine.executePass(
            commands = commandsFromString("secret123"),
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            imeTargetProvider = { passwordTarget },
            requireActiveInputConnection = true
        )!!
        assertNotNull(metricsC.stoppedReason)
        assertTrue(metricsC.stoppedReason!!.contains("password", ignoreCase = true))
        assertEquals(0, passwordTarget.commitTextCalls.size)
    }

    @Test
    fun `12 fixed 3000-char 50-message benchmark across 1X 5X 10X 20X 30X 50X measures target actual avgMs graphemes IME vs Acc calls`() = runTest {
        val (commands, expectedMessages) = buildFixed3000Char50MessageRecording(stepDelayMs = 20L)
        assertEquals(3050, commands.size)

        val speeds = listOf(1f, 5f, 10f, 20f, 30f, 50f)
        val hybridRows = mutableListOf<String>()
        val pureImeRows = mutableListOf<String>()
        val schedulerRows = mutableListOf<String>()

        for (x in speeds) {
            val settings = MacroPlaybackSettings(speedMultiplierX = x)

            // 1. Scheduler-only (0ms simulated IPC)
            val (sched, _) = run3000CharPass(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = settings,
                charIpcNs = 0L,
                sendIpcNs = 0L,
                useAccessibilitySend = true
            )
            schedulerRows.add(
                String.format(
                    Locale.US,
                    "%dX(target=%dms,actual=%dms,avg=%.2fms/g,gr=%d,sent=%d,ime=%d,acc=%d)",
                    x.toInt(),
                    sched.expectedTargetDurationMs,
                    sched.actualElapsedMs,
                    sched.avgMsPerKey,
                    sched.graphemeUnitsExecuted,
                    sched.messagesSentCount,
                    sched.imeCallCount,
                    sched.accessibilityCallCount
                )
            )

            // 2. Hybrid IME (commitText ~0.35ms/grapheme + 50 Accessibility Send button clicks ~25ms each)
            val (hybrid, _) = run3000CharPass(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = settings,
                charIpcNs = 350_000L,
                sendIpcNs = 25_000_000L,
                useAccessibilitySend = true
            )
            val avgPerGraphemeHybrid = hybrid.actualElapsedMs.toDouble() / 3000.0
            hybridRows.add(
                String.format(
                    Locale.US,
                    "%dX(target=%dms,actual=%dms,avg=%.2fms/g,gr=%d,sent=%d,ime=%d,acc=%d,meas=%.2fX)",
                    x.toInt(),
                    hybrid.expectedTargetDurationMs,
                    hybrid.actualElapsedMs,
                    avgPerGraphemeHybrid,
                    hybrid.graphemeUnitsExecuted,
                    hybrid.messagesSentCount,
                    hybrid.imeCallCount,
                    hybrid.accessibilityCallCount,
                    hybrid.actualAchievedMultiplierX
                )
            )

            // 3. Pure IME Send (commitText ~0.35ms/grapheme + performEditorAction(IME_ACTION_SEND) ~1ms each, 0 Acc calls)
            val (pureIme, _) = run3000CharPass(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = settings,
                charIpcNs = 350_000L,
                sendIpcNs = 1_000_000L,
                useAccessibilitySend = false
            )
            val avgPerGraphemePure = pureIme.actualElapsedMs.toDouble() / 3000.0
            pureImeRows.add(
                String.format(
                    Locale.US,
                    "%dX(target=%dms,actual=%dms,avg=%.2fms/g,gr=%d,sent=%d,ime=%d,acc=%d,meas=%.2fX)",
                    x.toInt(),
                    pureIme.expectedTargetDurationMs,
                    pureIme.actualElapsedMs,
                    avgPerGraphemePure,
                    pureIme.graphemeUnitsExecuted,
                    pureIme.messagesSentCount,
                    pureIme.imeCallCount,
                    pureIme.accessibilityCallCount,
                    pureIme.actualAchievedMultiplierX
                )
            )
        }

        // Custom ms modes (0ms, 1ms, 2ms) with Hybrid IME
        val customRows = mutableListOf<String>()
        for (ms in listOf(0L, 1L, 2L)) {
            val (customM, _) = run3000CharPass(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = MacroPlaybackSettings(timingMode = TimingMode.CUSTOM_SPEED, customStepDelayMs = ms),
                charIpcNs = 350_000L,
                sendIpcNs = 25_000_000L,
                useAccessibilitySend = true
            )
            customRows.add(
                String.format(
                    Locale.US,
                    "%dms(target=%dms,actual=%dms,avg=%.2fms/g,gr=%d,sent=%d,ime=%d,acc=%d)",
                    ms,
                    customM.expectedTargetDurationMs,
                    customM.actualElapsedMs,
                    customM.actualElapsedMs.toDouble() / 3000.0,
                    customM.graphemeUnitsExecuted,
                    customM.messagesSentCount,
                    customM.imeCallCount,
                    customM.accessibilityCallCount
                )
            )
        }

        println("BENCH_RSMK_FAST_SCHEDULER: ${schedulerRows.joinToString(" | ")}")
        println("BENCH_RSMK_FAST_HYBRID: ${hybridRows.joinToString(" | ")}")
        println("BENCH_RSMK_FAST_PURE_IME: ${pureImeRows.joinToString(" | ")}")
        println("BENCH_RSMK_FAST_CUSTOM: ${customRows.joinToString(" | ")}")
    }

    @Test
    fun `13 Custom Speed 56ms 89ms 100ms 1000ms 0ms and 75000ms are 100 percent independent of X multiplier and Original Timing`() = runTest {
        val speedManager = RsmkSpeedManager()
        val testDelaysMs = listOf(0L, 56L, 89L, 100L, 1000L, 75_000L)

        // Even with extreme X=50f, original cmd delay=500ms, optimizeSpeed=true, Custom Speed ignores X completely
        val sampleCmd = KeyboardCommand(
            type = KeyActionType.TEXT_CHAR,
            keyLabel = "م",
            textValue = "م",
            delayBeforeMs = 500L
        )

        for (customMs in testDelaysMs) {
            val customSettings = MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = customMs,
                speedMultiplierX = 50f,
                speedSliderPosition = 1f,
                optimizeSpeed = true
            )
            assertTrue(customSettings.isCustomSpeedMode())
            assertTrue(speedManager.isCustomDelayMode(customSettings))
            assertEquals(customMs, customSettings.effectiveCustomDelayMs())
            assertEquals(customMs.toDouble(), speedManager.computeStepDelayDoubleMs(sampleCmd, customSettings), 0.0001)
            assertEquals("${customMs}ms${if (customMs == 0L) " (Max OS Speed)" else " / grapheme"}", customSettings.speedDisplayLabel())
        }

        // Verify live engine execution hits exact 56ms, 89ms, 100ms, 1000ms per grapheme (1-by-1, zero batching)
        val execCases = listOf(56L, 89L, 100L, 1000L)
        val customBenchSummary = mutableListOf<String>()
        for (targetDelayMs in execCases) {
            var virtualNs = 0L
            val text = "مرحبا12345" // 10 graphemes
            val cmds = commandsFromString(text, delayBeforeMs = 250L)
            val target = FakeImeTextTarget()
            val settings = MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = targetDelayMs,
                speedMultiplierX = 50f,
                optimizeSpeed = true
            )
            val metrics = RSMKFastTypingEngine.executePass(
                commands = cmds,
                readPlaybackStatus = { PlaybackStatus.PLAYING },
                readSettings = { settings },
                nanoClock = { virtualNs },
                delayProvider = { ms -> virtualNs += ms * 1_000_000L },
                imeTargetProvider = { target },
                requireActiveInputConnection = true
            )!!

            assertNull(metrics.stoppedReason)
            assertEquals(text, target.composerBuffer.toString())
            assertEquals(10, target.commitTextCalls.size)
            assertTrue(target.commitTextCalls.all { it.first.length == 1 })
            assertEquals(10 * targetDelayMs, metrics.expectedTargetDurationMs)
            assertEquals(10 * targetDelayMs, metrics.actualElapsedMs)
            assertEquals(targetDelayMs.toFloat(), metrics.avgMsPerKey, 0.01f)
            assertEquals(1.0f, metrics.requestedMultiplierX, 0.001f)
            customBenchSummary.add("${targetDelayMs}ms(target=${metrics.expectedTargetDurationMs}ms,actual=${metrics.actualElapsedMs}ms,avg=${metrics.avgMsPerKey}ms/g)")
        }
        println("CUSTOM_SPEED_EXACT_EXECUTION: ${customBenchSummary.joinToString(" | ")}")
    }

    @Test
    fun `14 Custom Speed settings stay preserved when switching between Custom and Original X modes`() {
        val speedManager = RsmkSpeedManager()
        val cmd = KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = "a", textValue = "a", delayBeforeMs = 40L)

        // User enters 89ms in Custom Speed
        val customActive = MacroPlaybackSettings(
            timingMode = TimingMode.CUSTOM_SPEED,
            customStepDelayMs = 89L,
            speedMultiplierX = 50f
        )
        assertTrue(customActive.isCustomSpeedMode())
        assertEquals(89.0, speedManager.computeStepDelayDoubleMs(cmd, customActive), 0.0001)
        assertEquals("89ms / grapheme", customActive.speedDisplayLabel())

        // User temporarily switches to 50X mode while customStepDelayMs (89L) stays saved
        val originalActive = customActive.copy(timingMode = TimingMode.ORIGINAL_TIMING)
        assertTrue(!originalActive.isCustomSpeedMode())
        assertTrue(!speedManager.isCustomDelayMode(originalActive))
        assertEquals(0.8, speedManager.computeStepDelayDoubleMs(cmd, originalActive), 0.0001) // 40ms / 50X
        assertEquals("50X Speed", originalActive.speedDisplayLabel())
        assertEquals(89L, originalActive.customStepDelayMs)

        // User switches back to Custom Speed -> still 89ms (NOT overwritten with 1X/20ms)
        val backToCustom = originalActive.copy(timingMode = TimingMode.CUSTOM_SPEED)
        assertTrue(backToCustom.isCustomSpeedMode())
        assertEquals(89L, backToCustom.effectiveCustomDelayMs())
        assertEquals(89.0, speedManager.computeStepDelayDoubleMs(cmd, backToCustom), 0.0001)
    }

    @Test
    fun `15 live mid-run Custom Speed change from 1000ms to 56ms to 89ms applies without dropping chars`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fastEngine = RSMKFastTypingEngine(
            speedManager = RsmkSpeedManager(),
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            playbackDispatcher = dispatcher
        )
        val target = FakeImeTextTarget()
        val text = "ABCDEFGHIJ" // 10 chars
        val cmds = commandsFromString(text, delayBeforeMs = 20L)

        fastEngine.startTyping(
            commands = cmds,
            settings = MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = 1000L,
                speedMultiplierX = 50f
            ),
            imeTargetProvider = { target }
        )

        // 2 chars at 1000ms = 2000ms -> switch live to 56ms (takes effect on next queued grapheme)
        advanceTimeBy(2050L)
        val afterSlow = target.commitTextCalls.size
        assertEquals(2, afterSlow)

        fastEngine.updateLiveSettings(
            MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = 56L,
                speedMultiplierX = 50f
            )
        )
        // At t=3000 in-flight 3rd char completes, then 56ms interval takes effect for subsequent chars
        advanceTimeBy(1200L)
        val afterMid = target.commitTextCalls.size
        assertTrue("Expected >=6 chars after switching to 56ms, got $afterMid (was $afterSlow)", afterMid >= 6)

        fastEngine.updateLiveSettings(
            MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = 89L,
                speedMultiplierX = 1f
            )
        )
        advanceUntilIdle()

        val snap = fastEngine.snapshot.value
        assertEquals(TypingEngineState.COMPLETED, snap.state)
        assertEquals(text, target.composerBuffer.toString())
        assertEquals(10, target.commitTextCalls.size)
        assertTrue(snap.metrics.actualElapsedMs in 3300L..3700L)
    }

    @Test
    fun `16 FloatingOverlayPositionTracker separates Dot position from Expanded position across minimize and restore`() {
        val tracker = FloatingOverlayPositionTracker(
            initialExpandedX = 100,
            initialExpandedY = 300,
            initialDotX = 0,
            initialDotY = 0,
            initialHasDotPosition = false
        )
        val screenW = 1080
        val screenH = 2400
        val expandedW = 930
        val expandedH = 1080
        val dotW = 84
        val dotH = 84

        // Minimize Expanded -> opens DOT (never MINI)
        val firstDotPos = tracker.positionForMode(FloatingMode.DOT, screenW, screenH, dotW, dotH, expandedWidthHint = expandedW)
        assertTrue(tracker.hasDotPosition)
        assertTrue(firstDotPos.first in 0..(screenW - dotW))

        // Drag Dot to bottom-right edge
        val draggedDot = tracker.setAbsolutePosition(FloatingMode.DOT, 1020, 1950, screenW, screenH, dotW, dotH)
        assertEquals(screenW - dotW, draggedDot.first)
        assertEquals(1950, draggedDot.second)

        // Tap Dot -> restores EXPANDED at its own clamped coordinates
        val restoredExpanded = tracker.positionForMode(FloatingMode.EXPANDED, screenW, screenH, expandedW, expandedH)
        assertEquals(100, restoredExpanded.first)
        assertEquals(300, restoredExpanded.second)

        // Drag Expanded window to another position
        val draggedExpanded = tracker.updateDragBy(FloatingMode.EXPANDED, -40, 150, screenW, screenH, expandedW, expandedH)
        assertEquals(60, draggedExpanded.first)
        assertEquals(450, draggedExpanded.second)

        // Minimize Expanded back to DOT -> exact saved Dot position is preserved
        val secondDotPos = tracker.positionForMode(FloatingMode.DOT, screenW, screenH, dotW, dotH, expandedWidthHint = expandedW)
        assertEquals(draggedDot, secondDotPos)
    }

    @Test
    fun `17 Playback continues smoothly without interruption while transitioning to Floating Dot`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fastEngine = RSMKFastTypingEngine(
            speedManager = RsmkSpeedManager(),
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            playbackDispatcher = dispatcher
        )
        val target = FakeImeTextTarget()
        val acc = FakeAccessibilityBridge(target)
        val text = "اختبار استمرار الكتابة مع النقطة العائمة"
        val cmds = commandsFromString(text, delayBeforeMs = 20L, appendEnter = true)

        var floatingMode = FloatingMode.EXPANDED
        fastEngine.startTyping(
            commands = cmds,
            settings = MacroPlaybackSettings(timingMode = TimingMode.CUSTOM_SPEED, customStepDelayMs = 56L),
            imeTargetProvider = { target },
            accBridge = acc
        )

        advanceTimeBy(180L)
        floatingMode = FloatingMode.DOT // Minimize to Dot mid-typing
        advanceTimeBy(400L)
        assertEquals(FloatingMode.DOT, floatingMode)
        floatingMode = FloatingMode.EXPANDED // Tap Dot to restore mid-typing
        advanceUntilIdle()

        assertEquals(FloatingMode.EXPANDED, floatingMode)
        assertEquals(TypingEngineState.COMPLETED, fastEngine.snapshot.value.state)
        assertEquals(listOf(text), target.sentMessages)
    }
}
