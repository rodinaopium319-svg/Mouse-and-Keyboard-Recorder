package com.example.engine

import com.example.data.model.KeyActionType
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.MacroRecording
import com.example.data.model.WindowsKeyboardLayout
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
    val recordStrideBytes: Int,
    val recordsStartOffset: Int,
    val detectedKeyboardLayout: WindowsKeyboardLayout,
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
    val skippedCommandsCount: Int,
    val formatVersion: Int = 2
)

/**
 * Dedicated binary parser & structured v1/v2 serializer for RobotSoft
 * Windows Mouse and Keyboard Recorder (.rsmk v1 and v2) binary files.
 *
 * Verified binary structure:
 * - Both v1 & v2 use Little-Endian streams, 12-byte `<HHII` records (`eventType, param1, param2, delayMs`),
 *   and an 8-byte `[uint32=8][uint32=1]` EOF trailer.
 * - v1 header uses US-ASCII metadata (`metaLen=64`, trailing tag `9`), followed by a 5-byte `[uint32=4][0x00]`
 *   empty string chunk placing the record array chunk header at odd offset `0x5D` and records at `0x65`.
 * - v2 header uses UTF-16LE metadata (`metaLen=120`, trailing tag `10`), followed by a 6-byte `[uint32=4][0x0000]`
 *   empty wide string chunk placing the record array chunk header at `0x96` and records at `0x9E`.
 */
object WindowsRsmkBinaryParser {

    private const val MAGIC_RSMK = "RSMK"
    private const val SIGNATURE_STRING = "Robot Soft Mouse Record File, http://www.robot-soft.com"

    private const val RECORD_TYPE_MOUSE_MOVE = 0
    private const val RECORD_TYPE_KEY_DOWN = 8
    private const val RECORD_TYPE_KEY_UP = 9

    private const val RECORD_SIZE_BYTES = 12
    private const val TRAILER_SIZE_BYTES = 8

    private const val V1_STANDARD_RECORDS_START_OFFSET = 0x65
    private const val V2_STANDARD_RECORD_HEADER_OFFSET = 0x96
    private const val V2_STANDARD_RECORDS_START_OFFSET = 0x9E

    private data class RecordBlockLayout(
        val recordsStart: Int,
        val recordSize: Int,
        val trailerSize: Int,
        val payloadBytes: Int
    )

    private data class ResolvedVersionHeader(
        val signatureText: String,
        val blockLayout: RecordBlockLayout
    )

