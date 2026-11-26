package com.example.engine

import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import java.text.BreakIterator
import java.util.Locale

/**
 * Unicode Grapheme Cluster segmentation adapted from Arabic SwiftKey Auto Typer.
 *
 * - Never performs word batching or repeated-character collapsing: every Grapheme Cluster
 *   remains an independent typing unit.
 * - Keeps Arabic letters + combining tashkeel/diacritics, Arabic ligatures (e.g. "لا"),
 *   surrogate-pair emojis, ZWJ sequences, and RTL/LTR characters intact without UTF-16 splitting.
 */
object GraphemeClusterer {

    fun splitIntoGraphemes(text: String, locale: Locale = Locale.getDefault()): List<String> {
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getCharacterInstance(locale)
        iterator.setText(text)
        val result = ArrayList<String>(text.length)
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            result.add(text.substring(start, end))
            start = end
            end = iterator.next()
        }
        return result
    }

    /**
     * Normalizes a command stream so that:
     * 1. Non-text commands (SPECIAL_KEY, SHORTCUT, DELAY) remain untouched with exact modifiers & timing.
     * 2. Multi-grapheme TEXT_CHAR commands expand into 1 independent TEXT_CHAR command per grapheme.
     * 3. Adjacent TEXT_CHAR commands that are split UTF-16 surrogate halves or combining diacritics/ZWJ
     *    attached to the preceding grapheme are coalesced strictly within that single Grapheme Cluster
     *    (two separate letters—even identical repeated letters—are NEVER merged).
     */
    fun normalizeCommandsToGraphemes(
        commands: List<KeyboardCommand>,
        locale: Locale = Locale.getDefault()
    ): List<KeyboardCommand> {
        if (commands.isEmpty()) return emptyList()
        val out = ArrayList<KeyboardCommand>(commands.size)
        var i = 0
        val n = commands.size

        while (i < n) {
            val cmd = commands[i]
            if (cmd.type != KeyActionType.TEXT_CHAR || cmd.modifiers != 0 || cmd.textValue.isEmpty()) {
                out.add(cmd)
                i++
                continue
            }

            // Collect contiguous TEXT_CHAR run only when subsequent TEXT_CHAR items are combining
            // attachments (surrogate low half, diacritic/tashkeel, variation selector, ZWJ join).
            val firstText = cmd.textValue
            var j = i + 1
            var combinedBuf: StringBuilder? = null

            while (j < n) {
                val next = commands[j]
                if (next.type != KeyActionType.TEXT_CHAR || next.modifiers != 0 || next.textValue.isEmpty()) {
                    break
                }
                val prevText: CharSequence = combinedBuf ?: firstText
                val nextFirstChar = next.textValue[0]
                val shouldAttach = isGraphemeContinuation(prevText, nextFirstChar)
                if (!shouldAttach) break

                if (combinedBuf == null) {
                    combinedBuf = StringBuilder(firstText)
                }
                combinedBuf.append(next.textValue)
                j++
            }

            val segmentText = combinedBuf?.toString() ?: firstText
            val graphemes = splitIntoGraphemes(segmentText, locale)
            if (graphemes.size <= 1) {
                val single = graphemes.firstOrNull() ?: segmentText
                out.add(
                    if (single == cmd.textValue) cmd
                    else cmd.copy(textValue = single, keyLabel = single)
                )
            } else {
                // Multi-grapheme TEXT_CHAR payload -> emit 1 command per Grapheme Cluster independently.
                val firstDelay = cmd.delayBeforeMs
                var runningTs = cmd.timestampMs - firstDelay.coerceAtLeast(0L)
                for (gIdx in graphemes.indices) {
                    val g = graphemes[gIdx]
                    val d = if (gIdx == 0) firstDelay else 0L
                    runningTs += d.coerceAtLeast(0L)
                    out.add(
                        cmd.copy(
                            id = if (gIdx == 0) cmd.id else "${cmd.id}_g$gIdx",
                            textValue = g,
                            keyLabel = g,
                            delayBeforeMs = d,
                            timestampMs = runningTs
                        )
                    )
                }
            }
            i = j
        }
        return out
    }

    private fun isGraphemeContinuation(prevText: CharSequence, nextChar: Char): Boolean {
        val len = prevText.length
        if (len == 0) return false
        val prevChar = prevText[len - 1]
        if (prevChar.isHighSurrogate() && nextChar.isLowSurrogate()) return true
        if (prevChar == '\u200D' || nextChar == '\u200D') return true
        // Regional Indicator flag pairs (e.g. 🇾 + 🇪 -> 🇾🇪): pair only odd trailing count
        if (nextChar == '\uD83C' && len >= 2 && prevText[len - 2] == '\uD83C' && prevChar in '\uDDE6'..'\uDDFF') {
            var riCount = 0
            var k = len
            while (k >= 2) {
                val cp = Character.codePointBefore(prevText, k)
                if (cp in 0x1F1E6..0x1F1FF) {
                    riCount++
                    k -= Character.charCount(cp)
                } else {
                    break
                }
            }
            if (riCount % 2 == 1) return true
        }
        val type = Character.getType(nextChar)
        if (type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
        ) {
            return true
        }
        // Unicode Variation Selectors (FE00..FE0F)
        val code = nextChar.code
        return code in 0xFE00..0xFE0F
    }
}
