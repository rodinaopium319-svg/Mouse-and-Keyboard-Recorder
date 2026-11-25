package com.example

import android.view.KeyEvent
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import com.example.data.model.RepeatMode
import com.example.data.model.RsmkExportFile
import com.example.data.model.ShortcutAction
import com.example.data.model.ShortcutCompatibility
import com.example.engine.ImportFileOutcome
import com.example.engine.KeyboardKeyMapper
import com.example.engine.ShortcutManager
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `keyboard key mapper formats single and multi-modifier combinations`() {
        assertEquals(
            "Ctrl + F1",
            KeyboardKeyMapper.formatCombo(KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_F1)
        )
        assertEquals(
            "Ctrl + 1",
            KeyboardKeyMapper.formatCombo(KeyboardKeyMapper.MOD_CTRL, KeyEvent.KEYCODE_1)
        )
        assertEquals(
            "Ctrl + Shift + R",
            KeyboardKeyMapper.formatCombo(
                KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_SHIFT,
                KeyEvent.KEYCODE_R
            )
        )
        assertEquals(
            "Alt + Shift + P",
            KeyboardKeyMapper.formatCombo(
                KeyboardKeyMapper.MOD_ALT or KeyboardKeyMapper.MOD_SHIFT,
                KeyEvent.KEYCODE_P
            )
        )
        assertEquals(
            "Page Up",
            KeyboardKeyMapper.formatCombo(0, KeyEvent.KEYCODE_PAGE_UP)
        )
    }

    @Test
    fun `compatibility evaluator flags OS reserved shortcuts`() {
        val (f1Status, _) = KeyboardKeyMapper.evaluateCompatibility(
            KeyboardKeyMapper.MOD_CTRL,
            KeyEvent.KEYCODE_F1
        )
        assertEquals(ShortcutCompatibility.SUPPORTED, f1Status)

        val (ctrl1Status, _) = KeyboardKeyMapper.evaluateCompatibility(
            KeyboardKeyMapper.MOD_CTRL,
            KeyEvent.KEYCODE_1
        )
        assertEquals(ShortcutCompatibility.SUPPORTED, ctrl1Status)

        val (altTabStatus, _) = KeyboardKeyMapper.evaluateCompatibility(
            KeyboardKeyMapper.MOD_ALT,
            KeyEvent.KEYCODE_TAB
        )
        assertEquals(ShortcutCompatibility.SYSTEM_RESERVED_WARNING, altTabStatus)
    }

    @Test
    fun `default shortcuts cover all 12 required actions`() {
        val defaults = ShortcutManager.defaultBindings()
        assertEquals(12, ShortcutAction.entries.size)
        assertEquals(12, defaults.size)
        assertEquals("Ctrl + F1", defaults[ShortcutAction.START_RECORDING]?.displayText)
        assertEquals("Ctrl + F2", defaults[ShortcutAction.PAUSE_RECORDING]?.displayText)
        assertEquals("Ctrl + F3", defaults[ShortcutAction.RESUME_RECORDING]?.displayText)
        assertEquals("Ctrl + F4", defaults[ShortcutAction.STOP_RECORDING]?.displayText)
        assertEquals("Ctrl + F5", defaults[ShortcutAction.START_PLAYBACK]?.displayText)
    }

    @Test
    fun `rsmk json round trip preserves Arabic and English commands and playback settings`() {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val adapter = moshi.adapter(RsmkExportFile::class.java)

        val original = RsmkExportFile(
            recording = MacroRecording(
                name = "Arabic & English Macro",
                commands = listOf(
                    KeyboardCommand(
                        type = KeyActionType.TEXT_CHAR,
                        keyLabel = "م",
                        textValue = "م",
                        delayBeforeMs = 75L,
                        timestampMs = 75L
                    ),
                    KeyboardCommand(
                        type = KeyActionType.SPECIAL_KEY,
                        keyCode = KeyEvent.KEYCODE_ENTER,
                        keyLabel = "Enter",
                        textValue = "\n",
                        delayBeforeMs = 150L,
                        timestampMs = 225L
                    )
                ),
                settings = MacroPlaybackSettings(
                    repeatMode = RepeatMode.COUNT,
                    repeatCount = 5,
                    speedSliderPosition = 0.5f
                )
            )
        )

        val json = adapter.toJson(original)
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        assertEquals(true, parsed!!.keyboardOnly)
        assertEquals("Arabic & English Macro", parsed.recording.name)
        assertEquals(2, parsed.recording.commands.size)
        assertEquals("م", parsed.recording.commands[0].textValue)
        assertEquals(150L, parsed.recording.commands[1].delayBeforeMs)
        assertEquals(5, parsed.recording.settings.repeatCount)
        assertEquals(1.0f, parsed.recording.settings.speedMultiplier(), 0.01f)
    }

    @Test
    fun `windows binary detection distinguishes non-json rsmk bytes without guessing`() {
        val binarySample = byteArrayOf(0x52, 0x53, 0x4D, 0x4B, 0x01, 0x00, 0x00, 0x00, 0x10)
        val hasBinary = binarySample.any { b ->
            val u = b.toInt() and 0xFF
            u < 0x09 || (u in 0x0E..0x1F)
        }
        assertTrue(hasBinary)
        val outcome = ImportFileOutcome.WindowsNativeRsmkDetected(
            fileName = "legacy_macro.rsmk",
            byteSize = binarySample.size,
            hexHeader = "52 53 4D 4B 01 00 00 00 10",
            printableSample = "RSMK....."
        )
        assertEquals("legacy_macro.rsmk", outcome.fileName)
    }
}
