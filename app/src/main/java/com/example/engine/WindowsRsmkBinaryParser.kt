package com.example.engine

import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

data class WindowsRsmkParseReport(
    val fileName: String,
    val sourceContainer: String?,
    val formatVersion: Int,
    val declaredFileSize: Int,
    val actualByteSize: Int,
    val headerSignatureText: String,
    val headerField0C: Int,
    val trailerFirstInt: Int,
    val trailerSecondInt: Int,
    val totalRawRecords: Int,
    val keyDownCount: Int,
    val keyUpCount: Int,
    val mouseOrNonKeyboardSkippedCount: Int,
    val skippedEventTypeHistogram: Map<Int, Int>,
    val shortcutCount: Int,
    val convertedCommandCount: Int,
    val totalOriginalDurationMs: Long,
    val unmappedVirtualKeys: Set<Int>
)

sealed interface WindowsRsmkParseResult {
    data class Success(
        val recording: MacroRecording,
        val report: WindowsRsmkParseReport
    ) : WindowsRsmkParseResult

    data class InvalidOrUnsupported(
        val reason: String,
        val report: WindowsRsmkParseReport? = null
    ) : WindowsRsmkParseResult
}

data class WindowsRsmkExportResult(
    val bytes: ByteArray,
    val exportedCommandCount: Int,
    val rawRecordCount: Int,
    val skippedCommandsCount: Int
)

/**
 * Real read-only binary parser & structured v2 serializer for RobotSoft
 * Windows Mouse and Keyboard Recorder (.rsmk) binary files.
 *
 * Verified binary structure from real Windows v2 .rsmk captures:
 * - 0x00..0x03: "RSMK" ASCII magic
 * - 0x04..0x07: uint32_le format version (2)
 * - 0x08..0x0B: uint32_le declared file size in bytes
 * - 0x0C..0x0F: uint32_le header field (0x0000F000 observed)
 * - Metadata block with UTF-16LE "Robot Soft Mouse Record File, http://www.robot-soft.com\0"
 * - Event chunk header: [uint32_le payloadBytes] [uint32_le tag=3]
 *   where payloadBytes = recordCount * 12 + 8
 * - Event records (12 bytes each, little-endian):
 *   - uint16 type: 8 = KeyDown, 9 = KeyUp, other values = Mouse/Non-Keyboard (discarded)
 *   - uint16 param1: Windows VK_* virtual-key code (for keyboard events)
 *   - uint32 param2: extended/extra parameter
 *   - uint32 delayMs: post-event delay in milliseconds before the next event
 * - 8-byte trailer at EOF: two uint32_le ints (8, 1 observed)
 */
object WindowsRsmkBinaryParser {

    private const val MAGIC_RSMK = "RSMK"
    private const val SIGNATURE_STRING = "Robot Soft Mouse Record File, http://www.robot-soft.com"
    private const val RECORD_TYPE_KEY_DOWN = 8
    private const val RECORD_TYPE_KEY_UP = 9
    private const val RECORD_SIZE_BYTES = 12
    private const val TRAILER_SIZE_BYTES = 8
    private const val STANDARD_RECORD_HEADER_OFFSET = 0x96
    private const val STANDARD_RECORDS_START_OFFSET = 0x9E

    fun isRsmkBinaryMagic(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'S'.code.toByte() &&
            bytes[2] == 'M'.code.toByte() &&
            bytes[3] == 'K'.code.toByte()
    }

