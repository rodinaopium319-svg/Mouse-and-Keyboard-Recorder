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
import com.example.data.model.TimingMode
import com.example.data.model.WindowsKeyboardLayout
import com.example.engine.ImportFileOutcome
import com.example.engine.KeyboardKeyMapper
import com.example.engine.RsmkCompatibilityAnalyzer
import com.example.engine.ShortcutManager
import com.example.engine.WindowsDecodedEvent
import com.example.engine.WindowsRsmkBinaryParser
import com.example.engine.WindowsRsmkParseResult
import com.example.engine.WindowsVirtualKeyMapper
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
        assertEquals(WindowsKeyboardLayout.ARABIC_101, rep.detectedKeyboardLayout)

        // First real keystroke VK_O (0x4F) -> Arabic 'خ' with Alt(54ms)+F1(108ms) release gap = 162ms
        assertEquals(KeyActionType.TEXT_CHAR, cmds[0].type)
        assertEquals("خ", cmds[0].textValue)
        assertEquals(162L, cmds[0].delayBeforeMs)

        // Second real keystroke VK_OEM_6 ']' (0xDD) -> Arabic 'د' with 89ms hold + 55ms up = 144ms
        assertEquals("د", cmds[1].textValue)
        assertEquals(144L, cmds[1].delayBeforeMs)

        // Space + ي + ا + ض + Space + Enter + Ctrl+V
        assertEquals("Space", cmds[2].keyLabel)
        assertEquals("ي", cmds[3].textValue)
        assertEquals("ا", cmds[4].textValue)
        assertEquals("ض", cmds[5].textValue)
        assertEquals("Space", cmds[6].keyLabel)
        assertEquals("Enter", cmds[7].keyLabel)
        assertEquals(KeyActionType.SHORTCUT, cmds[8].type)
        assertEquals("Ctrl + V", cmds[8].keyLabel)

        // Simulate playback timeline duration matches original timing closely
        val totalPlaybackDelay = cmds.sumOf { it.delayBeforeMs }
        assertEquals(331138L, totalPlaybackDelay)

        // Explicit English US re-parse from original binary bytes maps identical physical keys to Latin
        val englishReParse = WindowsRsmkBinaryParser.parse(
            bytes = imported.rawBinaryBytes,
            fileName = rep.fileName,
            directoryLabel = "Documents/RobotSoft/Records",
            keyboardLayout = WindowsKeyboardLayout.ENGLISH_US
        ) as WindowsRsmkParseResult.Success
        assertEquals("o", englishReParse.recording.commands[0].textValue)
        assertEquals("]", englishReParse.recording.commands[1].textValue)
        assertEquals("d", englishReParse.recording.commands[3].textValue)
        assertEquals("h", englishReParse.recording.commands[4].textValue)
        assertEquals("q", englishReParse.recording.commands[5].textValue)
        assertEquals(totalPlaybackDelay, englishReParse.recording.commands.sumOf { it.delayBeforeMs })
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

        // Unsupported v99 header must clearly fail without crashing
        val v99 = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RSMK".toByteArray(Charsets.US_ASCII))
            putInt(99)
            putInt(40)
        }.array()
        val v99Result = WindowsRsmkBinaryParser.parse(v99, "future_v99.rsmk", "Documents/RobotSoft")
        assertTrue(v99Result is WindowsRsmkParseResult.InvalidOrUnsupported)
    }

    @Test
    fun `windows rsmk v1 framed and unframed binaries import cleanly ignoring mouse events`() {
        // Variant A: RSMK v1 with ASCII signature + 12-byte <HHII records + 8-byte trailer
        val sigAscii = "Robot Soft Mouse Record File\u0000".toByteArray(Charsets.US_ASCII)
        val framedHeaderLen = 16 + sigAscii.size + 8 // [payloadLen][tag=3]
        val recCountA = 4
        val payloadA = recCountA * 12 + 8
        val totalA = framedHeaderLen + payloadA
        val bufA = ByteBuffer.allocate(totalA).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RSMK".toByteArray(Charsets.US_ASCII))
            putInt(1)
            putInt(totalA)
            putInt(0)
            put(sigAscii)
            putInt(payloadA)
            putInt(3)
            // Mouse event (120ms) + 'O'(خ) down/up + 'K'(ن) down
            putShort(1); putShort(100); putInt(200); putInt(120)
            putShort(8); putShort(0x4F); putInt(0); putInt(30)
            putShort(9); putShort(0x4F); putInt(0); putInt(25)
            putShort(8); putShort(0x4B); putInt(0); putInt(0)
            putInt(8); putInt(1)
        }

        val outcomeA = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = bufA.array(),
            fileName = "legacy_v1_framed.rsmk",
            directoryLabel = "Downloads",
            repository = null,
            keyboardLayout = WindowsKeyboardLayout.ENGLISH_US
        )
        assertTrue("Expected v1 framed success, got $outcomeA", outcomeA is ImportFileOutcome.WindowsBinaryImported)
        val impA = outcomeA as ImportFileOutcome.WindowsBinaryImported
        assertEquals(1, impA.report.formatVersion)
        assertEquals(1, impA.report.mouseOrNonKeyboardSkippedCount)
        assertEquals("o", impA.recording.commands[0].textValue)
        assertEquals(120L, impA.recording.commands[0].delayBeforeMs)
        assertEquals("k", impA.recording.commands[1].textValue)
        assertEquals(55L, impA.recording.commands[1].delayBeforeMs)

        // Variant B: RSMK v1 unframed direct 16-byte <IIII records without trailer
        val sigB = "Robot Soft V1\u0000".toByteArray(Charsets.US_ASCII) // even length -> aligned at offset 30
        val recCountB = 3
        val totalB = 16 + sigB.size + recCountB * 16
        val bufB = ByteBuffer.allocate(totalB).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RSMK".toByteArray(Charsets.US_ASCII))
            putInt(1)
            putInt(totalB)
            putInt(0)
            put(sigB)
            // 16-byte record: mouse click (type=2, 250ms) + KeyDown 'H' (0x48, 40ms) + KeyUp 'H' (0x48, 0ms)
            putInt(2); putInt(10); putInt(20); putInt(250)
            putInt(8); putInt(0x48); putInt(0); putInt(40)
            putInt(9); putInt(0x48); putInt(0); putInt(0)
        }
        val resB = WindowsRsmkBinaryParser.parse(
            bytes = bufB.array(),
            fileName = "legacy_v1_direct16.rsmk",
            directoryLabel = "Downloads",
            keyboardLayout = WindowsKeyboardLayout.ENGLISH_US
        )
        assertTrue("Expected v1 16-byte direct success, got $resB", resB is WindowsRsmkParseResult.Success)
        val okB = resB as WindowsRsmkParseResult.Success
        assertEquals(1, okB.report.formatVersion)
        assertEquals(16, okB.report.recordStrideBytes)
        assertEquals(1, okB.report.mouseOrNonKeyboardSkippedCount)
        assertEquals("h", okB.recording.commands[0].textValue)
        assertEquals(250L, okB.recording.commands[0].delayBeforeMs)
    }

    @Test
    fun `arabic 101 mapping preserves ligatures punctuation and shift enter distinction`() {
        val events = listOf(
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x42, shift = false, delayMs = 20L), // لا
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x47, shift = true, delayMs = 25L),  // لأ
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x54, shift = true, delayMs = 25L),  // لإ
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x42, shift = true, delayMs = 25L),  // لآ
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0xBF, shift = true, delayMs = 30L),  // ؟
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x0D, shift = true, delayMs = 40L),  // Shift+Enter
            WindowsDecodedEvent.KeyEventRecord(virtualKeyCode = 0x0D, shift = false, delayMs = 50L)  // Enter
        )
        val cmds = WindowsVirtualKeyMapper.toAndroidCommands(
            events = events,
            keyboardLayout = WindowsKeyboardLayout.ARABIC_101
        )
        assertEquals(listOf("لا", "لأ", "لإ", "لآ", "؟"), cmds.take(5).map { it.textValue })
        assertEquals("Shift + Enter", cmds[5].keyLabel)
        assertEquals(KeyboardKeyMapper.MOD_SHIFT, cmds[5].modifiers and KeyboardKeyMapper.MOD_SHIFT)
        assertEquals("Enter", cmds[6].keyLabel)
        assertEquals(0, cmds[6].modifiers)

        // Export and re-import Arabic ligatures + Shift+Enter cleanly
        val exported = WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(
            MacroRecording(name = "ArabicLigatures", commands = cmds)
        )
        val reimported = WindowsRsmkBinaryParser.parse(
            bytes = exported.bytes,
            fileName = "Arabic.rsmk",
            directoryLabel = "Records",
            keyboardLayout = WindowsKeyboardLayout.ARABIC_101
        ) as WindowsRsmkParseResult.Success
        assertEquals("لا", reimported.recording.commands[0].textValue)
        assertEquals("لأ", reimported.recording.commands[1].textValue)
        assertEquals("Shift + Enter", reimported.recording.commands[5].keyLabel)
        assertEquals("Enter", reimported.recording.commands[6].keyLabel)
    }

    @Test
    fun `timing modes and customizable trackbar allow 0ms to 100ms without 50ms or 5ms clamps`() {
        val originalSettings = MacroPlaybackSettings(
            timingMode = TimingMode.ORIGINAL_TIMING,
            speedSliderPosition = 0.5f,
            optimizeSpeed = false
        )
        assertEquals(175L, originalSettings.computeStepDelayMs(175L))
        assertEquals(0L, originalSettings.computeStepDelayMs(0L))

        for (targetMs in listOf(0L, 1L, 5L, 10L, 20L, 30L, 50L, 100L)) {
            val customSettings = MacroPlaybackSettings(
                timingMode = TimingMode.CUSTOM_SPEED,
                customStepDelayMs = targetMs
            )
            assertEquals(targetMs, customSettings.effectiveCustomDelayMs())
            assertEquals(targetMs, customSettings.computeStepDelayMs(450L))
        }

        // Custom slider range: 0ms..100ms step 5ms
        val rangeZeroHundred = MacroPlaybackSettings(
            timingMode = TimingMode.CUSTOM_SPEED,
            speedMinMs = 0L,
            speedMaxMs = 100L,
            speedStepMs = 5L
        )
        assertEquals(0L, rangeZeroHundred.sliderPositionToCustomMs(0.0f))
        assertEquals(50L, rangeZeroHundred.sliderPositionToCustomMs(0.5f))
        assertEquals(100L, rangeZeroHundred.sliderPositionToCustomMs(1.0f))
        assertEquals(0.2f, rangeZeroHundred.customMsToSliderPosition(20L), 0.001f)

        // Custom slider range: 10ms..200ms step 10ms
        val rangeTenTwoHundred = MacroPlaybackSettings(
            timingMode = TimingMode.CUSTOM_SPEED,
            speedMinMs = 10L,
            speedMaxMs = 200L,
            speedStepMs = 10L
        )
        assertEquals(10L, rangeTenTwoHundred.sliderPositionToCustomMs(0.0f))
        assertEquals(200L, rangeTenTwoHundred.sliderPositionToCustomMs(1.0f))
    }

    private fun resolveAnalysisPackageFile(): File {
        val candidates = listOf(
            File("public/assets/aistudio/RSMK_v1_v2_Analysis_Package_a74dbe0a.txt"),
            File("../public/assets/aistudio/RSMK_v1_v2_Analysis_Package_a74dbe0a.txt")
        )
        return candidates.first { it.exists() && it.isFile }
    }

    @Test
    fun `real user RSMK v1 and v2 analysis package decodes and imports both binaries faithfully`() {
        val pkgFile = resolveAnalysisPackageFile()
        val pkgText = pkgFile.readText()
        val sections = RsmkCompatibilityAnalyzer.extractAllBase64Sections(pkgText, pkgFile.name)

        assertEquals(2, sections.size)
        val (v1Bytes, v1Name) = sections[0]
        val (v2Bytes, v2Name) = sections[1]

        // Exact byte-for-byte lengths verified from forensic header analysis
        assertEquals("سد و مد ويب.rsmk", v1Name)
        assertEquals(282505, v1Bytes.size)
        assertEquals("سد ومد ل اسلاير ضحكه كوبي.rsmk", v2Name)
        assertEquals(59086, v2Bytes.size)

        // Parse real RSMK v1 sample (odd record start offset 0x65 + 347 mouse move type=0 events + 16 clicks)
        val v1Snapshot = v1Bytes.copyOf()
        val v1Outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = v1Bytes,
            fileName = v1Name,
            directoryLabel = "Documents/RobotSoft/Records"
        )
        assertTrue("Original v1 bytes must remain unmodified", v1Bytes.contentEquals(v1Snapshot))
        assertTrue("Expected WindowsBinaryImported for V1, got $v1Outcome", v1Outcome is ImportFileOutcome.WindowsBinaryImported)

        val v1Imported = v1Outcome as ImportFileOutcome.WindowsBinaryImported
        val v1Report = v1Imported.report
        assertEquals(1, v1Report.formatVersion)
        assertEquals(282505, v1Report.declaredFileSize)
        assertEquals(282505, v1Report.actualByteSize)
        assertEquals("Robot Soft Mouse Record File, http://www.robot-soft.com", v1Report.headerSignatureText)
        assertEquals(0x00045000, v1Report.headerField0C)
        assertEquals(0x65, v1Report.recordsStartOffset)
        assertEquals(12, v1Report.recordStrideBytes)
        assertEquals(8, v1Report.trailerFirstInt)
        assertEquals(1, v1Report.trailerSecondInt)
        assertEquals(23533, v1Report.totalRawRecords)
        assertEquals(11641, v1Report.keyDownCount)
        assertEquals(11529, v1Report.keyUpCount)
        assertEquals(363, v1Report.mouseOrNonKeyboardSkippedCount)
        assertEquals(347, v1Report.skippedEventTypeHistogram[0])
        assertEquals(8, v1Report.skippedEventTypeHistogram[1])
        assertEquals(8, v1Report.skippedEventTypeHistogram[2])
        assertEquals(373919L, v1Report.totalOriginalDurationMs)
        assertTrue("Expected zero unmapped VKs in V1, found ${v1Report.unmappedVirtualKeys}", v1Report.unmappedVirtualKeys.isEmpty())
        assertEquals(WindowsKeyboardLayout.ARABIC_101, v1Report.detectedKeyboardLayout)

        val v1Cmds = v1Imported.recording.commands
        assertTrue(v1Cmds.size > 10000)
        // All delays leading into every keystroke (including delays absorbed from skipped mouse events) = 369,535ms;
        // remaining 4,384ms is trailing release/idle tail after the final keypress (total 373,919ms in report).
        assertEquals(369535L, v1Cmds.sumOf { it.delayBeforeMs })
        // Verify shortcuts (e.g., Ctrl+V / Ctrl+A / Ctrl+Enter) & Arabic punctuation ('؟', 'خ', 'د') present
        assertTrue(v1Cmds.any { it.type == KeyActionType.SHORTCUT && it.keyLabel == "Ctrl + V" })
        assertTrue(v1Cmds.any { it.type == KeyActionType.SHORTCUT && it.keyLabel == "Ctrl + Enter" })
        assertTrue(v1Cmds.any { it.textValue == "؟" })

        // Parse real RSMK v2 sample alongside V1
        val v2Outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = v2Bytes,
            fileName = v2Name,
            directoryLabel = "Documents/RobotSoft/Records"
        )
        assertTrue("Expected WindowsBinaryImported for V2, got $v2Outcome", v2Outcome is ImportFileOutcome.WindowsBinaryImported)

        val v2Imported = v2Outcome as ImportFileOutcome.WindowsBinaryImported
        val v2Report = v2Imported.report
        assertEquals(2, v2Report.formatVersion)
        assertEquals(59086, v2Report.declaredFileSize)
        assertEquals(59086, v2Report.actualByteSize)
        assertEquals(0x9E, v2Report.recordsStartOffset)
        assertEquals(12, v2Report.recordStrideBytes)
        assertEquals(4910, v2Report.totalRawRecords)
        assertEquals(2473, v2Report.keyDownCount)
        assertEquals(2437, v2Report.keyUpCount)
        assertEquals(0, v2Report.mouseOrNonKeyboardSkippedCount)
        assertEquals(331138L, v2Report.totalOriginalDurationMs)
        assertTrue(v2Report.unmappedVirtualKeys.isEmpty())
        assertEquals(331138L, v2Imported.recording.commands.sumOf { it.delayBeforeMs })

        // Verify v1 binary export & re-import preserves all converted commands without skipped loss
        val v1ReExport = WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(v1Imported.recording, targetVersion = 1)
        assertEquals(1, v1ReExport.formatVersion)
        assertEquals(0, v1ReExport.skippedCommandsCount)
        assertEquals(v1Cmds.size, v1ReExport.exportedCommandCount)

        val bufV1Out = ByteBuffer.wrap(v1ReExport.bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, bufV1Out.getInt(4))
        assertEquals(64, bufV1Out.getInt(0x14))
        assertEquals(9, bufV1Out.getInt(0x54))
        assertEquals(3, bufV1Out.getInt(0x61))

        val v1ReImported = WindowsRsmkBinaryParser.parse(
            bytes = v1ReExport.bytes,
            fileName = "reexported_v1.rsmk",
            directoryLabel = "Records",
            keyboardLayout = WindowsKeyboardLayout.ARABIC_101
        ) as WindowsRsmkParseResult.Success
        assertEquals(1, v1ReImported.report.formatVersion)
        assertEquals(0x65, v1ReImported.report.recordsStartOffset)
        assertEquals(v1Cmds.size, v1ReImported.recording.commands.size)
        assertEquals(
            v1Cmds.take(150).map { Triple(it.type, it.keyLabel, it.modifiers) },
            v1ReImported.recording.commands.take(150).map { Triple(it.type, it.keyLabel, it.modifiers) }
        )

        // Verify ZIP bundle containing real v1 binary imports cleanly
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("samples/v1_sample.rsmk"))
            zos.write(v1Bytes)
            zos.closeEntry()
        }
        val zipV1Outcome = RsmkCompatibilityAnalyzer.inspectAndParse(
            bytes = zipOut.toByteArray(),
            fileName = "v1_bundle.zip",
            directoryLabel = "Records"
        ) as ImportFileOutcome.WindowsBinaryImported
        assertEquals(1, zipV1Outcome.report.formatVersion)
        assertEquals(v1Cmds.size, zipV1Outcome.recording.commands.size)
    }

    @Test
    fun `v1 and v2 binary export round trips preserve Arabic English shortcuts and exact timings`() {
        val sample = MacroRecording(
            name = "DualVersionExport",
            settings = MacroPlaybackSettings(defaultWindowsLayout = WindowsKeyboardLayout.ARABIC_101),
            commands = listOf(
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "س", keyLabel = "س", delayBeforeMs = 70L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "د", keyLabel = "د", delayBeforeMs = 90L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_SPACE, keyLabel = "Space", textValue = " ", delayBeforeMs = 80L),
                KeyboardCommand(type = KeyActionType.TEXT_CHAR, textValue = "؟", keyLabel = "؟", delayBeforeMs = 110L),
                KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_V, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + V", delayBeforeMs = 130L),
                KeyboardCommand(type = KeyActionType.SHORTCUT, keyCode = KeyEvent.KEYCODE_ENTER, modifiers = KeyboardKeyMapper.MOD_CTRL, keyLabel = "Ctrl + Enter", delayBeforeMs = 140L),
                KeyboardCommand(type = KeyActionType.SPECIAL_KEY, keyCode = KeyEvent.KEYCODE_ENTER, keyLabel = "Enter", textValue = "\n", delayBeforeMs = 85L)
            )
        )

        for (targetVer in listOf(1, 2)) {
            val exported = WindowsRsmkBinaryParser.exportToWindowsRsmkBytes(sample, targetVersion = targetVer)
            assertEquals(targetVer, exported.formatVersion)
            assertEquals(0, exported.skippedCommandsCount)
            assertEquals(sample.commands.size, exported.exportedCommandCount)

            val parsed = WindowsRsmkBinaryParser.parse(
                bytes = exported.bytes,
                fileName = "dual_v$targetVer.rsmk",
                directoryLabel = "Records",
                keyboardLayout = WindowsKeyboardLayout.ARABIC_101
            ) as WindowsRsmkParseResult.Success

            assertEquals(targetVer, parsed.report.formatVersion)
            val cmds = parsed.recording.commands
            assertEquals(sample.commands.size, cmds.size)
            assertEquals("س", cmds[0].textValue)
            assertEquals("د", cmds[1].textValue)
            assertEquals(90L, cmds[1].delayBeforeMs)
            assertEquals("Space", cmds[2].keyLabel)
            assertEquals("؟", cmds[3].textValue)
            assertEquals(110L, cmds[3].delayBeforeMs)
            assertEquals("Ctrl + V", cmds[4].keyLabel)
            assertEquals(130L, cmds[4].delayBeforeMs)
            assertEquals("Ctrl + Enter", cmds[5].keyLabel)
            assertEquals(140L, cmds[5].delayBeforeMs)
            assertEquals("Enter", cmds[6].keyLabel)
            assertEquals(85L, cmds[6].delayBeforeMs)
        }
    }

    @Test
    fun `speed multipliers 1X to 50X compute exact fractional and integer delays`() {
        val presets = listOf(1f, 2f, 5f, 10f, 20f, 30f, 40f, 48f, 50f)
        for (x in presets) {
            val s = MacroPlaybackSettings(
                timingMode = TimingMode.ORIGINAL_TIMING,
                speedMultiplierX = x
            )
            assertEquals(x, s.speedMultiplier(), 0.001f)
            assertEquals(80.0 / x.toDouble(), s.computeStepDelayDoubleMs(80L), 0.0001)
            val sliderPos = s.multiplierToSliderPosition(x)
            assertEquals(x, s.sliderPositionToMultiplier(sliderPos), 0.5f)
        }

        val fractional = MacroPlaybackSettings(
            timingMode = TimingMode.ORIGINAL_TIMING,
            speedMultiplierX = 48.0f
        )
        assertEquals(20.0 / 48.0, fractional.computeStepDelayDoubleMs(20L), 0.0001)
        assertEquals("48X", fractional.formatMultiplierLabel())

        // Out of bounds clamping
        assertEquals(1.0f, MacroPlaybackSettings(speedMultiplierX = 0.1f).speedMultiplier(), 0.001f)
        assertEquals(50.0f, MacroPlaybackSettings(speedMultiplierX = 99.0f).speedMultiplier(), 0.001f)
    }

    @Test
    fun `generic placeholder resolver separates empty hint from genuine user text across languages`() {
        // Case 1: Empty box where node.text exposes localized RTL placeholder with Bidi mark and flag=false
        val resolvedHiddenBidiHint = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "\u200Fالرسالة",
            hintText = "الرسالة",
            isShowingHintText = false,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = -1,
            selectionEnd = -1
        )
        assertEquals("", resolvedHiddenBidiHint)

        // Case 2: Standard API 26+ isShowingHintText = true
        val resolvedFlagTrue = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "Message",
            hintText = "Message",
            isShowingHintText = true,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = 0,
            selectionEnd = 0
        )
        assertEquals("", resolvedFlagTrue)

        // Case 3: Ellipsis mismatch ("Write a message…" vs "Write a message...")
        val resolvedEllipsis = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "Write a message\u2026",
            hintText = "Write a message...",
            isShowingHintText = false,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = 0,
            selectionEnd = 0
        )
        assertEquals("", resolvedEllipsis)

        // Case 4: Custom field exposes placeholder only in contentDescription while cursor is at start
        val resolvedDescPlaceholder = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "Aa",
            hintText = null,
            isShowingHintText = false,
            contentDescription = "Aa",
            tooltipText = null,
            extras = null,
            selectionStart = -1,
            selectionEnd = -1
        )
        assertEquals("", resolvedDescPlaceholder)

        // Case 5: Real pre-existing user draft must NEVER be wiped (including trailing space)
        val preservedDraft = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "مرحبا ",
            hintText = "الرسالة",
            isShowingHintText = false,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = 6,
            selectionEnd = 6
        )
        assertEquals("مرحبا ", preservedDraft)

        // Case 6: User manually typed exact word matching hint (confirmed real editable text via selection probe)
        val userTypedHintWord = com.example.service.KeyboardMacroAccessibilityService.resolveEditableText(
            rawText = "الرسالة",
            hintText = "الرسالة",
            isShowingHintText = false,
            contentDescription = null,
            tooltipText = null,
            extras = null,
            selectionStart = 7,
            selectionEnd = 7,
            confirmedRealText = true
        )
        assertEquals("الرسالة", userTypedHintWord)
    }
}


