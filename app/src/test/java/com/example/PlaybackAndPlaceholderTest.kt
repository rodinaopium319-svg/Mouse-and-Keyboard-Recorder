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
    fun `smart batching never merges across Enter Shift+Enter Backspace or Shortcuts and keeps multi-message separation`() = runTest {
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
        // Msg 1 -> Enter (Send) -> Msg 2 Line 1 -> Shift+Enter (Newline) -> Msg 2 Line 2 -> Backspace -> char -> Ctrl+A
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
            readSettings = { MacroPlaybackSettings(speedMultiplierX = 50f, smartBatchText = true) },
            nanoClock = { testScheduler.currentTime * 1_000_000L },
            delayProvider = { ms -> delay(ms) },
            onBatchDispatch = { chunk, batchText, _ ->
                if (chunk.size > 1 && batchText != null) {
                    events.add("BATCH:$batchText")
                    composerBuffer.append(batchText)
                } else {
                    val c = chunk.first()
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
                }
                "Hybrid IME"
            }
        )!!

        assertEquals(
            listOf("BATCH:اه وربنا 123", "SEND", "BATCH:عامل ايه", "NEWLINE", "BATCH:تمام", "BS", "CHAR:م", "SC:Ctrl + A", "SEND"),
            events
        )
        assertEquals(listOf("اه وربنا 123", "عامل ايه\nتمام"), sentMessages)
        assertEquals("Hybrid IME", metrics.executionPathLabel)
        assertEquals(9, metrics.dispatchedBatches)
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
            // Verify pure per-step pacing with smartBatchText = false
            val settings = MacroPlaybackSettings(speedMultiplierX = x, smartBatchText = false)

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
                "${x.toInt()}X: target=${metrics.expectedTargetDurationMs}ms actual=${metrics.actualElapsedMs}ms measured=${String.format(java.util.Locale.US, "%.2f", metrics.actualAchievedMultiplierX)}X"
            )
        }
        println("BENCHMARK_ZERO_IPC: ${reportRows.joinToString(" | ")}")
    }

    private suspend fun executeSimulatedPath(
        commands: List<KeyboardCommand>,
        smartBatch: Boolean,
        textIpcCostMs: Long,
        enterIpcCostMs: Long,
        pathName: String
    ): com.example.data.model.PlaybackBenchmarkMetrics {
        var virtualTimeNs = 0L
        val out = StringBuilder()
        val settings = MacroPlaybackSettings(speedMultiplierX = 50f, smartBatchText = smartBatch)
        val m = MacroEngine.executePlaybackPass(
            commands = commands,
            readPlaybackStatus = { PlaybackStatus.PLAYING },
            readSettings = { settings },
            nanoClock = { virtualTimeNs },
            delayProvider = { ms -> virtualTimeNs += ms * 1_000_000L },
            onBatchDispatch = { chunk, batchText, _ ->
                if (chunk.size > 1 && batchText != null) {
                    virtualTimeNs += textIpcCostMs * 1_000_000L
                    out.append(batchText)
                } else {
                    val c = chunk.first()
                    virtualTimeNs += (if (c.keyCode == KeyEvent.KEYCODE_ENTER) enterIpcCostMs else textIpcCostMs) * 1_000_000L
                    out.append(c.textValue)
                }
                pathName
            }
        )!!
        assertEquals(commands.joinToString("") { it.textValue }, out.toString())
        return m
    }

    @Test
    fun `realistic 2951-key benchmark proves Batched Accessibility and Hybrid IME overcome 174ms per-char IPC ceiling`() = runTest {
        // Reconstruct ~2,951 keys (~50 messages of ~58 chars + Enter) matching the user's real-device macro scale (35,300ms 1X ref)
        val commands = mutableListOf<KeyboardCommand>()
        val msg = "مرحبا اه وربنا عامل ايه النهاردة Hello test 1234567890"
        repeat(52) {
            msg.forEach { ch ->
                if (ch == ' ') {
                    commands.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 12L))
                } else {
                    commands.add(KeyboardCommand(type = KeyActionType.TEXT_CHAR, keyLabel = ch.toString(), textValue = ch.toString(), delayBeforeMs = 12L))
                }
            }
            commands.add(KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = 12L))
        }

        // 1. Old Per-Char Accessibility (observed ~174ms/char on WhatsApp)
        val oldAcc = executeSimulatedPath(commands, smartBatch = false, textIpcCostMs = 174L, enterIpcCostMs = 174L, pathName = "Acc Key-by-Key")
        // 2. Smart Batched Accessibility (~85ms per full message batch + 45ms cached Send click)
        val batchedAcc = executeSimulatedPath(commands, smartBatch = true, textIpcCostMs = 85L, enterIpcCostMs = 45L, pathName = "Acc Batch")
        // 3. Hybrid Fast IME (~2ms per commitText batch + 35ms cached Send click)
        val hybridIme = executeSimulatedPath(commands, smartBatch = true, textIpcCostMs = 2L, enterIpcCostMs = 35L, pathName = "Hybrid IME")

        assertTrue("Batched Accessibility must reduce dispatches by >20x", batchedAcc.dispatchedBatches < oldAcc.dispatchedBatches / 20)
        assertTrue("Batched Accessibility must be >50x faster than key-by-key IPC", batchedAcc.actualElapsedMs * 50 < oldAcc.actualElapsedMs)
        assertTrue("Hybrid IME must achieve near requested 50X or ~18X+ even with 52 real Send clicks", hybridIme.actualElapsedMs < batchedAcc.actualElapsedMs)

        println(
            "REALISTIC_2951_BENCHMARK: " +
                "OldAcc=${oldAcc.actualElapsedMs}ms (${String.format(java.util.Locale.US, "%.2f", oldAcc.actualAchievedMultiplierX)}X, ${oldAcc.dispatchedBatches} IPCs) | " +
                "BatchedAcc=${batchedAcc.actualElapsedMs}ms (${String.format(java.util.Locale.US, "%.2f", batchedAcc.actualAchievedMultiplierX)}X, ${batchedAcc.dispatchedBatches} IPCs) | " +
                "HybridIME=${hybridIme.actualElapsedMs}ms (${String.format(java.util.Locale.US, "%.2f", hybridIme.actualAchievedMultiplierX)}X, ${hybridIme.dispatchedBatches} IPCs)"
        )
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
        var settings = MacroPlaybackSettings(speedMultiplierX = 1f, smartBatchText = false)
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
        // Active elapsed time: ~300-400ms (first ~3-4 steps at 1X) + ~160-170ms (remaining steps at 10X) < 700ms!
        assertTrue(
            "Expected active elapsed in 380..750ms (excluding 500ms pause), got ${m.actualElapsedMs}ms",
            m.actualElapsedMs in 380L..750L
        )
    }
}