    fun parse(
        bytes: ByteArray,
        fileName: String,
        directoryLabel: String,
        sourceContainer: String? = null
    ): WindowsRsmkParseResult {
        if (!isRsmkBinaryMagic(bytes)) {
            return WindowsRsmkParseResult.InvalidOrUnsupported("Missing RSMK binary magic header.")
        }
        if (bytes.size < STANDARD_RECORDS_START_OFFSET + TRAILER_SIZE_BYTES) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                "File is too short (${bytes.size} bytes) to be a valid Windows .rsmk recording."
            )
        }

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buffer.getInt(4)
        val declaredSize = buffer.getInt(8)
        val headerField0C = buffer.getInt(12)

        if (version != 2) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Unsupported Windows .rsmk binary version: v$version (verified parser supports v2)."
            )
        }

        val signatureText = extractUtf16LeSignature(bytes)

        val recordHeaderOffset = locateRecordChunkHeaderOffset(bytes, buffer)
            ?: return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Could not locate a valid 12-byte event record chunk (version=$version, size=${bytes.size} bytes). " +
                    "The file may be truncated or use an unrecognized variant."
            )

        val payloadBytes = buffer.getInt(recordHeaderOffset)
        val recordsStart = recordHeaderOffset + 8
        val trailerOffset = bytes.size - TRAILER_SIZE_BYTES
        val recordsByteSpan = trailerOffset - recordsStart

        if (recordsByteSpan < 0 || recordsByteSpan % RECORD_SIZE_BYTES != 0) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Invalid .rsmk event stream alignment (payload=$payloadBytes, span=$recordsByteSpan bytes)."
            )
        }

        val totalRecords = recordsByteSpan / RECORD_SIZE_BYTES
        val trailerFirst = buffer.getInt(trailerOffset)
        val trailerSecond = buffer.getInt(trailerOffset + 4)

        val activeCtrlVks = mutableSetOf<Int>()
        val activeAltVks = mutableSetOf<Int>()
        val activeShiftVks = mutableSetOf<Int>()

        var keyDownCount = 0
        var keyUpCount = 0
        var mouseOrNonKeyboardSkippedCount = 0
        val skippedHistogram = linkedMapOf<Int, Int>()
        var totalDurationMs = 0L
        val unmappedVks = linkedSetOf<Int>()

        val decodedEvents = ArrayList<WindowsDecodedEvent>(totalRecords * 2)

        for (i in 0 until totalRecords) {
            val offset = recordsStart + i * RECORD_SIZE_BYTES
            val eventType = buffer.getShort(offset).toInt() and 0xFFFF
            val param1 = buffer.getShort(offset + 2).toInt() and 0xFFFF
            val param2 = buffer.getInt(offset + 4)
            val delayMs = (buffer.getInt(offset + 8).toLong() and 0xFFFF_FFFFL)

            totalDurationMs += delayMs

            when (eventType) {
                RECORD_TYPE_KEY_DOWN -> {
                    keyDownCount++
                    when {
                        WindowsVirtualKeyMapper.isCtrlVirtualKey(param1) -> {
                            activeCtrlVks.add(param1)
                            decodedEvents.add(WindowsDecodedEvent.DelayRecord(delayMs))
                        }
                        WindowsVirtualKeyMapper.isAltVirtualKey(param1) -> {
                            activeAltVks.add(param1)
                            decodedEvents.add(WindowsDecodedEvent.DelayRecord(delayMs))
                        }
                        WindowsVirtualKeyMapper.isShiftVirtualKey(param1) -> {
                            activeShiftVks.add(param1)
                            decodedEvents.add(WindowsDecodedEvent.DelayRecord(delayMs))
                        }
                        WindowsVirtualKeyMapper.isModifierVirtualKey(param1) -> {
                            decodedEvents.add(WindowsDecodedEvent.DelayRecord(delayMs))
                        }
                        else -> {
                            if (WindowsVirtualKeyMapper.mapWindowsVkToAndroidKeyCode(param1) == 0) {
                                unmappedVks.add(param1)
                            }
                            decodedEvents.add(
                                WindowsDecodedEvent.KeyEventRecord(
                                    virtualKeyCode = param1,
                                    isKeyUp = false,
                                    ctrl = activeCtrlVks.isNotEmpty(),
                                    alt = activeAltVks.isNotEmpty(),
                                    shift = activeShiftVks.isNotEmpty(),
                                    delayMs = 0L
                                )
                            )
                            if (delayMs > 0L) {
                                decodedEvents.add(WindowsDecodedEvent.DelayRecord(delayMs))
                            }
                        }
                    }
                }

                RECORD_TYPE_KEY_UP -> {
                    keyUpCount++
                    when {
                        WindowsVirtualKeyMapper.isCtrlVirtualKey(param1) -> {
                            activeCtrlVks.remove(param1)
                            if (param1 == 0x11) activeCtrlVks.clear()
                        }
                        WindowsVirtualKeyMapper.isAltVirtualKey(param1) -> {
                            activeAltVks.remove(param1)
                            if (param1 == 0x12) activeAltVks.clear()
                        }
                        WindowsVirtualKeyMapper.isShiftVirtualKey(param1) -> {
                            activeShiftVks.remove(param1)
                            if (param1 == 0x10) activeShiftVks.clear()
                        }
                    }
                    decodedEvents.add(
                        WindowsDecodedEvent.KeyEventRecord(
                            virtualKeyCode = param1,
                            isKeyUp = true,
                            delayMs = delayMs
                        )
                    )
                }

                else -> {
                    // Discard mouse / non-keyboard events completely while preserving elapsed timing
                    mouseOrNonKeyboardSkippedCount++
                    skippedHistogram[eventType] = (skippedHistogram[eventType] ?: 0) + 1
                    decodedEvents.add(
                        WindowsDecodedEvent.MouseEvent(
                            actionKind = "NON_KEYBOARD_TYPE_$eventType",
                            x = param1,
                            y = param2,
                            delayMs = delayMs
                        )
                    )
                }
            }
        }

        val androidCommands = WindowsVirtualKeyMapper.toAndroidCommands(decodedEvents)
        val shortcutCount = androidCommands.count { it.type == KeyActionType.SHORTCUT }

        val report = WindowsRsmkParseReport(
            fileName = fileName,
            sourceContainer = sourceContainer,
            formatVersion = version,
            declaredFileSize = declaredSize,
            actualByteSize = bytes.size,
            headerSignatureText = signatureText,
            headerField0C = headerField0C,
            trailerFirstInt = trailerFirst,
            trailerSecondInt = trailerSecond,
            totalRawRecords = totalRecords,
            keyDownCount = keyDownCount,
            keyUpCount = keyUpCount,
            mouseOrNonKeyboardSkippedCount = mouseOrNonKeyboardSkippedCount,
            skippedEventTypeHistogram = skippedHistogram,
            shortcutCount = shortcutCount,
            convertedCommandCount = androidCommands.size,
            totalOriginalDurationMs = totalDurationMs,
            unmappedVirtualKeys = unmappedVks
        )

        if (androidCommands.isEmpty()) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                reason = "Windows .rsmk v$version parsed ($totalRecords records, " +
                    "$mouseOrNonKeyboardSkippedCount mouse/non-keyboard events ignored), " +
                    "but it contains 0 keyboard commands to import.",
                report = report
            )
        }

        val cleanName = fileName.substringBeforeLast('.').ifBlank { "Windows Recording" }
        val now = System.currentTimeMillis()
        val recording = MacroRecording(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            locationPath = "$directoryLabel/$cleanName.rsmk",
            commands = androidCommands,
            settings = MacroPlaybackSettings(recordDirectoryLabel = directoryLabel),
            createdAt = now,
            updatedAt = now
        )

        return WindowsRsmkParseResult.Success(recording = recording, report = report)
    }

    /**
     * Serializes an Android MacroRecording back into the verified Windows .rsmk v2 binary layout
     * (keyboard-only records with exact millisecond post-event delays).
     */
    fun exportToWindowsRsmkBytes(recording: MacroRecording): WindowsRsmkExportResult {
        data class RawRecord(val type: Int, val vk: Int, val param2: Int, val delayMs: Long)

        val records = mutableListOf<RawRecord>()
        var exportedCount = 0
        var skippedCount = 0
        var pendingDelayMs = 0L
        var elapsedSinceLastKeyDownMs = 0L

        for (cmd in recording.commands) {
            val stepDelay = cmd.delayBeforeMs.coerceAtLeast(0L)
            if (cmd.type == KeyActionType.DELAY) {
                pendingDelayMs += stepDelay
                continue
            }

            val mapping = WindowsVirtualKeyMapper.mapAndroidCommandToWindowsVk(cmd)
            if (mapping == null) {
                skippedCount++
                pendingDelayMs += stepDelay
                continue
            }

            exportedCount++
            val desiredGapMs = pendingDelayMs + stepDelay
            pendingDelayMs = 0L

            val modDown = mutableListOf<Int>()
            if (mapping.ctrl) modDown.add(0xA2) // VK_LCONTROL
            if (mapping.alt) modDown.add(0xA4)  // VK_LMENU
            if (mapping.shift) modDown.add(0xA0) // VK_LSHIFT

            val modPreDelayTotal = modDown.size * 10L
            // Attach remaining wait onto previous release record so down-to-down spacing matches desiredGapMs
            if (records.isNotEmpty()) {
                val extraGap = (desiredGapMs - elapsedSinceLastKeyDownMs - modPreDelayTotal).coerceAtLeast(0L)
                if (extraGap > 0L) {
                    val lastIdx = records.lastIndex
                    val prev = records[lastIdx]
                    records[lastIdx] = prev.copy(delayMs = prev.delayMs + extraGap)
                }
            }

            for (modVk in modDown) {
                records.add(RawRecord(RECORD_TYPE_KEY_DOWN, modVk, 0, 10L))
            }
            val holdMs = 20L
            val releaseGapMs = if (modDown.isNotEmpty()) 10L else 0L
            records.add(RawRecord(RECORD_TYPE_KEY_DOWN, mapping.vk, 0, holdMs))
            records.add(RawRecord(RECORD_TYPE_KEY_UP, mapping.vk, 0, releaseGapMs))
            for (modVk in modDown.asReversed()) {
                records.add(RawRecord(RECORD_TYPE_KEY_UP, modVk, 0, 0L))
            }
            elapsedSinceLastKeyDownMs = holdMs + releaseGapMs
        }

        if (records.isNotEmpty() && pendingDelayMs > 0L) {
            val lastIdx = records.lastIndex
            val prev = records[lastIdx]
            records[lastIdx] = prev.copy(delayMs = prev.delayMs + pendingDelayMs)
        }

        val payloadBytes = records.size * RECORD_SIZE_BYTES + TRAILER_SIZE_BYTES
        val totalFileSize = STANDARD_RECORDS_START_OFFSET + payloadBytes
        val out = ByteBuffer.allocate(totalFileSize).order(ByteOrder.LITTLE_ENDIAN)

        // 0x00..0x0F main file header
        out.put(MAGIC_RSMK.toByteArray(Charsets.US_ASCII))
        out.putInt(2)                  // format version
        out.putInt(totalFileSize)      // total file size
        out.putInt(0x0000F000)         // observed header field 0x0C

        // 0x10..0x8F metadata block (120-byte body)
        out.putInt(4)
        out.putInt(120)
        out.putInt(4)
        val sigBytes = (SIGNATURE_STRING + "\u0000").toByteArray(Charsets.UTF_16LE)
        out.put(sigBytes)              // 112 bytes
        out.putInt(10)

        // 0x90..0x9D chunk framing before record array
        out.putInt(4)
        out.putShort(0)
        out.putInt(payloadBytes)
        out.putInt(3)

        // 0x9E..EOF-8 records
        for (rec in records) {
            out.putShort((rec.type and 0xFFFF).toShort())
            out.putShort((rec.vk and 0xFFFF).toShort())
            out.putInt(rec.param2)
            out.putInt(rec.delayMs.coerceIn(0L, 0xFFFF_FFFFL).toInt())
        }

        // EOF-8..EOF trailer
        out.putInt(8)
        out.putInt(1)

        return WindowsRsmkExportResult(
            bytes = out.array(),
            exportedCommandCount = exportedCount,
            rawRecordCount = records.size,
            skippedCommandsCount = skippedCount
        )
    }

    private fun extractUtf16LeSignature(bytes: ByteArray): String {
        val sigPrefix = "Robot Soft"
        val needle = sigPrefix.toByteArray(Charsets.UTF_16LE)
        val idx = findSubarray(bytes, needle, start = 16, end = minOf(bytes.size, 256))
        if (idx < 0) return ""
        val sb = StringBuilder()
        var p = idx
        while (p + 1 < bytes.size && p - idx < 200) {
            val ch = ((bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8)).toChar()
            if (ch == '\u0000') break
            if (ch.code in 0x20..0x7E) sb.append(ch)
            p += 2
        }
        return sb.toString()
    }

    private fun locateRecordChunkHeaderOffset(bytes: ByteArray, buffer: ByteBuffer): Int? {
        if (bytes.size >= STANDARD_RECORDS_START_OFFSET + TRAILER_SIZE_BYTES) {
            val stdPayload = buffer.getInt(STANDARD_RECORD_HEADER_OFFSET)
            val stdTag = buffer.getInt(STANDARD_RECORD_HEADER_OFFSET + 4)
            if (stdTag == 3 &&
                STANDARD_RECORDS_START_OFFSET + stdPayload == bytes.size &&
                stdPayload >= TRAILER_SIZE_BYTES &&
                (stdPayload - TRAILER_SIZE_BYTES) % RECORD_SIZE_BYTES == 0
            ) {
                return STANDARD_RECORD_HEADER_OFFSET
            }
        }

        val scanEnd = minOf(bytes.size - TRAILER_SIZE_BYTES - 8, 512)
        var pos = 0x20
        while (pos <= scanEnd) {
            val payloadLen = buffer.getInt(pos)
            val chunkTag = buffer.getInt(pos + 4)
            if (chunkTag == 3 &&
                payloadLen >= TRAILER_SIZE_BYTES &&
                pos + 8 + payloadLen == bytes.size &&
                (payloadLen - TRAILER_SIZE_BYTES) % RECORD_SIZE_BYTES == 0
            ) {
                return pos
            }
            pos += 2
        }
        return null
    }

    private fun findSubarray(haystack: ByteArray, needle: ByteArray, start: Int, end: Int): Int {
        val limit = minOf(end, haystack.size) - needle.size
        for (i in start..limit) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }
}
