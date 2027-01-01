package com.xword.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/**
 * High-speed offline English-Chinese dictionary backed by 307,000+ entries
 * (ECDICT core + 45,000+ phrasal verbs/idioms + curated X / AI / tech supplement).
 * Extracts assets/dict.bin once into internal storage, then serves lookups in ~1-3ms.
 */
class OfflineDictDb(private val context: Context) {

    companion object {
        private const val ASSET_NAME = "dict.bin"
        private const val DB_FILE_NAME = "ecdict_v2.db"
        private const val LEGACY_DB_FILE_NAME = "ecdict_v1.db"

        private val TAG_MAP = mapOf(
            "xhot" to "X高频",
            "zk" to "中考",
            "gk" to "高考",
            "cet4" to "四级",
            "cet6" to "六级",
            "ky" to "考研",
            "toefl" to "托福",
            "ielts" to "雅思",
            "gre" to "GRE",
            "oxford" to "牛津3000"
        )

        private val TOKEN_REGEX = Regex("[A-Za-z][A-Za-z'\\-]*")
        private val LEADING_PUNCT_REGEX = Regex("^[\\p{Punct}\\s“”‘’「」【】()\\[\\]]+")
        private val TRAILING_PUNCT_REGEX = Regex("[\\p{Punct}\\s“”‘’「」【】()\\[\\]]+$")
        private val MULTI_SPACE_REGEX = Regex("\\s+")
        private val COMBINING_MARKS_REGEX = Regex("\\p{M}+")

        // Filter out purely grammatical 2-word glue pairs when suggesting phrases
        private val TRIVIAL_PHRASES = setOf(
            "of the", "in the", "to the", "on the", "at the", "for the", "by the", "from the",
            "with the", "and the", "is a", "is the", "it is", "it's a", "that is", "this is",
            "there is", "there are", "to be", "will be", "can be", "have to", "has to", "had to",
            "in a", "on a", "at a", "for a", "as a", "of a", "by a", "with a", "an a",
            "do not", "does not", "did not", "will not", "would not", "can not", "could not",
            "i am", "you are", "we are", "they are", "he is", "she is", "i have", "you have",
            "we have", "they have", "i will", "you will", "we will", "they will", "and a",
            "or a", "or the", "but the", "if the", "if you", "when you", "as the", "into the"
        )
    }

    @Volatile
    private var db: SQLiteDatabase? = null
    private val lock = Any()

