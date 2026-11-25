package com.example.engine

import com.example.data.db.MacroRepository
import com.example.data.model.MacroRecording
import com.example.data.model.RsmkExportFile
import com.example.data.model.WindowsKeyboardLayout
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipInputStream

sealed interface ImportFileOutcome {
    data class AndroidRecordingImported(val recording: MacroRecording) : ImportFileOutcome

    data class WindowsBinaryImported(
        val recording: MacroRecording,
        val report: WindowsRsmkParseReport,
        val rawBinaryBytes: ByteArray = ByteArray(0)
    ) : ImportFileOutcome

    data class WindowsNativeRsmkDetected(
        val fileName: String,
        val byteSize: Int,
        val hexHeader: String,
        val fullHexDump: String,
        val printableSample: String,
        val structuralHint: String
    ) : ImportFileOutcome

    data class UnrecognizedFormat(val fileName: String, val reason: String) : ImportFileOutcome
}

object RsmkCompatibilityAnalyzer {

    private const val MAX_ZIP_ENTRY_BYTES = 20 * 1024 * 1024
    private const val MAX_CONTAINER_DEPTH = 3

    private val moshi: Moshi by lazy {
        Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }
    private val exportAdapter by lazy { moshi.adapter(RsmkExportFile::class.java) }
    private val recordingAdapter by lazy { moshi.adapter(MacroRecording::class.java) }

    fun inspectAndParse(
        bytes: ByteArray,
        fileName: String,
        directoryLabel: String,
        repository: MacroRepository? = null,
        keyboardLayout: WindowsKeyboardLayout = WindowsKeyboardLayout.AUTO_DETECT
    ): ImportFileOutcome {
        return inspectAndParseInternal(
            bytes = bytes,
            fileName = fileName,
            directoryLabel = directoryLabel,
            sourceContainer = null,
            depth = 0,
            keyboardLayout = keyboardLayout,
            jsonImporter = { rawJson, fallbackName, dir ->
                repository?.importFromJson(rawJson, fallbackName, dir)
                    ?: importFromJsonStandalone(rawJson, fallbackName, dir)
            }
        )
    }

