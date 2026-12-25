package com.xword.app.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

object ComposeHighlightUtil {

    /**
     * Highlights the primary target word in primaryColor, AND subtly highlights any other
     * saved unfamiliar sibling words that appear in the SAME tweet sentence.
     */
    fun highlightPrimaryAndSiblings(
        sentence: String,
        primaryWord: String,
        siblingWords: List<String>,
        primaryColor: Color,
        primaryBg: Color,
        siblingColor: Color,
        siblingBg: Color,
        clozePrimary: Boolean = false
    ): AnnotatedString {
        if (sentence.isBlank()) return AnnotatedString("")
        val primaryTrim = primaryWord.trim()
        val displaySentence = if (clozePrimary && primaryTrim.isNotEmpty()) {
            val regex = Regex("(?i)\\b${Regex.escape(primaryTrim)}\\w*")
            regex.replace(sentence) { "  ____  " }
        } else {
            sentence
        }

        return buildAnnotatedString {
            append(displaySentence)

            // 1. Highlight sibling saved words from the same tweet sentence
            siblingWords
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(primaryTrim, ignoreCase = true) }
                .distinctBy { it.lowercase() }
                .forEach { sib ->
                    val regex = Regex("(?i)\\b${Regex.escape(sib)}\\w*")
                    regex.findAll(displaySentence).forEach { m ->
                        addStyle(
                            style = SpanStyle(
                                color = siblingColor,
                                background = siblingBg,
                                fontWeight = FontWeight.SemiBold,
                                textDecoration = TextDecoration.Underline
                            ),
                            start = m.range.first,
                            end = m.range.last + 1
                        )
                    }
                }

            // 2. Highlight primary target word (or cloze blank)
            if (clozePrimary && primaryTrim.isNotEmpty()) {
                val blankRegex = Regex("  ____  ")
                blankRegex.findAll(displaySentence).forEach { m ->
                    addStyle(
                        style = SpanStyle(
                            color = primaryColor,
                            background = primaryBg,
                            fontWeight = FontWeight.Bold
                        ),
                        start = m.range.first,
                        end = m.range.last + 1
                    )
                }
            } else if (primaryTrim.isNotEmpty()) {
                val regex = Regex("(?i)\\b${Regex.escape(primaryTrim)}\\w*")
                var matched = false
                regex.findAll(displaySentence).forEach { m ->
                    matched = true
                    addStyle(
                        style = SpanStyle(
                            color = primaryColor,
                            background = primaryBg,
                            fontWeight = FontWeight.Bold
                        ),
                        start = m.range.first,
                        end = m.range.last + 1
                    )
                }
                if (!matched) {
                    val idx = displaySentence.indexOf(primaryTrim, ignoreCase = true)
                    if (idx >= 0) {
                        addStyle(
                            style = SpanStyle(
                                color = primaryColor,
                                background = primaryBg,
                                fontWeight = FontWeight.Bold
                            ),
                            start = idx,
                            end = idx + primaryTrim.length
                        )
                    }
                }
            }
        }
    }

    /**
     * Highlights ALL saved words inside a tweet card (for Sentence View).
     */
    fun highlightAllWords(
        sentence: String,
        words: List<String>,
        highlightColor: Color,
        highlightBg: Color
    ): AnnotatedString {
        if (sentence.isBlank() || words.isEmpty()) return AnnotatedString(sentence)
        return buildAnnotatedString {
            append(sentence)
            words
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
                .forEach { w ->
                    val regex = Regex("(?i)\\b${Regex.escape(w)}\\w*")
                    var matched = false
                    regex.findAll(sentence).forEach { m ->
                        matched = true
                        addStyle(
                            style = SpanStyle(
                                color = highlightColor,
                                background = highlightBg,
                                fontWeight = FontWeight.Bold
                            ),
                            start = m.range.first,
                            end = m.range.last + 1
                        )
                    }
                    if (!matched) {
                        val idx = sentence.indexOf(w, ignoreCase = true)
                        if (idx >= 0) {
                            addStyle(
                                style = SpanStyle(
                                    color = highlightColor,
                                    background = highlightBg,
                                    fontWeight = FontWeight.Bold
                                ),
                                start = idx,
                                end = idx + w.length
                            )
                        }
                    }
                }
        }
    }

    /**
     * Extracts clean English words from a tweet sentence so the user can tap any other word
     * directly inside the Lookup Popup to look it up and link it to the same tweet!
     */
    fun extractTappableWords(sentence: String, excludeWord: String): List<String> {
        val stopWords = setOf(
            "the", "and", "for", "that", "this", "with", "from", "have", "will", "would",
            "could", "should", "been", "were", "they", "them", "their", "there", "here",
            "about", "into", "over", "after", "before", "when", "what", "which", "where",
            "your", "just", "more", "some", "than", "then", "also", "very", "only", "most",
            "didn", "don", "isn", "aren", "wasn", "weren", "won", "can", "not", "are", "was",
            "its", "it's", "i'd", "i'm", "you", "our", "his", "her", "she", "him", "who",
            "how", "why", "all", "any", "but", "out", "has", "had", "did", "does", "get",
            "got", "like", "make", "made", "within"
        )
        val regex = Regex("[A-Za-z][A-Za-z'-]{2,}")
        val seen = LinkedHashSet<String>()
        val excludeLower = excludeWord.trim().lowercase()
        regex.findAll(sentence).forEach { m ->
            val token = m.value.trim('\'', '-')
            val lower = token.lowercase()
            if (token.length >= 4 && lower != excludeLower && lower !in stopWords && !lower.startsWith("http")) {
                seen.add(token)
            }
        }
        return seen.toList()
    }

    /**
     * Extracts the English word/hyphenated compound at [charOffset] inside [sentence]
     * when the user taps directly on a word inside an example sentence.
     */
    fun extractWordAtOffset(sentence: String, charOffset: Int): String? {
        if (sentence.isEmpty() || charOffset < 0 || charOffset >= sentence.length) return null

        fun isWordChar(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c == '\'' || c == '’' || c == '-'

        var idx = charOffset
        if (!isWordChar(sentence[idx])) {
            // Allow 1-char tap tolerance to the left or right (e.g. tapping right on a trailing comma/space)
            idx = when {
                idx > 0 && isWordChar(sentence[idx - 1]) -> idx - 1
                idx + 1 < sentence.length && isWordChar(sentence[idx + 1]) -> idx + 1
                else -> return null
            }
        }

        var start = idx
        while (start > 0 && isWordChar(sentence[start - 1])) start--
        var end = idx + 1
        while (end < sentence.length && isWordChar(sentence[end])) end++

        val token = sentence.substring(start, end)
            .replace('’', '\'')
            .trim('\'', '-')
        if (token.length < 2) return null
        if (!token.any { it in 'a'..'z' || it in 'A'..'Z' }) return null
        return token
    }
}