    fun ensureReady(): Boolean {
        if (db?.isOpen == true) return true
        synchronized(lock) {
            if (db?.isOpen == true) return true
            var tmpFile: File? = null
            return try {
                // Clean up legacy v1 dictionary file if present
                val legacyFile = context.getDatabasePath(LEGACY_DB_FILE_NAME)
                if (legacyFile.exists()) {
                    legacyFile.delete()
                    File(legacyFile.parentFile, "$LEGACY_DB_FILE_NAME-journal").delete()
                }

                val dbFile = context.getDatabasePath(DB_FILE_NAME)
                if (!dbFile.exists() || dbFile.length() < 10 * 1024 * 1024) {
                    dbFile.parentFile?.mkdirs()
                    tmpFile = File(dbFile.parentFile, "$DB_FILE_NAME.tmp")
                    context.assets.open(ASSET_NAME).use { raw ->
                        GZIPInputStream(raw).use { gz ->
                            FileOutputStream(tmpFile).use { out ->
                                gz.copyTo(out, bufferSize = 32768)
                            }
                        }
                    }
                    if (dbFile.exists()) dbFile.delete()
                    if (!tmpFile.renameTo(dbFile)) {
                        throw IllegalStateException("Failed to move extracted dictionary into place")
                    }
                    tmpFile = null
                }
                db = SQLiteDatabase.openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY
                )
                true
            } catch (_: Exception) {
                try {
                    tmpFile?.delete()
                } catch (_: Throwable) {
                }
                false
            }
        }
    }

    fun lookup(rawInput: String): DictEntry? {
        if (!ensureReady()) return null
        val cleaned = cleanQuery(rawInput)
        if (cleaned.isEmpty()) return null

        // 1. Exact lookup
        queryExact(cleaned)?.let { entry ->
            val lemma = extractLemmaFromExchange(entry.exchange)
            if (lemma != null && !lemma.equals(entry.word, ignoreCase = true)) {
                val baseEntry = queryExact(lemma)
                if (baseEntry != null && entry.phonetic.isEmpty()) {
                    return entry.copy(
                        phonetic = baseEntry.phonetic,
                        tags = if (entry.tags.isEmpty()) baseEntry.tags else entry.tags,
                        lemmaWord = baseEntry.word,
                        translation = if (entry.translation.length < 18 && baseEntry.translation.isNotEmpty()) {
                            "${entry.translation}\n[原形 ${baseEntry.word}] ${baseEntry.translation}"
                        } else {
                            entry.translation
                        }
                    )
                }
            }
            return entry
        }

        // 2. Strip possessive / punctuation and try inflected base candidates
        for (candidate in generateCandidates(cleaned)) {
            queryExact(candidate)?.let { base ->
                return base.copy(
                    word = normalizeWordCasing(cleaned, base),
                    lemmaWord = base.word,
                    source = "离线词库 (原形: ${base.word})"
                )
            }
        }

        return null
    }

    /**
     * Normalizes sentence-initial capitalization (e.g., "Literally" -> "literally") while preserving
     * acronyms ("AI", "GPT", "API"), camelCase ("iPhone", "OpenAI"), and dictionary-capitalized proper nouns
     * ("Monday", "English").
     */
    fun normalizeWordCasing(rawWord: String, dictEntry: DictEntry? = null): String {
        val cleaned = cleanQuery(rawWord)
        if (cleaned.isEmpty()) return ""
        if (dictEntry != null && dictEntry.word.equals(cleaned, ignoreCase = true)) {
            return dictEntry.word
        }
        // Only touch pure single-word Title Case ("Literally", "Interrupted")
        val isSingleTitleCase = cleaned.length >= 2 &&
            cleaned[0] in 'A'..'Z' &&
            cleaned.indexOf(' ') < 0 &&
            cleaned.drop(1).all { it in 'a'..'z' || it == '\'' || it == '-' }
        if (!isSingleTitleCase) return cleaned

        // If dictionary entry has a lowercase lemma, or exact dictionary headword is lowercase, normalize
        if (dictEntry != null) {
            val ref = dictEntry.lemmaWord ?: dictEntry.word
            if (ref.isNotEmpty() && ref[0] in 'a'..'z') {
                return cleaned.lowercase()
            }
        }
        val exact = if (db?.isOpen == true) queryExact(cleaned) else null
        if (exact != null && exact.word.equals(cleaned, ignoreCase = true)) {
            return exact.word
        }
        return cleaned
    }

    /**
     * Ultra-fast B-tree primary-key prefix search across 307,000+ offline dictionary entries (< 2ms).
     * Uses range bounds (w >= prefix AND w < nextPrefix) to hit sqlite_autoindex_words_1 directly.
     */
    fun suggestPrefix(rawPrefix: String, limit: Int = 6): List<DictEntry> {
        val cleaned = cleanQuery(rawPrefix).lowercase()
        if (cleaned.length < 2 || cleaned.length > 48) return emptyList()
        if (cleaned.any { it.code > 127 }) return emptyList()
        if (!ensureReady()) return emptyList()
        val database = db ?: return emptyList()

        val upperBound = computePrefixUpperBound(cleaned) ?: return emptyList()
        val safeLimit = limit.coerceIn(1, 20)
        val rawResults = mutableListOf<DictEntry>()
        try {
            database.rawQuery(
                """
                SELECT w, p, t, d, g, x, c FROM words
                WHERE w >= ? AND w < ?
                ORDER BY (CASE WHEN w = ? COLLATE NOCASE THEN 0 ELSE 1 END) ASC,
                         (CASE WHEN c > 0 THEN 0 ELSE 1 END) ASC,
                         length(w) ASC,
                         w ASC
                LIMIT ?
                """.trimIndent(),
                arrayOf(cleaned, upperBound, cleaned, safeLimit.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val w = cursor.getString(0).orEmpty()
                    val p = cursor.getString(1).orEmpty()
                    val t = cursor.getString(2).orEmpty().replace("\\n", "\n").trim()
                    val d = cursor.getString(3).orEmpty().replace("\\n", "\n").trim()
                    val rawTags = cursor.getString(4).orEmpty()
                    val x = cursor.getString(5).orEmpty()
                    val c = cursor.getInt(6)
                    if (w.isNotBlank() && t.isNotBlank()) {
                        rawResults.add(
                            DictEntry(
                                word = w,
                                phonetic = p,
                                translation = t,
                                definition = d,
                                tags = parseTags(rawTags, c),
                                exchange = x,
                                collins = c,
                                source = "离线词库"
                            )
                        )
                    }
                }
            }
        } catch (_: Throwable) {
            return emptyList()
        }
        return rawResults
    }

    private fun computePrefixUpperBound(prefix: String): String? {
        if (prefix.isEmpty()) return null
        val last = prefix.last()
        if (last.code >= Char.MAX_VALUE.code) return null
        return prefix.dropLast(1) + (last.code + 1).toChar()
    }

    /**
     * Scans the surrounding sentence for multi-word English phrases / phrasal verbs / idioms
     * (2 to 4 tokens) containing [selectedWord] that exist in the offline dictionary.
     * Supports inflected verbs (e.g., selecting "doubled" in "doubled down" suggests "double down").
     */
    fun detectContextPhrases(sentence: String, selectedWord: String, maxResults: Int = 3): List<String> {
        if (sentence.isBlank() || selectedWord.isBlank()) return emptyList()
        if (!ensureReady()) return emptyList()

        val cleanedSel = cleanQuery(selectedWord)
        if (cleanedSel.isEmpty()) return emptyList()
        val selLower = cleanedSel.lowercase()
        val tokens = TOKEN_REGEX.findAll(sentence).map { it.value }.toList()
        if (tokens.size < 2) return emptyList()

        val selWords = selLower.split(" ").filter { it.isNotBlank() }
        val matchIndices = mutableListOf<Int>()
        for (i in tokens.indices) {
            val tokLower = tokens[i].lowercase()
            if (tokLower == selWords.first() ||
                (selWords.size == 1 && tokLower.startsWith(selLower) && tokLower.length <= selLower.length + 3)
            ) {
                matchIndices.add(i)
            }
        }
        if (matchIndices.isEmpty()) return emptyList()

        // Resolve possible lemma for the selected single word so "doubled down" -> "double down"
        val selLemmas = LinkedHashSet<String>()
        if (selWords.size == 1) {
            queryExact(selLower)?.let { entry ->
                extractLemmaFromExchange(entry.exchange)?.lowercase()?.let { selLemmas.add(it) }
            }
            generateCandidates(selLower).take(3).forEach { selLemmas.add(it) }
        }

        // Gather candidate phrases (phraseText -> priorityScore)
        val candidates = LinkedHashMap<String, Int>()
        val database = db ?: return emptyList()

        fun testAndAdd(phrase: String) {
            val lower = phrase.lowercase().trim()
            if (lower == selLower || lower in TRIVIAL_PHRASES || candidates.containsKey(lower)) return
            if (lower.length < 4 || lower.length > 42) return
            database.rawQuery(
                "SELECT w, g FROM words WHERE w = ? COLLATE NOCASE LIMIT 1",
                arrayOf(lower)
            ).use { c ->
                if (c.moveToFirst()) {
                    val canonical = c.getString(0).orEmpty()
                    val tags = c.getString(1).orEmpty()
                    val wordCount = canonical.split(" ").size
                    val bonus = (if (tags.contains("xhot")) 100 else 0) + wordCount * 15
                    candidates[canonical] = bonus
                }
            }
        }

        for (idx in matchIndices.take(3)) {
            for (len in 4 downTo 2) {
                val minStart = (idx - len + 1).coerceAtLeast(0)
                val maxStart = idx.coerceAtMost(tokens.size - len)
                for (start in minStart..maxStart) {
                    val slice = tokens.subList(start, start + len)
                    val rawPhrase = slice.joinToString(" ")
                    testAndAdd(rawPhrase)

                    // Also try replacing the inflected first/matched word with its lemma
                    if (selLemmas.isNotEmpty()) {
                        val relPos = idx - start
                        for (lemma in selLemmas) {
                            val normalized = slice.toMutableList()
                            normalized[relPos] = lemma
                            testAndAdd(normalized.joinToString(" "))
                        }
                    }
                }
            }
        }

        return candidates.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(maxResults)
    }

    private fun queryExact(word: String): DictEntry? {
        val database = db ?: return null
        database.rawQuery(
            "SELECT w, p, t, d, g, x, c FROM words WHERE w = ? COLLATE NOCASE LIMIT 1",
            arrayOf(word)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val w = cursor.getString(0).orEmpty()
            val p = cursor.getString(1).orEmpty()
            val t = cursor.getString(2).orEmpty().replace("\\n", "\n").trim()
            val d = cursor.getString(3).orEmpty().replace("\\n", "\n").trim()
            val rawTags = cursor.getString(4).orEmpty()
            val x = cursor.getString(5).orEmpty()
            val c = cursor.getInt(6)

            val tags = parseTags(rawTags, c)
            return DictEntry(
                word = w,
                phonetic = p,
                translation = t,
                definition = d,
                tags = tags,
                exchange = x,
                collins = c,
                source = "离线词库"
            )
        }
    }

    private fun parseTags(raw: String, collins: Int): List<String> {
        val result = mutableListOf<String>()
        raw.split(" ").filter { it.isNotBlank() }.forEach { code ->
            TAG_MAP[code.lowercase()]?.let { result.add(it) }
        }
        if (collins > 0) {
            result.add("柯林斯${collins}星")
        }
        return result.distinct()
    }

    private fun extractLemmaFromExchange(exchange: String): String? {
        if (exchange.isBlank()) return null
        exchange.split("/").forEach { part ->
            if (part.startsWith("0:")) {
                val lemma = part.removePrefix("0:").trim()
                if (lemma.isNotEmpty()) return lemma
            }
        }
        return null
    }

    fun cleanQuery(raw: String): String {
        return raw.trim()
            .replace(LEADING_PUNCT_REGEX, "")
            .replace(TRAILING_PUNCT_REGEX, "")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    internal fun generateCandidates(word: String): List<String> {
        val w = word.lowercase()
        val list = LinkedHashSet<String>()
        val asciiFolded = java.text.Normalizer.normalize(w, java.text.Normalizer.Form.NFD)
            .replace(COMBINING_MARKS_REGEX, "")
        if (asciiFolded.isNotEmpty() && asciiFolded != w) {
            list.add(asciiFolded)
        }
        addInflectionCandidates(w, list)
        if (asciiFolded.isNotEmpty() && asciiFolded != w) {
            addInflectionCandidates(asciiFolded, list)
        }
        return list.toList()
    }

    private fun addInflectionCandidates(w: String, list: LinkedHashSet<String>) {
        if (w.endsWith("'s") || w.endsWith("’s")) {
            list.add(w.dropLast(2))
        }
        if (w.endsWith("ies") && w.length > 4) list.add(w.dropLast(3) + "y")
        if (w.endsWith("ied") && w.length > 4) list.add(w.dropLast(3) + "y")
        if (w.endsWith("ves") && w.length > 4) {
            list.add(w.dropLast(3) + "f")
            list.add(w.dropLast(3) + "fe")
        }
        if (w.endsWith("es") && w.length > 3) list.add(w.dropLast(2))
        if (w.endsWith("s") && w.length > 2) list.add(w.dropLast(1))
        if (w.endsWith("ing") && w.length > 5) {
            val stem = w.dropLast(3)
            list.add(stem)
            list.add(stem + "e")
            if (stem.length >= 2 && stem[stem.length - 1] == stem[stem.length - 2]) {
                list.add(stem.dropLast(1))
            }
        }
        if (w.endsWith("ed") && w.length > 4) {
            val stem = w.dropLast(2)
            list.add(stem)
            list.add(stem + "e")
            if (stem.length >= 2 && stem[stem.length - 1] == stem[stem.length - 2]) {
                list.add(stem.dropLast(1))
            }
        }
        if (w.endsWith("ly") && w.length > 4) {
            list.add(w.dropLast(2))
            if (w.endsWith("ily")) list.add(w.dropLast(3) + "y")
        }
        if (w.endsWith("er") && w.length > 4) {
            list.add(w.dropLast(2))
            list.add(w.dropLast(1))
        }
        if (w.endsWith("est") && w.length > 5) {
            list.add(w.dropLast(3))
            list.add(w.dropLast(2))
        }
    }
}
