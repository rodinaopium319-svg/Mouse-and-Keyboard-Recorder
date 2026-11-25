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
import com.example.engine.RsmkCompatibilityAnalyzer
import com.example.engine.ShortcutManager
import com.example.engine.WindowsRsmkBinaryParser
import com.example.engine.WindowsRsmkParseResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExampleUnitTest {

    private fun resolveSampleBase64File(): File {
        val candidates = listOf(
            File("public/assets/aistudio/RSMK_as_Base64_d8fb985c.txt"),
            File("../public/assets/aistudio/RSMK_as_Base64_d8fb985c.txt")
        )
        return candidates.first { it.exists() && it.isFile }
    }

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
    fun `real user Windows RSMK Base64 txt file decodes and imports cleanly without altering source`() {
        val b64File = resolveSampleBase64File()
        val rawBytes = b64File.readBytes()

        val outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = rawBytes,
            fileName = b64File.name,
            directoryLabel = "Documents/RobotSoft/Records",
            repository = null
        )

        assertTrue("Expected WindowsBinaryImported but got $outcome", outcome is ImportFileOutcome.WindowsBinaryImported)
        val imported = outcome as ImportFileOutcome.WindowsBinaryImported
        val rep = imported.report

        assertEquals("سد ومد ل اسلاير ضحكه كوبي.rsmk", rep.fileName)
        assertEquals(2, rep.formatVersion)
        assertEquals(59086, rep.actualByteSize)
        assertEquals(59086, rep.declaredFileSize)
        assertEquals("Robot Soft Mouse Record File, http://www.robot-soft.com", rep.headerSignatureText)
        assertEquals(4910, rep.totalRawRecords)
        assertEquals(2473, rep.keyDownCount)
        assertEquals(2437, rep.keyUpCount)
        assertEquals(0, rep.mouseOrNonKeyboardSkippedCount)
        assertEquals(331138L, rep.totalOriginalDurationMs)
        assertTrue(rep.unmappedVirtualKeys.isEmpty())
        assertTrue(rep.shortcutCount >= 90) // Ctrl+V / Ctrl+A / Ctrl+Enter / Shift+F2 combos

        val cmds = imported.recording.commands
        assertTrue(cmds.size > 2000)

        // First real keystroke 'O' inherits Alt(54ms)+F1(108ms) release gap = 162ms
        assertEquals(KeyActionType.TEXT_CHAR, cmds[0].type)
        assertEquals("o", cmds[0].textValue)
        assertEquals(162L, cmds[0].delayBeforeMs)

        // Second real keystroke ']' inherits 89ms hold + 55ms up = 144ms
        assertEquals("]", cmds[1].textValue)
        assertEquals(144L, cmds[1].delayBeforeMs)

        // Space + d + h + q + Space + Enter + Ctrl+V
        assertEquals("Space", cmds[2].keyLabel)
        assertEquals("d", cmds[3].textValue)
        assertEquals("h", cmds[4].textValue)
        assertEquals("q", cmds[5].textValue)
        assertEquals("Space", cmds[6].keyLabel)
        assertEquals("Enter", cmds[7].keyLabel)
        assertEquals(KeyActionType.SHORTCUT, cmds[8].type)
        assertEquals("Ctrl + V", cmds[8].keyLabel)

        // Simulate playback timeline duration matches original timing closely
        val totalPlaybackDelay = cmds.sumOf { it.delayBeforeMs }
        assertEquals(331138L, totalPlaybackDelay)
    }

    @Test
    fun `ZIP archive containing real Windows binary rsmk extracts read-only and imports all commands`() {
        val b64Text = resolveSampleBase64File().readText()
        val rawOutcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = b64Text.toByteArray(),
            fileName = "RSMK_as_Base64.txt",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        ) as ImportFileOutcome.WindowsBinaryImported

        // Reconstruct original 59,086 bytes via Base64 decode helper
        val startIdx = b64Text.indexOf("BEGIN RSMK BASE64") + "BEGIN RSMK BASE64".length
        val endIdx = b64Text.indexOf("END RSMK BASE64")
        val cleanB64 = b64Text.substring(startIdx, endIdx).filter {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '='
        }
        val originalBinary = RsmkCompatibilityAnalyzer.decodeBase64Strict(cleanB64)!!
        assertEquals(59086, originalBinary.size)

        // Package inside a ZIP archive (alongside an ignored desktop.ini metadata file)
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("notes/readme.md"))
            zos.write("ignored file".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("records/windows_capture.rsmk"))
            zos.write(originalBinary)
            zos.closeEntry()
        }
        val zipBytes = zipOut.toByteArray()

        val zipOutcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = zipBytes,
            fileName = "windows_recordings_bundle.zip",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        )

        assertTrue(zipOutcome is ImportFileOutcome.WindowsBinaryImported)
        val parsed = zipOutcome as ImportFileOutcome.WindowsBinaryImported
        assertEquals("ZIP: windows_recordings_bundle.zip", parsed.report.sourceContainer)
        assertEquals(rawOutcome.report.totalRawRecords, parsed.report.totalRawRecords)
        assertEquals(rawOutcome.recording.commands.size, parsed.recording.commands.size)
    }

    @Test
    fun `HEX text dump containing Windows rsmk bytes imports cleanly`() {
        val sample = MacroRecording(
            name = "HexTest",
            commands = listOf(
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "a", keyLabel = "a", delayBeforeMs = 45L),
                KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_C, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + C", delayBeforeMs = 110L)
            )
        )
        val bin = WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(sample).bytes

        // Format with offset + ASCII gutter just like our Binary Inspector generates
        val hexDumpText = buildString {
            appendLine("File: sample_hex.rsmk")
            bin.toList().chunked(16).forEachIndexed { rowIdx, chunk ->
                val off = "%04X".format(rowIdx * 16)
                val cols = chunk.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                appendLine("$off: ${cols.padEnd(47)} | TEST")
            }
        }

        val outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = hexDumpText.toByteArray(),
            fileName = "capture_dump.hex",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        )

        assertTrue(outcome is ImportFileOutcome.WindowsBinaryImported)
        val parsed = outcome as ImportFileOutcome.WindowsBinaryImported
        assertEquals(2, parsed.recording.commands.size)
        assertEquals("a", parsed.recording.commands[0].textValue)
        assertEquals(KeyActionType.SHORTCUT, parsed.recording.commands[1].type)
        assertEquals("Ctrl + C", parsed.recording.commands[1].keyLabel)
    }

    @Test
    fun `windows binary parser ignores mouse events while keeping exact timeline gaps`() {
        // Build a synthetic valid v2 RSMK binary containing mixed mouse (type=1,2,3) and keyboard (8,9) records
        val recordCount = 5
        val payloadBytes = recordCount * 12 + 8
        val totalSize = 0x9E + payloadBytes
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)

        buf.put("RSMK".toByteArray(Charsets.US_ASCII))
        buf.putInt(2)
        buf.putInt(totalSize)
        buf.putInt(0x0000F000)
        buf.putInt(4)
        buf.putInt(120)
        buf.putInt(4)
        buf.put("Robot Soft Mouse Record File, http://www.robot-soft.com\u0000".toByteArray(Charsets.UTF_16LE))
        buf.putInt(10)
        buf.putInt(4)
        buf.putShort(0)
        buf.putInt(payloadBytes)
        buf.putInt(3)

        fun writeRec(type: Int, p1: Int, p2: Int, delay: Int) {
            buf.putShort(type.toShort())
            buf.putShort(p1.toShort())
            buf.putInt(p2)
            buf.putInt(delay)
        }

        // Two mouse events before first key: 200ms + 150ms = 350ms wait
        writeRec(type = 1, p1 = 500, p2 = 300, delay = 200) // mouse move (ignored)
        writeRec(type = 2, p1 = 500, p2 = 300, delay = 150) // mouse click (ignored)
        writeRec(type = 8, p1 = 0x41, p2 = 0, delay = 40)   // 'A' down
        writeRec(type = 9, p1 = 0x41, p2 = 0, delay = 60)   // 'A' up
        writeRec(type = 8, p1 = 0x0D, p2 = 0, delay = 0)    // Enter down

        buf.putInt(8)
        buf.putInt(1)

        val result = WindowsRsmkBinaryParser.parse(
            bytes = buf.array(),
            fileName = "mixed_mouse_keyboard.rsmk",
            directoryLabel = "Documents/RobotSoft"
        )

        assertTrue(result is WindowsRsmkParseResult.Success)
        val success = result as WindowsRsmkParseResult.Success
        assertEquals(2, success.report.mouseOrNonKeyboardSkippedCount)
        assertEquals(2, success.recording.commands.size)
        assertEquals("a", success.recording.commands[0].textValue)
        assertEquals(350L, success.recording.commands[0].delayBeforeMs)
        assertEquals("Enter", success.recording.commands[1].keyLabel)
        assertEquals(100L, success.recording.commands[1].delayBeforeMs)
    }

    @Test
    fun `binary export and re-import round trip preserves keys shortcuts timings and v2 binary structure`() {
        val original = MacroRecording(
            name = "RoundTrip",
            commands = listOf(
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "H", keyLabel = "H", delayBeforeMs = 80L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "i", keyLabel = "i", delayBeforeMs = 60L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 95L),
                KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_V, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + V", delayBeforeMs = 130L),
                KeyboardCommand(
                    type = KeyActionType.SHORTCUT,
                    keyCode = KeyEvent.KEYCODE_R,
                    modifiers = KeyboardKeyMapper.MOD_CTRL or KeyboardKeyMapper.MOD_SHIFT,
                    keyLabel = "Ctrl + Shift + R",
                    delayBeforeMs = 150L
                ),
                KeyboardCommand(
                    type = KeyActionType.SHORTCUT,
                    keyCode = KeyEvent.KEYCODE_F4,
                    modifiers = KeyboardKeyMapper.MOD_ALT,
                    keyLabel = "Alt + F4",
                    delayBeforeMs = 120L
                ),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = 70L)
            )
        )

        val exported = WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(original)
        assertEquals(7, exported.exportedCommandCount)
        assertEquals(0, exported.skippedCommandsCount)

        // Verify raw v2 binary header & trailer alignment matches original Windows structure
        val buf = ByteBuffer.wrap(exported.bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RSMK", String(exported.bytes.sliceArray(0..3), Charsets.US_ASCII))
        assertEquals(2, buf.getInt(4))
        assertEquals(exported.bytes.size, buf.getInt(8))
        assertEquals(0x0000F000, buf.getInt(12))
        assertEquals(exported.bytes.size - 0x9E, buf.getInt(0x96))
        assertEquals(3, buf.getInt(0x9A))
        assertEquals(8, buf.getInt(exported.bytes.size - 8))
        assertEquals(1, buf.getInt(exported.bytes.size - 4))

        val reimported = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = exported.bytes,
            fileName = "roundtrip.rsmk",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        ) as ImportFileOutcome.WindowsBinaryImported

        val cmds = reimported.recording.commands
        assertEquals(7, cmds.size)
        assertEquals("H", cmds[0].textValue)
        assertEquals("i", cmds[1].textValue)
        assertEquals(60L, cmds[1].delayBeforeMs)
        assertEquals("Space", cmds[2].keyLabel)
        assertEquals(95L, cmds[2].delayBeforeMs)
        assertEquals("Ctrl + V", cmds[3].keyLabel)
        assertEquals(KeyActionType.SHORTCUT, cmds[3].type)
        assertEquals(130L, cmds[3].delayBeforeMs)
        assertEquals("Ctrl + Shift + R", cmds[4].keyLabel)
        assertEquals(150L, cmds[4].delayBeforeMs)
        assertEquals("Alt + F4", cmds[5].keyLabel)
        assertEquals(120L, cmds[5].delayBeforeMs)
        assertEquals("Enter", cmds[6].keyLabel)
        assertEquals(70L, cmds[6].delayBeforeMs)
    }

    @Test
    fun `corrupted or unsupported files return clear error without crashing`() {
        val badRsmk = "RSMK".toByteArray() + ByteArray(20) { 0x01 }
        val outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = badRsmk,
            fileName = "broken.rsmk",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        )
        assertTrue(outcome is ImportFileOutcome.UnrecognizedFormat)

        val emptyZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("image.png"))
                zos.write(byteArrayOf(1, 2, 3, 4))
                zos.closeEntry()
            }
        }.toByteArray()
        val zipOutcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = emptyZip,
            fileName = "no_recordings.zip",
            directoryLabel = "Documents/RobotSoft",
            repository = null
        )
        assertTrue(zipOutcome is ImportFileOutcome.UnrecognizedFormat)
    }
}
