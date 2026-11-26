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
        for (ch in "ي حبيبي") {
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
        assertEquals("السلام عليكم ي حبيبي", draftText)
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
            var settings = MacroPlaybackSettings(speedMultiplierX = x)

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

    @Test
    fun `honest telemetry reports Accessibility IPC ceiling below requested 48X or 50X`() = runTest {
        val commands = buildMixedBenchmarkCommands(stepDelayMs = 80L) // 80ms/step at 1X
        val ipcLatencyList = listOf(4L, 10L)

        for (ipcMs in ipcLatencyList) {
            var virtualTimeNs = 0L
            val results = mutableListOf<String>()

            for (x in listOf(1f, 2f, 5f, 10f, 20f, 30f, 40f, 48f, 50f)) {
                virtualTimeNs = 0L
                val settings = MacroPlaybackSettings(speedMultiplierX = x)
                var dispatchedCount = 0

                val res = MacroEngine.executePlaybackPass(
                    commands = commands,
                    readPlaybackStatus = { PlaybackStatus.PLAYING },
                    readSettings = { settings },
                    nanoClock = { virtualTimeNs },
                    delayProvider = { ms -> virtualTimeNs += ms * 1_000_000L },
                    onStepDispatch = { _, _ ->
                        virtualTimeNs += ipcMs * 1_000_000L
                        dispatchedCount++
                    }
                )!!

                assertEquals(commands.size, dispatchedCount)
                assertEquals(x, res.requestedMultiplierX, 0.01f)
                val theoreticalMax = (80.0 / ipcMs.toDouble()).toFloat()
                // Measured speed cannot exceed physical 1X_step / ipcLatency ceiling!
                assertTrue(
                    "With ${ipcMs}ms IPC latency at ${x}X, measured ${res.actualAchievedMultiplierX}X exceeded physical cap",
                    res.actualAchievedMultiplierX <= theoreticalMax + 0.5f
                )
                results.add(
                    "${x.toInt()}X->${String.format(java.util.Locale.US, "%.2f", res.actualAchievedMultiplierX)}X(${res.actualElapsedMs}ms)"
                )
            }
            println("BENCHMARK_IPC_${ipcMs}MS: ${results.joinToString(" | ")}")
        }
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
        // Active elapsed time: ~300-400ms (first ~3-4 steps at 1X) + ~160-170ms (remaining steps at 10X) < 700ms!
        assertTrue(
            "Expected active elapsed in 380..750ms (excluding 500ms pause), got ${m.actualElapsedMs}ms",
            m.actualElapsedMs in 380L..750L
        )
    }
}
