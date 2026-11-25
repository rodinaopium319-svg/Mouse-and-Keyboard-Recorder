package com.example.engine

import com.example.data.db.MacroRepository
import com.example.data.model.MacroRecording

sealed interface ImportFileOutcome {
    data class AndroidRecordingImported(val recording: MacroRecording) : ImportFileOutcome
    data class WindowsNativeRsmkDetected(
        val fileName: String,
        val byteSize: Int,
        val hexHeader: String,
        val printableSample: String
    ) : ImportFileOutcome
    data class UnrecognizedFormat(val fileName: String, val reason: String) : ImportFileOutcome
}

object RsmkCompatibilityAnalyzer {

    fun inspectAndParse(
        bytes: ByteArray,
        fileName: String,
        directoryLabel: String,
        repository: MacroRepository
    ): ImportFileOutcome {
        if (bytes.isEmpty()) {
            return ImportFileOutcome.UnrecognizedFormat(fileName, "File is empty (0 bytes).")
        }

        val fallbackName = fileName.substringBeforeLast('.').ifBlank { "Imported Macro" }
        val textCandidate = runCatching { bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n') }.getOrNull()

        if (textCandidate != null && (textCandidate.startsWith("{") || textCandidate.startsWith("["))) {
            val parsed = repository.importFromJson(textCandidate, fallbackName, directoryLabel)
            if (parsed != null) {
                return ImportFileOutcome.AndroidRecordingImported(parsed)
            }
        }

        val hasBinaryBytes = bytes.take(64).any { b ->
            val u = b.toInt() and 0xFF
            u < 0x09 || (u in 0x0E..0x1F)
        }
        val hexHeader = bytes.take(32).joinToString(" ") { b ->
            "%02X".format(b.toInt() and 0xFF)
        }
        val printableSample = bytes.take(96).map { b ->
            val ch = (b.toInt() and 0xFF).toChar()
            if (ch in ' '..'~') ch else '.'
        }.joinToString("")

        return if (fileName.endsWith(".rsmk", ignoreCase = true) || hasBinaryBytes) {
            ImportFileOutcome.WindowsNativeRsmkDetected(
                fileName = fileName,
                byteSize = bytes.size,
                hexHeader = hexHeader,
                printableSample = printableSample
            )
        } else {
            ImportFileOutcome.UnrecognizedFormat(
                fileName = fileName,
                reason = "Not valid Android JSON macro format or Windows .rsmk file."
            )
        }
    }
}