    private data class EncodedRawRecord(
        val type: Int,
        val vk: Int,
        val param2: Int,
        val delayMs: Long
    )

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
        sourceContainer: String? = null,
        keyboardLayout: WindowsKeyboardLayout = WindowsKeyboardLayout.AUTO_DETECT
    ): WindowsRsmkParseResult {
        if (!isRsmkBinaryMagic(bytes)) {
            return WindowsRsmkParseResult.InvalidOrUnsupported("Missing RSMK binary magic header.")
        }
        if (bytes.size < 28) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                "File is too short (${bytes.size} bytes) to be a valid Windows .rsmk recording."
            )
        }

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buffer.getInt(4)
        val declaredSize = buffer.getInt(8)
        val headerField0C = buffer.getInt(12)

        return when (version) {
            1 -> parseV1(
                bytes = bytes,
                buffer = buffer,
                declaredSize = declaredSize,
                headerField0C = headerField0C,
                fileName = fileName,
                directoryLabel = directoryLabel,
                sourceContainer = sourceContainer,
                keyboardLayout = keyboardLayout
            )
            2 -> parseV2(
                bytes = bytes,
                buffer = buffer,
                declaredSize = declaredSize,
                headerField0C = headerField0C,
                fileName = fileName,
                directoryLabel = directoryLabel,
                sourceContainer = sourceContainer,
                keyboardLayout = keyboardLayout
            )
            else -> WindowsRsmkParseResult.InvalidOrUnsupported(
                "Unsupported Windows .rsmk binary version: v$version (supported: v1 and v2)."
            )
        }
    }

    /**
     * Dedicated RSMK v1 parser (US-ASCII metadata header, arbitrary byte-aligned chunk offsets such as 0x5D / 0x65,
     * full mouse event support for types 0..7 including MouseMove type=0, plus unframed legacy fallbacks).
     */
    fun parseV1(
        bytes: ByteArray,
        buffer: ByteBuffer,
        declaredSize: Int,
        headerField0C: Int,
        fileName: String,
        directoryLabel: String,
        sourceContainer: String? = null,
        keyboardLayout: WindowsKeyboardLayout = WindowsKeyboardLayout.AUTO_DETECT
    ): WindowsRsmkParseResult {
        val resolved = resolveV1Layout(bytes, buffer)
            ?: return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Could not locate a valid v1 event record block inside '$fileName' (${bytes.size} bytes). " +
                    "The file may be truncated or corrupt."
            )

        return parseResolvedRecordStream(
            bytes = bytes,
            buffer = buffer,
            version = 1,
            declaredSize = declaredSize,
            headerField0C = headerField0C,
            signatureText = resolved.signatureText,
            blockLayout = resolved.blockLayout,
            fileName = fileName,
            directoryLabel = directoryLabel,
            sourceContainer = sourceContainer,
            keyboardLayout = keyboardLayout
        )
    }

    /**
     * Dedicated RSMK v2 parser (UTF-16LE metadata header, chunk framing at 0x96 -> records at 0x9E,
     * plus general byte-step chunk fallback for custom UTF-16LE comment headers).
     */
    fun parseV2(
        bytes: ByteArray,
        buffer: ByteBuffer,
        declaredSize: Int,
        headerField0C: Int,
        fileName: String,
        directoryLabel: String,
        sourceContainer: String? = null,
        keyboardLayout: WindowsKeyboardLayout = WindowsKeyboardLayout.AUTO_DETECT
    ): WindowsRsmkParseResult {
        val resolved = resolveV2Layout(bytes, buffer)
            ?: return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Could not locate a valid v2 event record block inside '$fileName' (${bytes.size} bytes). " +
                    "The file may be truncated or corrupt."
            )

        return parseResolvedRecordStream(
            bytes = bytes,
            buffer = buffer,
            version = 2,
            declaredSize = declaredSize,
            headerField0C = headerField0C,
            signatureText = resolved.signatureText,
            blockLayout = resolved.blockLayout,
            fileName = fileName,
            directoryLabel = directoryLabel,
            sourceContainer = sourceContainer,
            keyboardLayout = keyboardLayout
        )
    }

    private fun parseResolvedRecordStream(
        bytes: ByteArray,
        buffer: ByteBuffer,
        version: Int,
        declaredSize: Int,
        headerField0C: Int,
        signatureText: String,
        blockLayout: RecordBlockLayout,
        fileName: String,
        directoryLabel: String,
        sourceContainer: String?,
        keyboardLayout: WindowsKeyboardLayout
    ): WindowsRsmkParseResult {
        val recordsStart = blockLayout.recordsStart
        val recordSize = blockLayout.recordSize
        val trailerOffset = bytes.size - blockLayout.trailerSize
        val recordsByteSpan = trailerOffset - recordsStart

        if (recordsByteSpan <= 0 || recordsByteSpan % recordSize != 0) {
            return WindowsRsmkParseResult.InvalidOrUnsupported(
                "Invalid .rsmk v$version event stream alignment (payload=${blockLayout.payloadBytes}, span=$recordsByteSpan bytes)."
            )
        }

        val totalRecords = recordsByteSpan / recordSize
        val trailerFirst = if (blockLayout.trailerSize >= 4) buffer.getInt(trailerOffset) else 0
        val trailerSecond = if (blockLayout.trailerSize >= 8) buffer.getInt(trailerOffset + 4) else 0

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
            val offset = recordsStart + i * recordSize
            val eventType: Int
            val param1: Int
            val param2: Int
            val delayMs: Long

            if (recordSize == 16) {
                eventType = buffer.getInt(offset)
                param1 = buffer.getInt(offset + 4)
                param2 = buffer.getInt(offset + 8)
                delayMs = (buffer.getInt(offset + 12).toLong() and 0xFFFF_FFFFL)
            } else {
                eventType = buffer.getShort(offset).toInt() and 0xFFFF
                param1 = buffer.getShort(offset + 2).toInt() and 0xFFFF
                param2 = buffer.getInt(offset + 4)
                delayMs = (buffer.getInt(offset + 8).toLong() and 0xFFFF_FFFFL)
            }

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
                    // Discard mouse / non-keyboard events (including type=0 MouseMove, 1..7 clicks/wheel)
                    // completely while preserving their exact elapsed millisecond timing
                    mouseOrNonKeyboardSkippedCount++
                    skippedHistogram[eventType] = (skippedHistogram[eventType] ?: 0) + 1
                    decodedEvents.add(
                        WindowsDecodedEvent.MouseEvent(
                            actionKind = if (eventType == RECORD_TYPE_MOUSE_MOVE) "MOUSE_MOVE" else "NON_KEYBOARD_TYPE_$eventType",
                            x = param1,
                            y = param2,
                            delayMs = delayMs
                        )
                    )
                }
            }
        }

        val resolvedLayout = if (keyboardLayout == WindowsKeyboardLayout.AUTO_DETECT) {
            WindowsVirtualKeyMapper.detectLikelyLayout(decodedEvents, fileName)
        } else {
            keyboardLayout
        }

        val androidCommands = WindowsVirtualKeyMapper.toAndroidCommands(
            events = decodedEvents,
            keyboardLayout = resolvedLayout,
            fileNameHint = fileName
        )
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
            recordStrideBytes = recordSize,
            recordsStartOffset = recordsStart,
            detectedKeyboardLayout = resolvedLayout,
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
            settings = MacroPlaybackSettings(
                recordDirectoryLabel = directoryLabel,
                defaultWindowsLayout = resolvedLayout
            ),
            createdAt = now,
            updatedAt = now
        )

        return WindowsRsmkParseResult.Success(recording = recording, report = report)
    }

    /**
     * Serializes an Android MacroRecording back into the verified Windows .rsmk v1 or v2 binary layout
     * (keyboard-only 12-byte `<HHII` records with exact millisecond delays and 8-byte `[8, 1]` trailer).
     */
    fun exportToWindowsRsmkBytes(
        recording: MacroRecording,
        targetVersion: Int = 2
    ): WindowsRsmkExportResult {
        require(targetVersion == 1 || targetVersion == 2) {
            "Only Windows .rsmk v1 and v2 export are supported (requested v$targetVersion)."
        }

        val preferredLayout = when {
            recording.settings.defaultWindowsLayout != WindowsKeyboardLayout.AUTO_DETECT ->
                recording.settings.defaultWindowsLayout
            recording.commands.any { cmd -> cmd.textValue.any { it in '\u0600'..'\u06FF' } } ||
                recording.name.any { it in '\u0600'..'\u06FF' } ->
                WindowsKeyboardLayout.ARABIC_101
            else -> WindowsKeyboardLayout.ENGLISH_US
        }

        val records = mutableListOf<EncodedRawRecord>()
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

            val mapping = WindowsVirtualKeyMapper.mapAndroidCommandToWindowsVk(cmd, preferredLayout)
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
                records.add(EncodedRawRecord(RECORD_TYPE_KEY_DOWN, modVk, 0, 10L))
            }
            val holdMs = 20L
            val releaseGapMs = if (modDown.isNotEmpty()) 10L else 0L
            records.add(EncodedRawRecord(RECORD_TYPE_KEY_DOWN, mapping.vk, 0, holdMs))
            records.add(EncodedRawRecord(RECORD_TYPE_KEY_UP, mapping.vk, 0, releaseGapMs))
            for (modVk in modDown.asReversed()) {
                records.add(EncodedRawRecord(RECORD_TYPE_KEY_UP, modVk, 0, 0L))
            }
            elapsedSinceLastKeyDownMs = holdMs + releaseGapMs
        }

        if (records.isNotEmpty() && pendingDelayMs > 0L) {
            val lastIdx = records.lastIndex
            val prev = records[lastIdx]
            records[lastIdx] = prev.copy(delayMs = prev.delayMs + pendingDelayMs)
        }

        val payloadBytes = records.size * RECORD_SIZE_BYTES + TRAILER_SIZE_BYTES
        val recordsStartOffset = if (targetVersion == 1) {
            V1_STANDARD_RECORDS_START_OFFSET
        } else {
            V2_STANDARD_RECORDS_START_OFFSET
        }
        val totalFileSize = recordsStartOffset + payloadBytes
        val capacityHint = if (targetVersion == 1) {
            maxOf(0x0001_0000, (totalFileSize + 0x0FFF) and 0x7FFF_F000)
        } else {
            maxOf(0x0000_F000, (totalFileSize + 0x0FFF) and 0x7FFF_F000)
        }

        val out = ByteBuffer.allocate(totalFileSize).order(ByteOrder.LITTLE_ENDIAN)

        // 0x00..0x0F main file header
        out.put(MAGIC_RSMK.toByteArray(Charsets.US_ASCII))
        out.putInt(targetVersion)
        out.putInt(totalFileSize)
        out.putInt(capacityHint)

        if (targetVersion == 1) {
            // 0x10..0x57 v1 metadata block (64-byte ASCII body + trailing 9)
            out.putInt(4)
            out.putInt(64)
            out.putInt(4)
            val asciiSigBytes = (SIGNATURE_STRING + "\u0000").toByteArray(Charsets.US_ASCII)
            out.put(asciiSigBytes) // 56 bytes
            out.putInt(9)

            // 0x58..0x64 v1 post-metadata comment chunk (5 bytes) + record array framing (8 bytes at odd 0x5D)
            out.putInt(4)
            out.put(0.toByte())
            out.putInt(payloadBytes)
            out.putInt(3)
        } else {
            // 0x10..0x8F v2 metadata block (120-byte UTF-16LE body + trailing 10)
            out.putInt(4)
            out.putInt(120)
            out.putInt(4)
            val utf16SigBytes = (SIGNATURE_STRING + "\u0000").toByteArray(Charsets.UTF_16LE)
            out.put(utf16SigBytes) // 112 bytes
            out.putInt(10)

            // 0x90..0x9D v2 post-metadata comment chunk (6 bytes) + record array framing (8 bytes at 0x96)
            out.putInt(4)
            out.putShort(0)
            out.putInt(payloadBytes)
            out.putInt(3)
        }

        // recordsStart..EOF-8 records (12-byte <HHII)
        for (rec in records) {
            out.putShort((rec.type and 0xFFFF).toShort())
            out.putShort((rec.vk and 0xFFFF).toShort())
            out.putInt(rec.param2)
            out.putInt(rec.delayMs.coerceIn(0L, 0xFFFF_FFFFL).toInt())
        }

        // EOF-8..EOF trailer [8, 1]
        out.putInt(8)
        out.putInt(1)

        return WindowsRsmkExportResult(
            bytes = out.array(),
            exportedCommandCount = exportedCount,
            rawRecordCount = records.size,
            skippedCommandsCount = skippedCount,
            formatVersion = targetVersion
        )
    }

    private fun resolveV1Layout(bytes: ByteArray, buffer: ByteBuffer): ResolvedVersionHeader? {
        val (sigText, sigEnd) = extractAsciiSignatureAndEndOffset(bytes)

        // 1. Exact deterministic V1 header walk: [0x10]=4, [0x14]=metaLen -> optional tag-4 ASCII comment(s) -> [payloadLen][tag=3]
        if (bytes.size >= 0x18 + 16 && buffer.getInt(0x10) == 4) {
            val metaLen = buffer.getInt(0x14)
            if (metaLen in 8..1024 && 0x18 + metaLen + 8 <= bytes.size) {
                var cursor = 0x18 + metaLen
                var walkSteps = 0
                while (walkSteps < 6 && cursor + 8 <= bytes.size) {
                    val tag = buffer.getInt(cursor)
                    val nextInt = buffer.getInt(cursor + 4)
                    // Check if cursor already points directly to record chunk [payloadLen][tag=3]
                    if (nextInt in 0..16 && tag > 0 && cursor + 8 + tag == bytes.size) {
                        val candidate = matchFramedPayload(
                            buffer = buffer,
                            chunkHeaderOffset = cursor,
                            payloadLen = tag,
                            fileSize = bytes.size
                        )
                        if (candidate != null) {
                            return ResolvedVersionHeader(
                                signatureText = sigText.ifEmpty { readAsciiStringAtMeta(bytes, metaLen) },
                                blockLayout = candidate
                            )
                        }
                    }
                    if (tag == 4) {
                        // Null-terminated 8-bit ANSI/ASCII sub-string chunk
                        var p = cursor + 4
                        while (p < bytes.size && p - (cursor + 4) < 1024 && bytes[p] != 0.toByte()) {
                            p++
                        }
                        if (p < bytes.size && bytes[p] == 0.toByte()) {
                            cursor = p + 1
                            walkSteps++
                            continue
                        }
                    }
                    break
                }
            }
        }

        // 2. General framed chunk scan stepping byte-by-byte (critical: V1 ASCII headers yield odd offsets like 0x5D / 0x65!)
        val framed = scanFramedChunkByteAligned(
            bytes = bytes,
            buffer = buffer,
            candidateStarts = listOf(maxOf(16, sigEnd - 4), 0x10)
        )
        if (framed != null) {
            return ResolvedVersionHeader(sigText, framed)
        }

        // 3. Direct unframed alignment fallback for minimal v1 streams without chunk header
        val directStartMin = maxOf(16, sigEnd)
        val directStartMax = minOf(bytes.size - 12, 512)
        val hasStandardTrailer = bytes.size >= 24 &&
            buffer.getInt(bytes.size - 8) == 8 &&
            buffer.getInt(bytes.size - 4) in 0..16
        val candidateTrailers = if (hasStandardTrailer) listOf(8, 0) else listOf(0)
        for (trailer in candidateTrailers) {
            for (stride in listOf(12, 16)) {
                var start = directStartMin
                while (start <= directStartMax) {
                    val span = bytes.size - trailer - start
                    if (span >= stride && span % stride == 0) {
                        val count = span / stride
                        if (validateRecordStreamSanity(buffer, start, count, stride, strictKeyboardOrMouse = true)) {
                            return ResolvedVersionHeader(
                                signatureText = sigText,
                                blockLayout = RecordBlockLayout(
                                    recordsStart = start,
                                    recordSize = stride,
                                    trailerSize = trailer,
                                    payloadBytes = span + trailer
                                )
                            )
                        }
                    }
                    start++
                }
            }
        }
        return null
    }

    private fun resolveV2Layout(bytes: ByteArray, buffer: ByteBuffer): ResolvedVersionHeader? {
        val (sigText, sigEnd) = extractUtf16SignatureAndEndOffset(bytes)

        // 1. Standard fixed V2 fast-path at 0x96 -> 0x9E (12-byte <HHII records + 8-byte trailer)
        if (bytes.size >= V2_STANDARD_RECORDS_START_OFFSET + TRAILER_SIZE_BYTES + RECORD_SIZE_BYTES) {
            val stdPayload = buffer.getInt(V2_STANDARD_RECORD_HEADER_OFFSET)
            val stdTag = buffer.getInt(V2_STANDARD_RECORD_HEADER_OFFSET + 4)
            if (stdTag == 3 &&
                V2_STANDARD_RECORDS_START_OFFSET + stdPayload == bytes.size &&
                stdPayload >= TRAILER_SIZE_BYTES + RECORD_SIZE_BYTES &&
                (stdPayload - TRAILER_SIZE_BYTES) % RECORD_SIZE_BYTES == 0
            ) {
                return ResolvedVersionHeader(
                    signatureText = sigText,
                    blockLayout = RecordBlockLayout(
                        recordsStart = V2_STANDARD_RECORDS_START_OFFSET,
                        recordSize = RECORD_SIZE_BYTES,
                        trailerSize = TRAILER_SIZE_BYTES,
                        payloadBytes = stdPayload
                    )
                )
            }
        }

        // 2. Deterministic V2 metadata + UTF-16LE sub-chunk walk
        if (bytes.size >= 0x18 + 16 && buffer.getInt(0x10) == 4) {
            val metaLen = buffer.getInt(0x14)
            if (metaLen in 8..2048 && 0x18 + metaLen + 8 <= bytes.size) {
                var cursor = 0x18 + metaLen
                var walkSteps = 0
                while (walkSteps < 6 && cursor + 8 <= bytes.size) {
                    val tag = buffer.getInt(cursor)
                    val nextInt = buffer.getInt(cursor + 4)
                    if (nextInt in 0..16 && tag > 0 && cursor + 8 + tag == bytes.size) {
                        val candidate = matchFramedPayload(buffer, cursor, tag, bytes.size)
                        if (candidate != null) {
                            return ResolvedVersionHeader(sigText, candidate)
                        }
                    }
                    if (tag == 4) {
                        // Null-terminated UTF-16LE sub-string chunk
                        var p = cursor + 4
                        while (p + 1 < bytes.size && p - (cursor + 4) < 2048 &&
                            !(bytes[p] == 0.toByte() && bytes[p + 1] == 0.toByte())
                        ) {
                            p += 2
                        }
                        if (p + 1 < bytes.size && bytes[p] == 0.toByte() && bytes[p + 1] == 0.toByte()) {
                            cursor = p + 2
                            walkSteps++
                            continue
                        }
                    }
                    break
                }
            }
        }

        // 3. General byte-stepped framed chunk scan fallback for non-standard v2 files
        val framed = scanFramedChunkByteAligned(
            bytes = bytes,
            buffer = buffer,
            candidateStarts = listOf(maxOf(16, sigEnd - 8), 0x10)
        )
        return framed?.let { ResolvedVersionHeader(sigText, it) }
    }

    private fun scanFramedChunkByteAligned(
        bytes: ByteArray,
        buffer: ByteBuffer,
        candidateStarts: List<Int>
    ): RecordBlockLayout? {
        val scanMax = minOf(bytes.size - 16, 2048)
        for (startScanRaw in candidateStarts) {
            var pos = startScanRaw.coerceIn(16, scanMax)
            while (pos <= scanMax) {
                val payloadLen = buffer.getInt(pos)
                val chunkTag = buffer.getInt(pos + 4)
                if (chunkTag in 0..16 && payloadLen > 0 && pos + 8 + payloadLen == bytes.size) {
                    val matched = matchFramedPayload(buffer, pos, payloadLen, bytes.size)
                    if (matched != null) return matched
                }
                pos++
            }
        }
        return null
    }

    private fun matchFramedPayload(
        buffer: ByteBuffer,
        chunkHeaderOffset: Int,
        payloadLen: Int,
        fileSize: Int
    ): RecordBlockLayout? {
        if (payloadLen <= 0 || chunkHeaderOffset + 8 + payloadLen != fileSize) return null
        for (trailer in listOf(8, 0, 4)) {
            for (stride in listOf(12, 16)) {
                val span = payloadLen - trailer
                if (span >= stride && span % stride == 0) {
                    val count = span / stride
                    if (validateRecordStreamSanity(buffer, chunkHeaderOffset + 8, count, stride, strictKeyboardOrMouse = false)) {
                        return RecordBlockLayout(
                            recordsStart = chunkHeaderOffset + 8,
                            recordSize = stride,
                            trailerSize = trailer,
                            payloadBytes = payloadLen
                        )
                    }
                }
            }
        }
        return null
    }

    private fun validateRecordStreamSanity(
        buffer: ByteBuffer,
        startOffset: Int,
        count: Int,
        stride: Int,
        strictKeyboardOrMouse: Boolean
    ): Boolean {
        if (count <= 0) return false
        var keyboardOrMouseCount = 0
        var keyboardCount = 0
        for (i in 0 until count) {
            val off = startOffset + i * stride
            val type: Int
            val param1: Int
            val delayMs: Long
            if (stride == 16) {
                type = buffer.getInt(off)
                param1 = buffer.getInt(off + 4)
                delayMs = buffer.getInt(off + 12).toLong() and 0xFFFF_FFFFL
            } else {
                type = buffer.getShort(off).toInt() and 0xFFFF
                param1 = buffer.getShort(off + 2).toInt() and 0xFFFF
                delayMs = buffer.getInt(off + 8).toLong() and 0xFFFF_FFFFL
            }

            if (type !in 0..20) return false
            if (delayMs > 86_400_000L) return false
            when (type) {
                RECORD_TYPE_KEY_DOWN, RECORD_TYPE_KEY_UP -> {
                    if (param1 !in 1..0xFE) return false
                    keyboardOrMouseCount++
                    keyboardCount++
                }
                in 0..7 -> {
                    keyboardOrMouseCount++
                }
                else -> {
                    if (strictKeyboardOrMouse) return false
                }
            }
        }
        return if (strictKeyboardOrMouse) keyboardCount > 0 else keyboardOrMouseCount > 0
    }

    private fun readAsciiStringAtMeta(bytes: ByteArray, metaLen: Int): String {
        val sb = StringBuilder()
        var p = 0x1C
        val limit = minOf(bytes.size, 0x18 + metaLen)
        while (p < limit) {
            val b = bytes[p].toInt() and 0xFF
            if (b == 0) break
            if (b in 0x20..0x7E) sb.append(b.toChar())
            p++
        }
        return sb.toString()
    }

    private fun extractAsciiSignatureAndEndOffset(bytes: ByteArray): Pair<String, Int> {
        val sigPrefix = "Robot Soft"
        val asciiNeedle = sigPrefix.toByteArray(Charsets.US_ASCII)
        val asciiIdx = findSubarray(bytes, asciiNeedle, start = 12, end = minOf(bytes.size, 384))
        if (asciiIdx >= 0) {
            val sb = StringBuilder()
            var p = asciiIdx
            while (p < bytes.size && p - asciiIdx < 160) {
                val b = bytes[p].toInt() and 0xFF
                if (b == 0) {
                    p++
                    break
                }
                if (b in 0x20..0x7E) sb.append(b.toChar())
                p++
            }
            return sb.toString() to p
        }
        return extractUtf16SignatureAndEndOffset(bytes)
    }

    private fun extractUtf16SignatureAndEndOffset(bytes: ByteArray): Pair<String, Int> {
        val sigPrefix = "Robot Soft"
        val utf16Needle = sigPrefix.toByteArray(Charsets.UTF_16LE)
        val utf16Idx = findSubarray(bytes, utf16Needle, start = 12, end = minOf(bytes.size, 384))
        if (utf16Idx >= 0) {
            val sb = StringBuilder()
            var p = utf16Idx
            while (p + 1 < bytes.size && p - utf16Idx < 240) {
                val ch = ((bytes[p].toInt() and 0xFF) or ((bytes[p + 1].toInt() and 0xFF) shl 8)).toChar()
                if (ch == '\u0000') {
                    p += 2
                    break
                }
                if (ch.code in 0x20..0x7E) sb.append(ch)
                p += 2
            }
            return sb.toString() to p
        }
        val asciiNeedle = sigPrefix.toByteArray(Charsets.US_ASCII)
        val asciiIdx = findSubarray(bytes, asciiNeedle, start = 12, end = minOf(bytes.size, 384))
        if (asciiIdx >= 0) {
            val sb = StringBuilder()
            var p = asciiIdx
            while (p < bytes.size && p - asciiIdx < 160) {
                val b = bytes[p].toInt() and 0xFF
                if (b == 0) {
                    p++
                    break
                }
                if (b in 0x20..0x7E) sb.append(b.toChar())
                p++
            }
            return sb.toString() to p
        }
        return "" to 16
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