    private fun inspectAndParseInternal(
        bytes: ByteArray,
        fileName: String,
        directoryLabel: String,
        sourceContainer: String?,
        depth: Int,
        keyboardLayout: WindowsKeyboardLayout,
        jsonImporter: (String, String, String) -> MacroRecording?
    ): ImportFileOutcome {
        if (bytes.isEmpty()) {
            return ImportFileOutcome.UnrecognizedFormat(fileName, "File is empty (0 bytes).")
        }
        if (depth > MAX_CONTAINER_DEPTH) {
            return ImportFileOutcome.UnrecognizedFormat(
                fileName,
                "Exceeded maximum nested container depth ($MAX_CONTAINER_DEPTH)."
            )
        }

        // 1. Direct Windows Binary .rsmk ("RSMK" magic header)
        if (WindowsRsmkBinaryParser.isRsmkBinaryMagic(bytes)) {
            return when (
                val parsed = WindowsRsmkBinaryParser.parse(
                    bytes = bytes,
                    fileName = fileName,
                    directoryLabel = directoryLabel,
                    sourceContainer = sourceContainer,
                    keyboardLayout = keyboardLayout
                )
            ) {
                is WindowsRsmkParseResult.Success -> {
                    ImportFileOutcome.WindowsBinaryImported(
                        recording = parsed.recording,
                        report = parsed.report,
                        rawBinaryBytes = bytes
                    )
                }
                is WindowsRsmkParseResult.InvalidOrUnsupported -> {
                    ImportFileOutcome.UnrecognizedFormat(fileName, parsed.reason)
                }
            }
        }

        // 2. ZIP container containing .rsmk / .json / .txt / .hex (read-only extraction in memory)
        if (isZipHeader(bytes) || fileName.endsWith(".zip", ignoreCase = true)) {
            return inspectZipContainer(
                zipBytes = bytes,
                zipFileName = fileName,
                directoryLabel = directoryLabel,
                parentContainer = sourceContainer,
                depth = depth,
                keyboardLayout = keyboardLayout,
                jsonImporter = jsonImporter
            )
        }

        val fallbackName = fileName.substringBeforeLast('.').ifBlank { "Imported Macro" }
        val textCandidate = runCatching {
            bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        }.getOrNull()

        // 3. Android JSON recording (.rsmk JSON or .json)
        if (textCandidate != null && (textCandidate.startsWith("{") || textCandidate.startsWith("["))) {
            val parsed = jsonImporter(textCandidate, fallbackName, directoryLabel)
            if (parsed != null) {
                return ImportFileOutcome.AndroidRecordingImported(parsed)
            }
        }

        // 4. Text-encoded Base64 container (e.g. RSMK_as_Base64.txt) or HEX dump (.hex / .txt)
        if (textCandidate != null && !looksLikeBinaryStream(bytes)) {
            tryExtractBase64Payload(textCandidate, fileName)?.let { (decodedBytes, innerName) ->
                val containerLabel = listOfNotNull(sourceContainer, "Base64: $fileName").joinToString(" -> ")
                return inspectAndParseInternal(
                    bytes = decodedBytes,
                    fileName = innerName,
                    directoryLabel = directoryLabel,
                    sourceContainer = containerLabel,
                    depth = depth + 1,
                    keyboardLayout = keyboardLayout,
                    jsonImporter = jsonImporter
                )
            }

            tryParseHexTextDump(textCandidate)?.let { hexBytes ->
                val innerName = if (fileName.endsWith(".hex", ignoreCase = true) || fileName.endsWith(".txt", ignoreCase = true)) {
                    "${fileName.substringBeforeLast('.')}.rsmk"
                } else {
                    fileName
                }
                val containerLabel = listOfNotNull(sourceContainer, "HEX: $fileName").joinToString(" -> ")
                return inspectAndParseInternal(
                    bytes = hexBytes,
                    fileName = innerName,
                    directoryLabel = directoryLabel,
                    sourceContainer = containerLabel,
                    depth = depth + 1,
                    keyboardLayout = keyboardLayout,
                    jsonImporter = jsonImporter
                )
            }
        }

        // 5. Fallback read-only binary inspection without guessing
        val hasBinaryBytes = looksLikeBinaryStream(bytes)
        val hexHeader = bytes.take(32).joinToString(" ") { b ->
            "%02X".format(b.toInt() and 0xFF)
        }
        val fullHexDump = bytes.take(2048)
            .chunked(16)
            .mapIndexed { rowIdx, chunk ->
                val offset = "%04X".format(rowIdx * 16)
                val hexCols = chunk.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                val ascii = chunk.map {
                    val ch = (it.toInt() and 0xFF).toChar()
                    if (ch in ' '..'~') ch else '.'
                }.joinToString("")
                "$offset: ${hexCols.padEnd(47)} | $ascii"
            }
            .joinToString("\n")

        val printableSample = bytes.take(96).map { b ->
            val ch = (b.toInt() and 0xFF).toChar()
            if (ch in ' '..'~') ch else '.'
        }.joinToString("")

        val structuralHint = detectStructuralHint(bytes)

        return if (fileName.endsWith(".rsmk", ignoreCase = true) || hasBinaryBytes) {
            ImportFileOutcome.WindowsNativeRsmkDetected(
                fileName = fileName,
                byteSize = bytes.size,
                hexHeader = hexHeader,
                fullHexDump = fullHexDump,
                printableSample = printableSample,
                structuralHint = structuralHint
            )
        } else {
            ImportFileOutcome.UnrecognizedFormat(
                fileName = fileName,
                reason = "Unsupported file format: not a valid Windows binary .rsmk, Android JSON, ZIP archive, Base64 .txt, or HEX dump."
            )
        }
    }

