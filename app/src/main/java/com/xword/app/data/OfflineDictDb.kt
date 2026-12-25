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
                    val tmpFile = File(dbFile.parentFile, "$DB_FILE_NAME.tmp")
                    context.assets.open(ASSET_NAME).use { raw ->
                        GZIPInputStream(raw).use { gz ->
                            FileOutputStream(tmpFile).use { out ->
                                gz.copyTo(out, bufferSize = 32768)
                            }
                        }
                    }
                    if (dbFile.exists()) dbFile.delete()
                    tmpFile.renameTo(dbFile)
                }
                db = SQLiteDatabase.openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY
                )
                true
            } catch (e: Exception) {
                e.printStackTrace()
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
                    word = cleaned,
                    lemmaWord = base.word,
                    source = "离线词库 (原形: ${base.word})"
                )
            }
        }

        return null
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
            .replace(Regex("^[\\p{Punct}\\s“”‘’「」【】()\\[\\]]+"), "")
            .replace(Regex("[\\p{Punct}\\s“”‘’「」【】()\\[\\]]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun generateCandidates(word: String): List<String> {
        val w = word.lowercase()
        val list = LinkedHashSet<String>()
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
        return list.toList()
    }
}
