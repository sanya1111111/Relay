package com.example.util

import java.text.BreakIterator
import java.util.Locale

/**
 * Jumbo emoji classification using grapheme cluster boundaries so ZWJ sequences,
 * skin tone modifiers, and flag pairs each count as exactly one emoji.
 *
 * Rule: 1 to 5 emojis (and no non-emoji text) render jumbo;
 * more than 5 emojis or mixed text render as normal chat text.
 */
object EmojiUtils {

    data class EmojiAnalysis(
        val isJumbo: Boolean,
        val count: Int,
    )

    fun analyze(raw: String): EmojiAnalysis {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return EmojiAnalysis(isJumbo = false, count = 0)

        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(trimmed)

        var emojiCount = 0
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            val cluster = trimmed.substring(start, end)
            if (cluster.isNotBlank()) {
                if (!isEmojiCluster(cluster)) {
                    return EmojiAnalysis(isJumbo = false, count = 0)
                }
                emojiCount++
            }
            start = end
            end = iterator.next()
        }

        val isJumbo = emojiCount in 1..5
        return EmojiAnalysis(isJumbo = isJumbo, count = emojiCount)
    }

    private fun isEmojiCluster(cluster: String): Boolean {
        var i = 0
        var hasEmojiBase = false
        while (i < cluster.length) {
            val cp = cluster.codePointAt(i)
            val charCount = Character.charCount(cp)
            when {
                cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 -> Unit
                cp in 0x1F3FB..0x1F3FF -> Unit // skin tone modifiers
                cp in 0x1F1E6..0x1F1FF -> hasEmojiBase = true // regional indicators
                cp in 0x1F300..0x1FAFF -> hasEmojiBase = true // main emoji blocks
                cp in 0x2600..0x27BF -> hasEmojiBase = true   // misc symbols & dingbats
                cp in 0x2300..0x23FF -> hasEmojiBase = true   // technical symbols (watches, hourglass)
                cp in 0x2B00..0x2BFF -> hasEmojiBase = true   // arrows/stars/hearts
                cp == 0x00A9 || cp == 0x00AE || cp == 0x2122 -> hasEmojiBase = true
                cp == 0x203C || cp == 0x2049 || cp == 0x3030 || cp == 0x303D -> hasEmojiBase = true
                cp in 0x24C2..0x24FF || cp == 0x3297 || cp == 0x3299 -> hasEmojiBase = true
                else -> return false
            }
            i += charCount
        }
        return hasEmojiBase
    }
}
