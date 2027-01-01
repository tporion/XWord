package com.xword.app.util

import java.text.Normalizer

enum class LookupRejectReason(val userMessage: String) {
    EMPTY("未选中有效英文单词"),
    NON_ENGLISH("暂仅支持英语查词"),
    NO_ENGLISH_LETTERS("未选中有效英文单词"),
    UNSUPPORTED_TOKEN("不支持查询链接、@用户或标签"),
    TOO_LONG("选中的是长句，请划取单词或短语")
}

data class LookupQueryValidation(
    val cleanedWord: String,
    val rejectReason: LookupRejectReason? = null
) {
    val isValid: Boolean
        get() = rejectReason == null && cleanedWord.isNotEmpty()
}

/**
 * Pure-Kotlin text sanitizer shared across capture, storage, display, and TTS synthesis.
 *
 * Ensures saved tweet sentences are clean readable text without emoji spam, pictographs,
 * decorative symbols, or raw tracking URLs, and ensures TTS never reads emoji names
 * (such as "eyes, eyes, eyes") or raw punctuation noise aloud.
 */
object TextSanitizer {

    private val URL_REGEX = Regex("(?i)\\b(?:https?://|www\\.|t\\.co/)\\S+")
    private val EMAIL_REGEX = Regex("(?i)^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private val BARE_DOMAIN_REGEX = Regex("(?i)^(?:[a-z0-9-]+\\.)+(?:com|org|net|io|co|ai|gov|edu|cn|jp|uk|de|app|dev|xyz|me|tv|gg|info|biz)(?:/\\S*)?$")
    private val HASHTAG_OR_HANDLE_REGEX = Regex("^[@#]\\S+$")
    private val LEADING_QUERY_PUNCT_REGEX = Regex("^[\\p{Punct}\\s“”‘’「」『』【】（）《》〈〉，。！？、；：…—–·•]+")
    private val TRAILING_QUERY_PUNCT_REGEX = Regex("[\\p{Punct}\\s“”‘’「」『』【】（）《》〈〉，。！？、；：…—–·•]+$")
    private val SENTENCE_BREAK_IN_QUERY_REGEX = Regex("[!?]\\s+")
    private val EXCESS_DOTS_REGEX = Regex("\\.{4,}|…{2,}")
    private val EXCESS_EXCL_REGEX = Regex("!{2,}")
    private val EXCESS_QUEST_REGEX = Regex("\\?{2,}")
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\u00A0\\u2000-\\u200B\\u3000]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")
    private val TRAILING_LINE_SPACES = Regex("[ \\t]+\\n")
    private val LEADING_LINE_SPACES = Regex("\\n[ \\t]+")
    private val ENGLISH_WORD_REGEX = Regex("[A-Za-z]{2,}")

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs", "etc",
        "e.g", "i.e", "u.s", "u.k", "inc", "ltd", "no", "fig", "a.m", "p.m"
    )

    private val INLINE_CHROME_MARKERS = listOf(
        "次浏览", "views", "翻译自", "隐藏翻译", "显示更多", "show more",
        "查看原文", "show original", "translated from", "hide translation",
        "阅读更多", "read more"
    )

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
     * Guarantees bilingual CJK translation lines, emojis, URLs, hashtags `#`, markdown tokens,
     * and repeated punctuation are never vocalized awkwardly.
     */
    fun cleanForSpeech(raw: String, maxLength: Int = 500): String {
        val withoutBilingualCjk = stripBilingualCjkLines(raw)
        val base = cleanSentence(withoutBilingualCjk, maxLength = maxLength + 100)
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

    fun isCjkChar(cp: Int): Boolean {
        return cp in 0x4E00..0x9FFF ||
            cp in 0x3400..0x4DBF ||
            cp in 0xF900..0xFAFF ||
            cp in 0x3040..0x30FF ||
            cp in 0xAC00..0xD7AF
    }

    fun countCjk(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isCjkChar(cp)) count++
            i += Character.charCount(cp)
        }
        return count
    }

    fun countLatin(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp in 'A'.code..'Z'.code || cp in 'a'.code..'z'.code) count++
            i += Character.charCount(cp)
        }
        return count
    }

    fun isSupportedLatinLetter(cp: Int): Boolean {
        return cp in 'A'.code..'Z'.code ||
            cp in 'a'.code..'z'.code ||
            cp in 0x00C0..0x00D6 ||
            cp in 0x00D8..0x00F6 ||
            cp in 0x00F8..0x024F
    }

    fun countSupportedLatin(text: String): Int {
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isSupportedLatinLetter(cp)) count++
            i += Character.charCount(cp)
        }
        return count
    }

    /**
     * Strict Option-A English lookup validator shared across XWordHook, LookupPopupActivity,
     * and UnifiedSearchSubPage. Rejects CJK/Japanese/Korean/other non-Latin selections,
     * URLs/emails/@handles/#hashtags, pure numbers/symbols/emojis, and dragged full sentences.
     */
    fun validateEnglishLookupQuery(raw: String): LookupQueryValidation {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return LookupQueryValidation("", LookupRejectReason.EMPTY)
        }

        val tokenCheck = trimmed.trim(
            '"', '\'', '“', '”', '‘', '’', '(', ')', '[', ']', '「', '」', '【', '】',
            ',', '，', '。', '!', '！', '?', '？', ';', '；', ':'
        )
        if (URL_REGEX.containsMatchIn(trimmed) ||
            EMAIL_REGEX.matches(tokenCheck) ||
            BARE_DOMAIN_REGEX.matches(tokenCheck) ||
            HASHTAG_OR_HANDLE_REGEX.matches(tokenCheck) ||
            tokenCheck.contains('@')
        ) {
            return LookupQueryValidation("", LookupRejectReason.UNSUPPORTED_TOKEN)
        }

        val nfc = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        val hasNewline = nfc.contains('\n') || nfc.contains('\r')
        val cleaned = stripEmojisAndDecorativeSymbols(nfc)
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('\r', ' ')
            .replace('\n', ' ')
            .replace(LEADING_QUERY_PUNCT_REGEX, "")
            .replace(TRAILING_QUERY_PUNCT_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

        var latinLetters = 0
        var hasNonLatinLetter = false
        var idx = 0
        while (idx < cleaned.length) {
            val cp = cleaned.codePointAt(idx)
            when {
                isSupportedLatinLetter(cp) -> latinLetters++
                isCjkChar(cp) || (Character.isLetter(cp) && !isSupportedLatinLetter(cp)) -> {
                    hasNonLatinLetter = true
                }
            }
            idx += Character.charCount(cp)
        }

        // Check non-Latin first so bilingual or multi-line CJK/JA/KO drags clearly explain why they were blocked
        if (hasNonLatinLetter) {
            return LookupQueryValidation("", LookupRejectReason.NON_ENGLISH)
        }
        if (cleaned.isEmpty() || latinLetters == 0) {
            return LookupQueryValidation("", LookupRejectReason.NO_ENGLISH_LETTERS)
        }
        if (cleaned.any { it in "@#/\\=<>" }) {
            return LookupQueryValidation("", LookupRejectReason.UNSUPPORTED_TOKEN)
        }

        val words = cleaned.split(' ').filter { it.isNotEmpty() }
        if (hasNewline || words.size > 4 || cleaned.length > 48 || SENTENCE_BREAK_IN_QUERY_REGEX.containsMatchIn(cleaned)) {
            return LookupQueryValidation("", LookupRejectReason.TOO_LONG)
        }

        return LookupQueryValidation(cleanedWord = cleaned, rejectReason = null)
    }

    /**
     * Guards sentence translation against pure CJK/Japanese or nearly non-English legacy rows.
     */
    fun isTranslatableEnglishSentence(sentence: String): Boolean {
        val cleaned = cleanSentence(sentence)
        val latin = countSupportedLatin(cleaned)
        return latin >= 2 && (!isPredominantlyCjkLine(cleaned) || latin >= 8)
    }

    fun isPredominantlyCjkLine(line: String): Boolean {
        val cjk = countCjk(line)
        val latin = countLatin(line)
        return (cjk >= 2 && (latin == 0 || cjk * 2 >= latin)) || cjk >= 4
    }

    /**
     * When a multi-line block mixes predominantly-CJK translation lines and pure-English lines,
     * drops the predominantly-CJK lines while keeping single-language or code-switched text intact.
     */
    fun stripBilingualCjkLines(text: String): String {
        if (text.isBlank()) return ""
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        if ('\n' !in normalized) return normalized
        val lines = normalized.split('\n')
        val hasCjkLine = lines.any { it.isNotBlank() && isPredominantlyCjkLine(it) }
        val hasEnglishLine = lines.any { it.isNotBlank() && countLatin(it) >= 6 && countCjk(it) == 0 }
        if (!hasCjkLine || !hasEnglishLine) return normalized
        return lines
            .filterNot { it.isNotBlank() && isPredominantlyCjkLine(it) }
            .joinToString("\n")
    }

    /**
     * Extracts the single focused line/sentence containing [selectedWord] from a possibly
     * multi-paragraph or bilingual (translation + original) tweet block.
     */
    fun extractFocusedEnglishSentence(
        fullText: String,
        selectedWord: String,
        selStart: Int = -1,
        selEnd: Int = -1,
        verticalRatio: Float? = null,
        maxLength: Int = 320
    ): String {
        if (fullText.isBlank()) return ""
        val needle = selectedWord.trim()
        if (needle.isEmpty()) {
            return cleanSentence(stripBilingualCjkLines(fullText), maxLength)
        }
        val isEnglishQuery = countLatin(needle) > 0 && countCjk(needle) == 0

        // Path A: exact selection offsets in the original raw text
        var pathAFallback = ""
        if (selStart in 0 until fullText.length && selEnd > selStart && selEnd <= fullText.length) {
            val selectedSlice = fullText.substring(selStart, selEnd).trim()
            if (selectedSlice.equals(needle, ignoreCase = true) ||
                selectedSlice.contains(needle, ignoreCase = true)
            ) {
                var lineStart = selStart
                while (lineStart > 0 && fullText[lineStart - 1] != '\n' && fullText[lineStart - 1] != '\r') {
                    lineStart--
                }
                var lineEnd = selEnd
                while (lineEnd < fullText.length && fullText[lineEnd] != '\n' && fullText[lineEnd] != '\r') {
                    lineEnd++
                }
                val rawLine = fullText.substring(lineStart, lineEnd)
                val relStart = (selStart - lineStart).coerceIn(0, rawLine.length)
                val relEnd = (selEnd - lineStart).coerceIn(relStart, rawLine.length)
                val extracted = extractSentenceFromLine(rawLine, needle, relStart, relEnd, isEnglishQuery)
                val cleaned = cleanSentence(extracted, maxLength)
                if (cleaned.length > needle.length + 2) {
                    return cleaned
                }
                pathAFallback = cleaned
            }
        }

        // Path B: score candidate lines (handles missing offsets, Compose trees, bilingual tweets)
        val normalized = fullText.replace("\r\n", "\n").replace('\r', '\n')
        val allLines = normalized.split('\n')
        val totalLines = allLines.size.coerceAtLeast(1)
        val wordBoundaryRegex = Regex("(?i)(?<![A-Za-z])${Regex.escape(needle)}(?![A-Za-z])")

        var bestLine = ""
        var bestMatchStart = -1
        var bestMatchEnd = -1
        var bestScore = Int.MIN_VALUE

        allLines.forEachIndexed { lineIdx, rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEachIndexed

            val boundaryMatch = wordBoundaryRegex.find(rawLine)
            val fallbackIdx = if (boundaryMatch == null) rawLine.indexOf(needle, ignoreCase = true) else -1
            if (boundaryMatch == null && fallbackIdx < 0) return@forEachIndexed

            val matchStart = boundaryMatch?.range?.first ?: fallbackIdx
            val matchEnd = if (boundaryMatch != null) boundaryMatch.range.last + 1 else fallbackIdx + needle.length

            var score = 0
            if (boundaryMatch != null) score += 120
            if (trimmed.length > needle.length + 2) score += 80

            if (isEnglishQuery) {
                if (isPredominantlyCjkLine(trimmed)) {
                    score -= 1200
                } else if (countCjk(trimmed) > 0) {
                    score -= 300
                }
            }

            if (verticalRatio != null) {
                val lineRatio = (lineIdx + 0.5f) / totalLines.toFloat()
                val proximity = (1f - kotlin.math.abs(lineRatio - verticalRatio).coerceIn(0f, 1f)) * 260f
                score += proximity.toInt()
            }

            if (INLINE_CHROME_MARKERS.any { trimmed.contains(it, ignoreCase = true) }) {
                score -= 400
            }

            if (score > bestScore) {
                bestScore = score
                bestLine = rawLine
                bestMatchStart = matchStart
                bestMatchEnd = matchEnd
            }
        }

        if (bestLine.isNotEmpty()) {
            val extracted = extractSentenceFromLine(bestLine, needle, bestMatchStart, bestMatchEnd, isEnglishQuery)
            val cleaned = cleanSentence(extracted, maxLength)
            if (cleaned.length > needle.length + 2) {
                return cleaned
            }
            if (pathAFallback.isNotEmpty()) {
                return pathAFallback
            }
            if (cleaned.isNotEmpty()) {
                return cleaned
            }
        }

        if (pathAFallback.isNotEmpty()) return pathAFallback
        return cleanSentence(stripBilingualCjkLines(fullText), maxLength)
    }

    private fun extractSentenceFromLine(
        rawLine: String,
        needle: String,
        relStart: Int,
        relEnd: Int,
        isEnglishQuery: Boolean
    ): String {
        val line = rawLine.trim()
        if (line.isEmpty()) return ""
        val leadingTrim = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val adjStart = (relStart - leadingTrim).coerceIn(0, line.length)
        val adjEnd = (relEnd - leadingTrim).coerceIn(adjStart, line.length)

        val spans = splitLineIntoSentenceSpans(line)
        val chosen = if (spans.isEmpty()) {
            line
        } else {
            val byOffset = spans.firstOrNull { (s, e) -> adjStart in s until e || (adjStart == e && adjEnd == e) }
            val byWord = if (byOffset == null) {
                val wb = Regex("(?i)(?<![A-Za-z])${Regex.escape(needle)}(?![A-Za-z])")
                spans.firstOrNull { (s, e) -> wb.containsMatchIn(line.substring(s, e)) }
                    ?: spans.firstOrNull { (s, e) -> line.substring(s, e).contains(needle, ignoreCase = true) }
            } else null
            val target = byOffset ?: byWord ?: spans.first()
            line.substring(target.first, target.second).trim()
        }

        return if (isEnglishQuery && countCjk(chosen) > 0 && ENGLISH_WORD_REGEX.findAll(chosen).count() >= 2) {
            trimInlineBilingual(chosen, needle)
        } else {
            chosen
        }
    }

    private fun splitLineIntoSentenceSpans(line: String): List<Pair<Int, Int>> {
        val spans = mutableListOf<Pair<Int, Int>>()
        var segStart = 0
        var i = 0
        val len = line.length
        while (i < len) {
            val ch = line[i]
            if (isSentenceEndChar(ch)) {
                val dotPos = i
                var endIdx = i + 1
                while (endIdx < len && isSentenceEndChar(line[endIdx])) {
                    endIdx++
                }
                val isSinglePeriod = (endIdx - dotPos == 1 && ch == '.')
                // Check abbreviation / single uppercase initial before single '.'
                val skipSplit = if (isSinglePeriod) {
                    val prevToken = extractPrecedingToken(line, dotPos).lowercase()
                    val rawPrevToken = extractPrecedingToken(line, dotPos)
                    prevToken in ABBREVIATIONS ||
                        (rawPrevToken.length == 1 && rawPrevToken[0] in 'A'..'Z')
                } else {
                    false
                }

                // Consume trailing closing quotes/brackets after punctuation
                var withClosers = endIdx
                while (withClosers < len && isClosingQuoteOrBracket(line[withClosers])) {
                    withClosers++
                }

                val nextIdx = withClosers
                val validAfter = if (nextIdx >= len) {
                    true
                } else {
                    val nextCp = line.codePointAt(nextIdx)
                    val nextCh = line[nextIdx]
                    nextCh.isWhitespace() || isCjkChar(nextCp) || isOpeningQuoteOrBracket(nextCh)
                }

                if (!skipSplit && validAfter) {
                    var s = segStart
                    var e = withClosers
                    while (s < e && line[s].isWhitespace()) s++
                    while (e > s && line[e - 1].isWhitespace()) e--
                    if (e > s) spans.add(s to e)
                    segStart = withClosers
                    i = withClosers
                    continue
                }
                i = endIdx
                continue
            }
            i++
        }
        if (segStart < len) {
            var s = segStart
            var e = len
            while (s < e && line[s].isWhitespace()) s++
            while (e > s && line[e - 1].isWhitespace()) e--
            if (e > s) spans.add(s to e)
        }
        return spans
    }

    private fun extractPrecedingToken(text: String, endExclusive: Int): String {
        var i = endExclusive
        while (i > 0) {
            val c = text[i - 1]
            if (c.isLetter() || c == '.') {
                i--
            } else {
                break
            }
        }
        return text.substring(i, endExclusive)
    }

    private fun isSentenceEndChar(ch: Char): Boolean {
        return ch == '.' || ch == '!' || ch == '?' ||
            ch == '。' || ch == '！' || ch == '？' || ch == '…'
    }

    private fun isClosingQuoteOrBracket(ch: Char): Boolean {
        return ch == '"' || ch == '\'' || ch == '”' || ch == '’' || ch == ')' || ch == ']'
    }

    private fun isOpeningQuoteOrBracket(ch: Char): Boolean {
        return ch == '"' || ch == '\'' || ch == '“' || ch == '‘' || ch == '(' || ch == '['
    }

    private fun trimInlineBilingual(sentence: String, needle: String): String {
        val wb = Regex("(?i)(?<![A-Za-z])${Regex.escape(needle)}(?![A-Za-z])")
        val match = wb.find(sentence)
        val hitStart = match?.range?.first ?: sentence.indexOf(needle, ignoreCase = true)
        val hitEnd = if (match != null) match.range.last + 1 else (hitStart + needle.length)
        if (hitStart < 0) return sentence

        var leftCut = 0
        var rightCut = sentence.length

        // Trim leading CJK translation segment if everything before the English hit's side is predominantly CJK
        var i = hitStart
        while (i > 0) {
            val cp = Character.codePointBefore(sentence, i)
            val step = Character.charCount(cp)
            if (isCjkChar(cp)) {
                val head = sentence.substring(0, i)
                if (isPredominantlyCjkLine(head) ||
                    (countCjk(head) >= 2 && ENGLISH_WORD_REGEX.findAll(head).count() == 0)
                ) {
                    leftCut = i
                    break
                }
            }
            i -= step
        }

        // Trim trailing CJK translation segment if everything from the first trailing CJK char onward is predominantly CJK
        var j = hitEnd
        while (j < sentence.length) {
            val cp = sentence.codePointAt(j)
            val step = Character.charCount(cp)
            if (isCjkChar(cp)) {
                val tail = sentence.substring(j)
                if (isPredominantlyCjkLine(tail) ||
                    (countCjk(tail) >= 2 && ENGLISH_WORD_REGEX.findAll(tail).count() == 0)
                ) {
                    rightCut = j
                    break
                }
            }
            j += step
        }

        val trimmed = sentence.substring(leftCut, rightCut)
            .trimStart(' ', '|', '—', '–', '-', '/', ':', '：', '·', '）', ')', '。', '，')
            .trimEnd(' ', '|', '—', '–', '-', '/', ':', '：', '·', '（', '(', '，')
            .trim()
        return if (trimmed.contains(needle, ignoreCase = true)) trimmed else sentence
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
