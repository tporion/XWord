package com.xword.app.util

/**
 * Pure-Kotlin text sanitizer shared across capture, storage, display, and TTS synthesis.
 *
 * Ensures saved tweet sentences are clean readable text without emoji spam, pictographs,
 * decorative symbols, or raw tracking URLs, and ensures TTS never reads emoji names
 * (such as "eyes, eyes, eyes") or raw punctuation noise aloud.
 */
object TextSanitizer {

    private val URL_REGEX = Regex("(?i)\\b(?:https?://|www\\.|t\\.co/)\\S+")
    private val EXCESS_DOTS_REGEX = Regex("\\.{4,}|…{2,}")
    private val EXCESS_EXCL_REGEX = Regex("!{2,}")
    private val EXCESS_QUEST_REGEX = Regex("\\?{2,}")
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\u00A0\\u2000-\\u200B\\u3000]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")
    private val TRAILING_LINE_SPACES = Regex("[ \\t]+\\n")
    private val LEADING_LINE_SPACES = Regex("\\n[ \\t]+")

    /**
     * Cleans a captured tweet sentence for clean display & storage:
     * - Removes emojis, pictographs, dingbats, flags, skin-tone modifiers, ZWJ & variation selectors
     * - Removes raw URLs (`https://...`, `t.co/...`)
     * - Normalizes excessive repeated punctuation (`.....` -> `...`, `!!!!` -> `!`)
     * - Preserves clean English/Chinese text, standard punctuation, apostrophes, hyphens, and paragraph breaks
     * - Enforces a safe upper character bound ([maxLength])
     */
    fun cleanSentence(raw: String, maxLength: Int = 600): String {
        if (raw.isBlank()) return ""
        val withoutUrls = URL_REGEX.replace(raw, " ")
        val stripped = stripEmojisAndDecorativeSymbols(withoutUrls)
        val normalized = stripped
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(EXCESS_DOTS_REGEX, "...")
            .replace(EXCESS_EXCL_REGEX, "!")
            .replace(EXCESS_QUEST_REGEX, "?")
            .replace(MULTI_SPACE_REGEX, " ")
            .replace(TRAILING_LINE_SPACES, "\n")
            .replace(LEADING_LINE_SPACES, "\n")
            .replace(MULTI_NEWLINE_REGEX, "\n\n")
            .trim()
            // Remove orphan leading decorative punctuation left behind after stripping emojis
            .trimStart('•', '·', '▪', '▫', '—', '–', '|', '/', '\\', '~', '*', '>', ' ')
            .trim()

        return if (normalized.length > maxLength) {
            normalized.take(maxLength).trimEnd()
        } else {
            normalized
        }
    }

    /**
     * Produces ultra-clean spoken English text for Edge Neural TTS & system offline TTS.
     * Guarantees emojis, URLs, hashtags `#`, markdown tokens, and repeated punctuation
     * are never vocalized awkwardly.
     */
    fun cleanForSpeech(raw: String, maxLength: Int = 500): String {
        val base = cleanSentence(raw, maxLength = maxLength + 100)
        if (base.isEmpty()) return ""
        return base
            .replace('\n', ' ')
            // Strip leading '#' on hashtags while keeping the English word (e.g. "#OpenAI" -> "OpenAI")
            .replace(Regex("#(?=[A-Za-z0-9])"), "")
            // Strip standalone markdown / decorative symbols that TTS might read aloud
            .replace(Regex("[*_~`|<>\\[\\]{}]"), " ")
            // Replace ellipsis with a gentle natural pause
            .replace("...", ", ")
            .replace("…", ", ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .trimEnd(',')
            .trim()
            .take(maxLength)
            .trim()
    }

    private fun stripEmojisAndDecorativeSymbols(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        val len = input.length
        while (i < len) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (isEmojiOrDecorativeSymbol(cp)) {
                // Insert a space boundary so adjacent words don't glue together
                if (sb.isNotEmpty() && sb[sb.length - 1] != ' ' && sb[sb.length - 1] != '\n') {
                    sb.append(' ')
                }
            } else if (cp == '\n'.code || cp == '\t'.code || cp >= 0x20) {
                sb.appendCodePoint(cp)
            }
            i += charCount
        }
        return sb.toString()
    }

    private fun isEmojiOrDecorativeSymbol(cp: Int): Boolean {
        // Zero-width joiners, variation selectors, keycap combining mark, tag chars
        if (cp == 0x200D || cp == 0xFE0E || cp == 0xFE0F || cp == 0x20E3 || cp == 0xFEFF) return true
        if (cp in 0xE0020..0xE007F) return true

        // Supplementary-plane emoji & pictograph blocks (U+1F000..U+1FAFF, etc.)
        if (cp in 0x1F000..0x1FAFF) return true
        if (cp in 0x1F1E6..0x1F1FF) return true // Regional indicator flags
        if (cp in 0x1F3FB..0x1F3FF) return true // Emoji skin-tone modifiers

        // BMP emoji, dingbats, arrows, geometric shapes, miscellaneous symbols
        if (cp in 0x2190..0x21FF) return true // Arrows
        if (cp in 0x2300..0x23FF) return true // Misc Technical (watch, hourglass, etc.)
        if (cp in 0x2500..0x25FF) return true // Box drawing, block elements, geometric shapes
        if (cp in 0x2600..0x27BF) return true // Misc Symbols & Dingbats (☀, ✅, ✨, ❄, etc.)
        if (cp in 0x2900..0x297F) return true // Supplemental arrows
        if (cp in 0x2B00..0x2BFF) return true // Misc Symbols and Arrows (⭐, ⬆, etc.)
        if (cp == 0x00A9 || cp == 0x00AE || cp == 0x2122) return true // © ® ™
        if (cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299) return true

        // Any remaining Unicode "Other Symbol" (So) outside CJK/text punctuation
        val type = Character.getType(cp)
        if (type == Character.OTHER_SYMBOL.toInt()) {
            // Keep currency / math / CJK radicals only if needed; strip pictographic So symbols
            return true
        }
        return false
    }
}