    private fun inspectZipContainer(
        zipBytes: ByteArray,
        zipFileName: String,
        directoryLabel: String,
        parentContainer: String?,
        depth: Int,
        keyboardLayout: WindowsKeyboardLayout,
        jsonImporter: (String, String, String) -> MacroRecording?
    ): ImportFileOutcome {
        data class ZipCandidate(val entryName: String, val data: ByteArray, val priority: Int)

        val candidates = mutableListOf<ZipCandidate>()
        val zipError = runCatching {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val entryName = entry.name ?: ""
                    if (entry.isDirectory || entryName.startsWith("__MACOSX/", ignoreCase = true)) {
                        zis.closeEntry()
                        continue
                    }
                    val simpleName = entryName.substringAfterLast('/')
                    if (simpleName.startsWith(".")) {
                        zis.closeEntry()
                        continue
                    }
                    val priority = when {
                        simpleName.endsWith(".rsmk", ignoreCase = true) -> 0
                        simpleName.endsWith(".json", ignoreCase = true) -> 1
                        simpleName.endsWith(".hex", ignoreCase = true) -> 2
                        simpleName.endsWith(".txt", ignoreCase = true) -> 3
                        else -> 4
                    }
                    if (priority <= 3) {
                        val buffer = ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = zis.read(chunk)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_ZIP_ENTRY_BYTES) {
                                error("ZIP entry '$simpleName' exceeds ${MAX_ZIP_ENTRY_BYTES / (1024 * 1024)} MB safety limit.")
                            }
                            buffer.write(chunk, 0, read)
                        }
                        candidates.add(ZipCandidate(simpleName, buffer.toByteArray(), priority))
                    }
                    zis.closeEntry()
                }
            }
        }.exceptionOrNull()

        if (zipError != null) {
            return ImportFileOutcome.UnrecognizedFormat(
                fileName = zipFileName,
                reason = "Failed to extract ZIP archive '$zipFileName': ${zipError.message ?: "corrupt or encrypted ZIP"}."
            )
        }

        if (candidates.isEmpty()) {
            return ImportFileOutcome.UnrecognizedFormat(
                fileName = zipFileName,
                reason = "ZIP archive '$zipFileName' contains no .rsmk, .json, .hex, or .txt recording files."
            )
        }

        val sorted = candidates.sortedBy { it.priority }
        val containerLabel = listOfNotNull(parentContainer, "ZIP: $zipFileName").joinToString(" -> ")
        var lastFailure: ImportFileOutcome? = null

        for (candidate in sorted) {
            val outcome = inspectAndParseInternal(
                bytes = candidate.data,
                fileName = candidate.entryName,
                directoryLabel = directoryLabel,
                sourceContainer = containerLabel,
                depth = depth + 1,
                keyboardLayout = keyboardLayout,
                jsonImporter = jsonImporter
            )
            when (outcome) {
                is ImportFileOutcome.WindowsBinaryImported,
                is ImportFileOutcome.AndroidRecordingImported -> return outcome
                else -> lastFailure = outcome
            }
        }

        return lastFailure ?: ImportFileOutcome.UnrecognizedFormat(
            fileName = zipFileName,
            reason = "No supported recording found inside ZIP archive '$zipFileName'."
        )
    }

    /**
     * Extracts all Base64-encoded RSMK payloads from labeled text exports:
     * supports both `BEGIN RSMK BASE64` / `END RSMK BASE64` and `Base64 begins:` / `Base64 ends:`,
     * as well as raw single-payload Base64 text files.
     */
    fun extractAllBase64Sections(text: String, defaultFileName: String): List<Pair<ByteArray, String>> {
        val results = mutableListOf<Pair<ByteArray, String>>()
        val sectionRegex = Regex(
            pattern = """(?:BEGIN RSMK BASE64|Base64 begins:)([\s\S]*?)(?:END RSMK BASE64|Base64 ends:)"""
        )
        val filenameRegex = Regex("""Original filename:\s*(.+?)(?=\s+Original size:|\s+Original byte|\r?\n|$)""")

        var lastSectionEnd = 0
        for (match in sectionRegex.findAll(text)) {
            val headerLookback = text.substring(lastSectionEnd, match.range.first)
            val matchedName = filenameRegex.findAll(headerLookback).lastOrNull()
                ?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "${defaultFileName.substringBeforeLast('.')}.rsmk"

            val body = match.groupValues[1]
            val cleanB64 = body.filter {
                it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '='
            }
            val decoded = decodeBase64Strict(cleanB64)
            if (decoded != null && decoded.isNotEmpty()) {
                results.add(decoded to matchedName)
            }
            lastSectionEnd = match.range.last + 1
        }
        if (results.isNotEmpty()) return results

        val originalNameMatch = filenameRegex.find(text)
        val innerName = originalNameMatch?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "${defaultFileName.substringBeforeLast('.')}.rsmk"

        // Plain Base64 fallback: accept only when non-whitespace chars are pure Base64 and decode cleanly
        // into RSMK binary, ZIP, or JSON.
        val stripped = text.filterNot { it.isWhitespace() }
        if (stripped.length >= 16 && stripped.length % 4 == 0 &&
            stripped.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }
        ) {
            val decoded = decodeBase64Strict(stripped) ?: return emptyList()
            val looksValidPayload = WindowsRsmkBinaryParser.isRsmkBinaryMagic(decoded) ||
                isZipHeader(decoded) ||
                decoded.firstOrNull()?.toInt()?.toChar() in listOf('{', '[')
            if (looksValidPayload) {
                results.add(decoded to innerName)
            }
        }
        return results
    }

    private fun tryExtractBase64Payload(text: String, defaultFileName: String): Pair<ByteArray, String>? {
        return extractAllBase64Sections(text, defaultFileName).firstOrNull()
    }

    /**
     * Parses raw space/newline/comma-separated HEX text dumps OR formatted offset dumps (`0000: 52 53 4D 4B ... | RSMK`).
     */
    fun tryParseHexTextDump(text: String): ByteArray? {
        val lines = text.lines()
        val byteList = ArrayList<Int>(1024)

        for (rawLine in lines) {
            var line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue
            // Skip metadata headers such as File:, Size:, Hint:
            if (line.startsWith("File:", ignoreCase = true) ||
                line.startsWith("Size:", ignoreCase = true) ||
                line.startsWith("Hint:", ignoreCase = true) ||
                line.startsWith("Original", ignoreCase = true)
            ) {
                continue
            }

            // Strip offset prefix like "0000:" or "000000A0:"
            val colonIdx = line.indexOf(':')
            if (colonIdx in 2..12 && line.substring(0, colonIdx).all { isHexDigit(it) }) {
                line = line.substring(colonIdx + 1)
            }
            // Strip ASCII gutter like "| RSMK...."
            val pipeIdx = line.indexOf('|')
            if (pipeIdx >= 0) {
                line = line.substring(0, pipeIdx)
            }

            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            // Support either spaced pairs ("52 53 4D 4B") or continuous hex strings ("52534D4B")
            val tokens = trimmed.split(Regex("""[\s,;]+""")).filter { it.isNotEmpty() }
            for (tokRaw in tokens) {
                val tok = if (tokRaw.startsWith("0x", ignoreCase = true)) tokRaw.substring(2) else tokRaw
                if (tok.isEmpty() || tok.length % 2 != 0 || !tok.all { isHexDigit(it) }) {
                    return null
                }
                var idx = 0
                while (idx < tok.length) {
                    val value = tok.substring(idx, idx + 2).toInt(16)
                    byteList.add(value)
                    idx += 2
                }
            }
        }

        if (byteList.size < 8) return null
        return ByteArray(byteList.size) { i -> byteList[i].toByte() }
    }

    /**
     * Portable RFC-4648 Base64 decoder (works on Android API 24+ and pure JVM unit tests).
     */
    fun decodeBase64Strict(input: String): ByteArray? {
        if (input.isEmpty() || input.length % 4 != 0) return null
        val out = ByteArrayOutputStream((input.length * 3) / 4)
        var i = 0
        while (i < input.length) {
            val c0 = base64CharValue(input[i])
            val c1 = base64CharValue(input[i + 1])
            val ch2 = input[i + 2]
            val ch3 = input[i + 3]
            if (c0 < 0 || c1 < 0) return null

            val pad2 = ch2 == '='
            val pad3 = ch3 == '='
            if (pad2 && !pad3) return null

            val c2 = if (pad2) 0 else base64CharValue(ch2)
            val c3 = if (pad3) 0 else base64CharValue(ch3)
            if (c2 < 0 || c3 < 0) return null

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out.write((triple ushr 16) and 0xFF)
            if (!pad2) out.write((triple ushr 8) and 0xFF)
            if (!pad3) out.write(triple and 0xFF)

            i += 4
        }
        return out.toByteArray()
    }

    private fun base64CharValue(ch: Char): Int {
        return when (ch) {
            in 'A'..'Z' -> ch - 'A'
            in 'a'..'z' -> (ch - 'a') + 26
            in '0'..'9' -> (ch - '0') + 52
            '+' -> 62
            '/' -> 63
            else -> -1
        }
    }

    private fun isHexDigit(ch: Char): Boolean {
        return ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'
    }

    private fun isZipHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
                (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()))
    }

    private fun looksLikeBinaryStream(bytes: ByteArray): Boolean {
        return bytes.take(64).any { b ->
            val u = b.toInt() and 0xFF
            u < 0x09 || (u in 0x0E..0x1F)
        }
    }

    private fun importFromJsonStandalone(
        rawJson: String,
        fallbackName: String,
        directoryLabel: String
    ): MacroRecording? {
        return runCatching {
            val parsed = exportAdapter.fromJson(rawJson)?.recording
            if (parsed != null) {
                val cleanName = parsed.name.ifBlank { fallbackName }
                parsed.copy(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    locationPath = "$directoryLabel/$cleanName.rsmk",
                    updatedAt = System.currentTimeMillis()
                )
            } else null
        }.getOrNull() ?: runCatching {
            recordingAdapter.fromJson(rawJson)?.let { rec ->
                val cleanName = rec.name.ifBlank { fallbackName }
                rec.copy(
                    id = UUID.randomUUID().toString(),
                    name = cleanName,
                    locationPath = "$directoryLabel/$cleanName.rsmk",
                    updatedAt = System.currentTimeMillis()
                )
            }
        }.getOrNull()
    }

    private fun detectStructuralHint(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return "ZIP / PK container header detected (50 4B)"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return "UTF-16 LE BOM detected (FF FE)"
        }
        if (bytes.size >= 4 && bytes.slice(0..3).all { it in 0x20..0x7E }) {
            val sig = bytes.take(8).map { (it.toInt() and 0xFF).toChar() }.joinToString("")
            return "ASCII header signature: \"$sig\""
        }
        return "Binary container (${bytes.size} bytes total)"
    }
}
