package com.example

import android.view.KeyEvent
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.PlaybackStatus
import com.example.engine.KeyboardKeyMapper
import com.example.engine.MacroEngine
import com.example.service.KeyboardMacroAccessibilityService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackAndPlaceholderTest {

    @Test
    fun `placeholder filter separates RTL and hidden placeholders across chat composers without hardcoding`() {
        // 1. Arabic RTL placeholder leaked into text with selection (-1, -1) and flag=false
        val textToType = "ي حبيبي"
        var boxText = "\u200Fالرسالة"
        var boxHint: CharSequence? = "الرسالة"
        var boxShowingHint = false
        var selStart = -1
        var selEnd = -1

        for (ch in textToType) {
            val safeExisting = KeyboardMacroAccessibilityService.resolveEditableText(
                rawText = boxText,
                hintText = boxHint,
                isShowingHintText = boxShowingHint,
                contentDescription = null,
                tooltipText = null,
                extras = null,
                selectionStart = selStart,
                selectionEnd = selEnd
            )
            val s = if (selStart < 0 || selEnd < 0) safeExisting.length else selStart.coerceIn(0, safeExisting.length)
            val e = if (selStart < 0 || selEnd < 0) safeExisting.length else selEnd.coerceIn(0, safeExisting.length)
            boxText = safeExisting.substring(0, s) + ch + safeExisting.substring(e)
            selStart = s + 1
            selEnd = s + 1
            boxShowingHint = false
        }
        assertEquals("ي حبيبي", boxText)

        // 2. Empty composer -> "السلام عليكم"
        var boxText2 = "\u200Fاكتب رسالة..."
        val hint2 = "اكتب رسالة..."
        selStart = 0
        selEnd = 0
        for (ch in "السلام عليكم") {
            val safeExisting = KeyboardMacroAccessibilityService.resolveEditableText(
                rawText = boxText2,
                hintText = hint2,
                isShowingHintText = false,
                contentDescription = null,
                tooltipText = null,
                extras = null,
                selectionStart = selStart,
                selectionEnd = selEnd
            )
            val s = selStart.coerceIn(0, safeExisting.length)
            val e = selEnd.coerceIn(0, safeExisting.length)
            boxText2 = safeExisting.substring(0, s) + ch + safeExisting.substring(e)
            selStart = s + 1
            selEnd = s + 1
        }
        assertEquals("السلام عليكم", boxText2)

        // 3. Generic custom composer (e.g. Telegram / Messenger) exposing hint via contentDescription only
        var boxText3 = "Message"
        selStart = -1
        selEnd = -1
        for (ch in "Test 123") {
            val safeExisting = KeyboardMacroAccessibilityService.resolveEditableText(
                rawText = boxText3,
                hintText = null,
                isShowingHintText = false,
                contentDescription = "Message",
                tooltipText = null,
                extras = null,
                selectionStart = selStart,
                selectionEnd = selEnd
            )
            val s = if (selStart < 0) safeExisting.length else selStart.coerceIn(0, safeExisting.length)
            boxText3 = safeExisting.substring(0, s) + ch
            selStart = s + 1
            selEnd = s + 1
        }
        assertEquals("Test 123", boxText3)

        // 4. Invisible RTL marker alone on empty box does not inject garbage before first typed char
        val isolatedBidiOnly = KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "\u200F\u200E",
            hintText = "Message",
            isShowingHintText = false,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = 0,
            selectionEnd = 0
        )
        assertEquals("", isolatedBidiOnly)

        // 5. Real pre-existing user draft must NEVER be wiped and preserves RTL text cleanly
        var draftText = "السلام عليكم "
        selStart = draftText.length
        selEnd = draftText.length
        for (ch in "اه وربنا") {
            val safeExisting = KeyboardMacroAccessibilityService.resolveEditableText(
                rawText = draftText,
                hintText = "الرسالة",
                isShowingHintText = false,
                contentDescription = null,
                tooltipText = null,
                extras = null,
                selectionStart = selStart,
                selectionEnd = selEnd
            )
            draftText = safeExisting.substring(0, selStart) + ch + safeExisting.substring(selEnd)
            selStart += 1
            selEnd += 1
        }
        assertEquals("السلام عليكم اه وربنا", draftText)

        // 6. Bug #1 Root Regression: WhatsApp MentionableEntry reporting selectionEnd > 0 (0..7 or 7..7)
        //    and isShowingHintText = false while showing placeholder "الرسالة" before typing "اه وربنا"
        for (pair in listOf(0 to 7, 7 to 7, -1 to -1, 0 to 0)) {
            val existingBeforeBatch = KeyboardMacroAccessibilityService.resolveEditableText(
                rawText = "\u200Fالرسالة",
                hintText = "الرسالة",
                isShowingHintText = false,
                contentDescription = null,
                tooltipText = null,
                extras = null,
                selectionStart = pair.first,
                selectionEnd = pair.second,
                confirmedRealText = false
            )
            assertEquals("Selection $pair must still strip matching placeholder", "", existingBeforeBatch)
            val typedBatch = existingBeforeBatch + "اه وربنا"
            assertEquals("اه وربنا", typedBatch)
        }
    }

    private fun buildMixedBenchmarkCommands(
        stepDelayMs: Long = 80L
    ): List<KeyboardCommand> {
        val text = "مرحبا بالعالم 12345 Hello World!@#\$%^&*() ي حبيبي السلام عليكم "
        val list = mutableListOf<KeyboardCommand>()
        var ts = 0L
        text.forEach { ch ->
            ts += stepDelayMs
            if (ch == ' ') {
                list.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = stepDelayMs, timestampMs = ts))
            } else {
                list.add(KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = stepDelayMs, timestampMs = ts))
            }
        }
        ts += stepDelayMs
        list.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = stepDelayMs, timestampMs = ts))
        ts += stepDelayMs
        list.add(KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_A, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + A", delayBeforeMs = stepDelayMs, timestampMs = ts))
        "رسالة ثانية OK 99".forEach { ch ->
            ts += stepDelayMs
            if (ch == ' ') {
                list.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = stepDelayMs, timestampMs = ts))
            } else {
                list.add(KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = stepDelayMs, timestampMs = ts))
            }
        }
        ts += stepDelayMs
        list.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = stepDelayMs, timestampMs = ts))
        return list
    }

    @Test
    fun `strict 1-by-1 execution never batches words even at 50X and separates Enter Shift+Enter Backspace and Shortcuts`() = runTest {
        val cmds = mutableListOf<KeyboardCommand>()
        fun addText(s: String) {
            s.forEach { ch ->
                if (ch == ' ') {
                    cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 12L))
                } else {
                    cmds.add(KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = 12L))
                }
            }
        }
        // Msg 1 -> Enter (Send) -> Msg 2 Line 1 -> Shift+Enter (Newline) -> Msg 2 Line 2 -> Backspace -> char -> Ctrl+A -> Enter (Send)
        addText("اه وربنا 123")
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", modifiers = 0, delayBeforeMs = 12L))
        addText("عامل ايه")
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Shift+Enter", textValue = "\n", modifiers = KeyboardKeyMapper.MOD_SHIFT, delayBeforeMs = 12L))
        addText("تمام")
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_DEL, keyLabel = "Backspace", textValue = "", delayBeforeMs = 12L))
        addText("م")
        cmds.add(KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_A, keyLabel = "Ctrl + A", modifiers = KeyboardKeyMapper.MOD_CTRL, delayBeforeMs = 12L))
        cmds.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", modifiers = 0, delayBeforeMs = 12L))

        val events = mutableListOf<String>()
        val sentMessages = mutableListOf<String>()
        val composerBuffer = StringBuilder()

        val metrics = MacroEngine.executePlaybackPass(
            commands = cmds,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            onStepDispatchWithPath = { c, _ ->
                if (c.type == KeyActionType.SPECIAL_KEY && c.keyCode == KeyEvent.KEYCODE_ENTER) {
                    if ((c.modifiers and KeyboardKeyMapper.MOD_SHIFT) != 0) {
                        events.add("NEWLINE")
                        composerBuffer.append("\n")
                    } else {
                        events.add("SEND")
                        sentMessages.add(composerBuffer.toString())
                        composerBuffer.clear()
                    }
                } else if (c.type == KeyActionType.SPECIAL_KEY && c.keyCode == KeyEvent.KEYCODE_DEL) {
                    events.add("BS")
                    if (composerBuffer.isNotEmpty()) composerBuffer.deleteCharAt(composerBuffer.length - 1)
                } else if (c.type == KeyActionType.SHORTCUT) {
                    events.add("SC:${c.keyLabel}")
                } else {
                    events.add("CHAR:${c.textValue}")
                    composerBuffer.append(c.textValue)
                }
                "Hybrid IME (1-by-1)"
            }
        )!!

        // Every single character and control command must be dispatched independently (zero batching!)
        assertEquals(cmds.size, events.size)
        assertTrue(events.none { it.startsWith("BATCH:") })
        assertEquals(listOf("اه وربنا 123", "عامل ايه\nتمام"), sentMessages)
        assertEquals("Hybrid IME (1-by-1)", metrics.executionPathLabel)
        assertEquals(2, metrics.messagesSentCount)
        assertEquals(cmds.size, metrics.completedCommands)
    }

    @Test
    fun `speed benchmark across 1X 2X 5X 10X 20X 30X 40X 48X 50X maintains exact order and accurate pacing`() = runTest {
        val scheduler = this.testScheduler
        val commands = buildMixedBenchmarkCommands(stepDelayMs = 80L)
        val expectedOutput = commands.joinToString("") { it.textValue }
        val expectedRef1xMs = commands.sumOf { it.delayBeforeMs }
        val testedMultipliers = listOf(1f, 2f, 5f, 10f, 20f, 30f, 40f, 48f, 50f)

        val reportRows = mutableListOf<String>()

        for (x in testedMultipliers) {
            val dispatchedLabels = mutableListOf<String>()
            val dispatchedTexts = mutableListOf<String>()
            val settings = MacroPlaybackSettings(speedMultiplierX = x)

            val result = MacroEngine.executePlaybackPass(
                commands = commands,
                readPlaybackStatus = { PlaybackStatus.PLAYING },
                readSettings = { settings },
                nanoClock = { scheduler.currentTime * 1_000_000L },
                delayProvider = { ms -> delay(ms) },
                onStepDispatch = { cmd, _ ->
                    dispatchedLabels.add(cmd.keyLabel)
                    dispatchedTexts.add(cmd.textValue)
                }
            )

            assertNotNull(result)
            val metrics = result!!
            assertEquals(commands.size, dispatchedLabels.size)
            assertEquals(commands.map { it.keyLabel }, dispatchedLabels)
            assertEquals(expectedOutput, dispatchedTexts.joinToString(""))
            assertEquals(expectedRef1xMs, metrics.reference1xDurationMs)

            val idealMs = expectedRef1xMs.toDouble() / x.toDouble()
            assertTrue(
                "At ${x}X expected ~${idealMs}ms, got ${metrics.actualElapsedMs}ms",
                kotlin.math.abs(metrics.actualElapsedMs - idealMs) <= 5.0
            )
            assertTrue(
                "At ${x}X measured multiplier (${metrics.actualAchievedMultiplierX}) drifted out of tolerance",
                metrics.actualAchievedMultiplierX >= x * 0.95f && metrics.actualAchievedMultiplierX <= x * 1.05f
            )
            reportRows.add(
                "${x.toInt()}X: target=${metrics.expectedTargetDurationMs}ms actual=${metrics.actualElapsedMs}ms avg=${String.format(java.util.Locale.US, "%.2f", metrics.avgMsPerKey)}ms/key measured=${String.format(java.util.Locale.US, "%.2f", metrics.actualAchievedMultiplierX)}X"
            )
        }
        println("BENCHMARK_ZERO_IPC: ${reportRows.joinToString(" | ")}")
    }

    private fun buildFixed3000Char50MessageRecording(stepDelayMs: Long = 20L): Pair<List<KeyboardCommand>, List<String>> {
        val baseBody60 = "مرحبا اه وربنا عامل ايه اليوم Hello Test 12345 OK! رسالة رقم "
        val commands = mutableListOf<KeyboardCommand>()
        val expectedMessages = mutableListOf<String>()
        var ts = 0L
        for (i in 1..50) {
            val suffix = i.toString().padStart(2, '0')
            // Exactly 60 characters per message -> 50 * 60 = 3,000 text characters + 50 Enter sends = 3,050 commands
            val msg = (baseBody60.take(58) + suffix)
            assertEquals(60, msg.length)
            expectedMessages.add(msg)
            msg.forEach { ch ->
                ts += stepDelayMs
                if (ch == ' ') {
                    commands.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = stepDelayMs, timestampMs = ts))
                } else {
                    commands.add(KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = stepDelayMs, timestampMs = ts))
                }
            }
            ts += stepDelayMs
            commands.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = stepDelayMs, timestampMs = ts))
        }
        return commands to expectedMessages
    }

    private suspend fun executeSimulatedSingleCharPath(
        commands: List<KeyboardCommand>,
        expectedMessages: List<String>,
        settings: MacroPlaybackSettings,
        charIpcCostNs: Long,
        enterIpcCostNs: Long,
        pathName: String
    ): com.example.data.model.PlaybackBenchmarkMetrics {
        var virtualTimeNs = 0L
        val currentMsg = StringBuilder()
        val sentMessages = mutableListOf<String>()
        var singleDispatches = 0

        val metrics = MacroEngine.executePlaybackPass(
            commands = commands,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { settings },
            nanoClock = { virtualTimeNs },
            delayProvider = { ms -> virtualTimeNs += ms * 1_000_000L },
            onStepDispatchWithPath = { cmd, _ ->
                singleDispatches++
                if (cmd.type == KeyActionType.SPECIAL_KEY && cmd.keyCode == KeyEvent.KEYCODE_ENTER) {
                    virtualTimeNs += enterIpcCostNs
                    sentMessages.add(currentMsg.toString())
                    currentMsg.clear()
                } else {
                    virtualTimeNs += charIpcCostNs
                    currentMsg.append(cmd.textValue)
                }
                pathName
            }
        )!!

        assertEquals(commands.size, singleDispatches)
        assertEquals(expectedMessages, sentMessages)
        assertEquals(50, metrics.messagesSentCount)
        return metrics
    }

    @Test
    fun `fixed 3000-char 50-message 1-by-1 benchmark across 1X 5X 10X 20X 30X 50X and custom ms verifies integrity and realistic speeds`() = runTest {
        val (commands, expectedMessages) = buildFixed3000Char50MessageRecording(stepDelayMs = 20L)
        assertEquals(3050, commands.size) // 3,000 characters + 50 Enter sends

        val schedulerRows = mutableListOf<String>()
        for (x in listOf(1f, 5f, 10f, 20f, 30f, 50f)) {
            val m = executeSimulatedSingleCharPath(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = MacroPlaybackSettings(speedMultiplierX = x),
                charIpcCostNs = 0L,
                enterIpcCostNs = 0L,
                pathName = "Scheduler (${x.toInt()}X)"
            )
            schedulerRows.add("${x.toInt()}X:${m.actualElapsedMs}ms(${String.format(java.util.Locale.US, "%.2f", m.avgMsPerKey)}ms/k,${String.format(java.util.Locale.US, "%.2f", m.actualAchievedMultiplierX)}X)")
        }

        // Realistic IPC simulation on headless Hybrid IME (1-by-1 sendKeyEvent/commitText ~0.55ms/char + 30ms cached Send)
        val imeRows = mutableListOf<String>()
        for (x in listOf(1f, 5f, 10f, 20f, 30f, 50f)) {
            val m = executeSimulatedSingleCharPath(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = MacroPlaybackSettings(speedMultiplierX = x),
                charIpcCostNs = 550_000L,
                enterIpcCostNs = 30_000_000L,
                pathName = "Hybrid IME (1-by-1)"
            )
            imeRows.add("${x.toInt()}X:${m.actualElapsedMs}ms(${String.format(java.util.Locale.US, "%.2f", m.avgMsPerKey)}ms/k,${String.format(java.util.Locale.US, "%.2f", m.actualAchievedMultiplierX)}X)")
        }

        // Custom ms mode: 0ms, 1ms, 2ms, 5ms, 10ms, 20ms
        val customRows = mutableListOf<String>()
        for (ms in listOf(0L, 1L, 2L, 5L, 10L, 20L)) {
            val m = executeSimulatedSingleCharPath(
                commands = commands,
                expectedMessages = expectedMessages,
                settings = MacroPlaybackSettings(
                    timingMode = com.example.data.model.TimingMode.CUSTOM_SPEED,
                    customStepDelayMs = ms
                ),
                charIpcCostNs = 550_000L,
                enterIpcCostNs = 30_000_000L,
                pathName = "Hybrid IME (1-by-1)"
            )
            customRows.add("${ms}ms:${m.actualElapsedMs}ms(${String.format(java.util.Locale.US, "%.2f", m.avgMsPerKey)}ms/k)")
        }

        // Compare Old Accessibility 1-by-1 (~150ms/char IPC) vs Headless Hybrid IME 1-by-1 at 50X
        val oldAcc50x = executeSimulatedSingleCharPath(
            commands = commands,
            expectedMessages = expectedMessages,
            settings = MacroPlaybackSettings(speedMultiplierX = 50f),
            charIpcCostNs = 150_000_000L,
            enterIpcCostNs = 150_000_000L,
            pathName = "Acc (1-by-1)"
        )
        val hybridIme50x = executeSimulatedSingleCharPath(
            commands = commands,
            expectedMessages = expectedMessages,
            settings = MacroPlaybackSettings(speedMultiplierX = 50f),
            charIpcCostNs = 550_000L,
            enterIpcCostNs = 30_000_000L,
            pathName = "Hybrid IME (1-by-1)"
        )
        assertTrue(
            "Headless Hybrid IME 1-by-1 must be >100x faster than Accessibility 1-by-1",
            hybridIme50x.actualElapsedMs * 100L < oldAcc50x.actualElapsedMs
        )

        println("BENCH_3000_SCHEDULER: ${schedulerRows.joinToString(" | ")}")
        println("BENCH_3000_HYBRID_IME: ${imeRows.joinToString(" | ")}")
        println("BENCH_3000_CUSTOM_MS: ${customRows.joinToString(" | ")}")
        println("BENCH_3000_ACC_VS_IME_50X: OldAcc=${oldAcc50x.actualElapsedMs}ms (${String.format(java.util.Locale.US, "%.2f", oldAcc50x.avgMsPerKey)}ms/k) vs HybridIME=${hybridIme50x.actualElapsedMs}ms (${String.format(java.util.Locale.US, "%.2f", hybridIme50x.avgMsPerKey)}ms/k, ${String.format(java.util.Locale.US, "%.2f", hybridIme50x.actualAchievedMultiplierX)}X)")
    }

    @Test
    fun `mid-playback live speed change and pause exclusion preserve sequence and active timing`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val commands = (1..20).map { i ->
            KeyboardCommand(
                type = KeyActionType.TEXT_CHAR,
                keyLabel = ('a' + (i % 26)).toString(),
                textValue = ('a' + (i % 26)).toString(),
                delayBeforeMs = 100L,
                timestampMs = i * 100L
            )
        }

        var status = PlaybackStatus.PLAYING
        var settings = MacroPlaybackSettings(speedMultiplierX = 1f)
        val dispatched = StringBuilder()
        var finalMetrics: com.example.data.model.PlaybackBenchmarkMetrics? = null

        val job = launch(dispatcher) {
            finalMetrics = MacroEngine.executePlaybackPass(
                commands = commands,
                readPlaybackStatus = { status },
                readSettings = { settings },
                nanoClock = { testScheduler.currentTime * 1_000_000L },
                delayProvider = { ms -> delay(ms) },
                onStepDispatch = { cmd, _ -> dispatched.append(cmd.textValue) }
            )
        }

        // Advance 350ms at 1X (~3 chars executed)
        advanceTimeBy(350L)
        // Change live to 10X
        settings = settings.copy(speedMultiplierX = 10f)
        advanceTimeBy(100L)

        // Pause for 500ms -> MUST be excluded from measured active duration!
        status = PlaybackStatus.PAUSED
        advanceTimeBy(500L)
        status = PlaybackStatus.PLAYING
        advanceUntilIdle()
        job.join()

        assertEquals(commands.joinToString("") { it.textValue }, dispatched.toString())
        val m = finalMetrics!!
        assertEquals(2000L, m.reference1xDurationMs)
        // Active elapsed time: ~300-400ms (first ~3-4 steps at 1X) + ~160-170ms (remaining steps at 10X) < 750ms!
        assertTrue(
            "Expected active elapsed in 380..750ms (excluding 500ms pause), got ${m.actualElapsedMs}ms",
            m.actualElapsedMs in 380L..750L
        )
    }
}
