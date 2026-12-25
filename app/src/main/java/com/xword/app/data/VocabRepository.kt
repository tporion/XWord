package com.xword.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xword.app.util.TextSanitizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

enum class VocabFilter {
    ALL, LEARNING, MASTERED, FREQUENT, WITH_CONTEXT
}

/**
 * SQLite vocabulary repository (v4):
 *  - Many-to-Many Words <-> Tweet Sentences (`vocab`, `sentences`, `vocab_sentences`)
 *  - Ebbinghaus / SM-2 Spaced Repetition fields (`stage`, `ease_factor`, `next_review_at`, `last_reviewed_at`)
 *  - Daily study log (`review_log`) for daily review caps and streak tracking
 *  - Automatic lossless migration from v1/v2/v3 (v4 cleans emojis & URLs from stored sentences)
 */
class VocabRepository(context: Context) : SQLiteOpenHelper(context, "xword_vocab.db", null, 4) {

    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE vocab (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                word TEXT UNIQUE COLLATE NOCASE NOT NULL,
                phonetic TEXT DEFAULT '',
                translation TEXT DEFAULT '',
                tags TEXT DEFAULT '',
                context_sentence TEXT DEFAULT '',
                author TEXT DEFAULT '',
                ai_note TEXT DEFAULT '',
                user_note TEXT DEFAULT '',
                lookup_count INTEGER DEFAULT 1,
                mastered INTEGER DEFAULT 0,
                stage INTEGER DEFAULT 0,
                ease_factor REAL DEFAULT 2.5,
                next_review_at INTEGER DEFAULT 0,
                last_reviewed_at INTEGER DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_vocab_updated ON vocab(updated_at DESC)")
        db.execSQL("CREATE INDEX idx_vocab_due ON vocab(mastered, next_review_at)")
        createSentenceTables(db)
        createReviewLogTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createSentenceTables(db)
            migrateV1Contexts(db)
        }
        if (oldVersion < 3) {
            addSrsColumnsSafe(db)
            createReviewLogTable(db)
        }
        if (oldVersion < 4) {
            sanitizeExistingSentencesSafe(db)
        }
    }

    private fun sanitizeExistingSentencesSafe(db: SQLiteDatabase) {
        try {
            // 1. Clean vocab.context_sentence
            val vocabUpdates = mutableListOf<Pair<Long, String>>()
            db.rawQuery(
                "SELECT id, context_sentence FROM vocab WHERE length(trim(context_sentence)) > 0",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val raw = c.getString(1).orEmpty()
                    val cleaned = TextSanitizer.cleanSentence(raw)
                    if (cleaned.isNotEmpty() && cleaned != raw) {
                        vocabUpdates.add(id to cleaned)
                    }
                }
            }
            for ((id, cleaned) in vocabUpdates) {
                val cv = ContentValues().apply { put("context_sentence", cleaned) }
                db.update("vocab", cv, "id = ?", arrayOf(id.toString()))
            }

            // 2. Clean sentences.text (and norm_text safely when no collision)
            val sentUpdates = mutableListOf<Triple<Long, String, String>>()
            db.rawQuery("SELECT id, text, norm_text FROM sentences", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val raw = c.getString(1).orEmpty()
                    val oldNorm = c.getString(2).orEmpty()
                    val cleaned = TextSanitizer.cleanSentence(raw)
                    if (cleaned.isNotEmpty() && cleaned != raw) {
                        sentUpdates.add(Triple(id, cleaned, oldNorm))
                    }
                }
            }
            for ((id, cleaned, oldNorm) in sentUpdates) {
                val newNorm = normalizeSentenceKey(cleaned)
                val cv = ContentValues().apply { put("text", cleaned) }
                if (newNorm != oldNorm) {
                    val collision = db.rawQuery(
                        "SELECT id FROM sentences WHERE norm_text = ? AND id != ? LIMIT 1",
                        arrayOf(newNorm, id.toString())
                    ).use { it.moveToFirst() }
                    if (!collision) {
                        cv.put("norm_text", newNorm)
                    }
                }
                db.update("sentences", cv, "id = ?", arrayOf(id.toString()))
            }
        } catch (_: Throwable) {
        }
    }

    private fun createSentenceTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sentences (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                norm_text TEXT UNIQUE NOT NULL,
                author TEXT DEFAULT '',
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS vocab_sentences (
                vocab_id INTEGER NOT NULL,
                sentence_id INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (vocab_id, sentence_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vs_vocab ON vocab_sentences(vocab_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vs_sentence ON vocab_sentences(sentence_id)")
    }

    private fun createReviewLogTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS review_log (
                day_key TEXT PRIMARY KEY NOT NULL,
                reviewed_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun addSrsColumnsSafe(db: SQLiteDatabase) {
        val existingCols = HashSet<String>()
        db.rawQuery("PRAGMA table_info(vocab)", null).use { c ->
            while (c.moveToNext()) {
                existingCols.add(c.getString(1).lowercase(Locale.ROOT))
            }
        }
        if ("stage" !in existingCols) {
            db.execSQL("ALTER TABLE vocab ADD COLUMN stage INTEGER DEFAULT 0")
        }
        if ("ease_factor" !in existingCols) {
            db.execSQL("ALTER TABLE vocab ADD COLUMN ease_factor REAL DEFAULT 2.5")
        }
        if ("next_review_at" !in existingCols) {
            db.execSQL("ALTER TABLE vocab ADD COLUMN next_review_at INTEGER DEFAULT 0")
        }
        if ("last_reviewed_at" !in existingCols) {
            db.execSQL("ALTER TABLE vocab ADD COLUMN last_reviewed_at INTEGER DEFAULT 0")
        }
        // Sync existing mastered words to mastered stage
        db.execSQL("UPDATE vocab SET stage = ${SrsScheduler.MASTERED_STAGE} WHERE mastered = 1 AND stage = 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_vocab_due ON vocab(mastered, next_review_at)")
    }

    private fun migrateV1Contexts(db: SQLiteDatabase) {
        db.rawQuery(
            "SELECT id, context_sentence, author, created_at FROM vocab WHERE length(trim(context_sentence)) > 0",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val vocabId = c.getLong(0)
                val ctx = c.getString(1).orEmpty().trim()
                val author = c.getString(2).orEmpty().trim()
                val ts = c.getLong(3)
                if (ctx.isNotEmpty()) {
                    linkSentenceInternal(db, vocabId, ctx, author, ts)
                }
            }
        }
    }

    private fun normalizeSentenceKey(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase()

    private fun linkSentenceInternal(
        db: SQLiteDatabase,
        vocabId: Long,
        sentenceText: String,
        author: String,
        timestamp: Long
    ): Long {
        val cleaned = sentenceText.trim()
        val norm = normalizeSentenceKey(cleaned)
        var sentenceId = -1L

        db.rawQuery("SELECT id, author FROM sentences WHERE norm_text = ? LIMIT 1", arrayOf(norm)).use { c ->
            if (c.moveToFirst()) {
                sentenceId = c.getLong(0)
                val existingAuthor = c.getString(1).orEmpty()
                if (existingAuthor.isBlank() && author.isNotBlank()) {
                    val ucv = ContentValues().apply { put("author", author) }
                    db.update("sentences", ucv, "id = ?", arrayOf(sentenceId.toString()))
                }
            }
        }

        if (sentenceId < 0L) {
            val scv = ContentValues().apply {
                put("text", cleaned)
                put("norm_text", norm)
                put("author", author.trim())
                put("created_at", timestamp)
            }
            sentenceId = db.insertWithOnConflict("sentences", null, scv, SQLiteDatabase.CONFLICT_IGNORE)
            if (sentenceId < 0L) {
                db.rawQuery("SELECT id FROM sentences WHERE norm_text = ? LIMIT 1", arrayOf(norm)).use { c ->
                    if (c.moveToFirst()) sentenceId = c.getLong(0)
                }
            }
        }

        if (sentenceId > 0L && vocabId > 0L) {
            val lcv = ContentValues().apply {
                put("vocab_id", vocabId)
                put("sentence_id", sentenceId)
                put("created_at", timestamp)
            }
            db.insertWithOnConflict("vocab_sentences", null, lcv, SQLiteDatabase.CONFLICT_REPLACE)
        }
        return sentenceId
    }

    // ==================== SRS SPACED REPETITION ENGINE ====================

    /**
     * Records a user's flashcard rating and schedules the next review timestamp using
     * Ebbinghaus / SM-2 spaced repetition intervals.
     */
    fun recordReview(id: Long, rating: ReviewRating): VocabEntry? {
        val existing = findById(id) ?: return null
        val now = System.currentTimeMillis()
        val dayMs = 24L * 3600L * 1000L

        val newStage: Int
        val newEase: Float
        val newNextReviewAt: Long
        val newMastered: Boolean

        when (rating) {
            ReviewRating.FORGOT -> {
                newStage = 0
                newEase = (existing.easeFactor - 0.2f).coerceAtLeast(1.3f)
                newNextReviewAt = now // stays due until remembered
                newMastered = false
            }
            ReviewRating.GOOD -> {
                newStage = (existing.stage + 1).coerceAtMost(SrsScheduler.MASTERED_STAGE)
                newEase = (existing.easeFactor + 0.05f).coerceAtMost(3.0f)
                val intervalDays = SrsScheduler.computeIntervalDays(existing.stage, ReviewRating.GOOD)
                newNextReviewAt = if (newStage >= SrsScheduler.MASTERED_STAGE) {
                    now + 60L * dayMs
                } else {
                    startOfDayPlusDays(intervalDays)
                }
                newMastered = newStage >= SrsScheduler.MASTERED_STAGE
            }
        }

        val cv = ContentValues().apply {
            put("stage", newStage)
            put("ease_factor", newEase)
            put("next_review_at", newNextReviewAt)
            put("last_reviewed_at", now)
            put("mastered", if (newMastered) 1 else 0)
            put("updated_at", now)
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("vocab", cv, "id = ?", arrayOf(id.toString()))
            if (rating == ReviewRating.GOOD) {
                incrementTodayReviewLog(db)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return findById(id)
    }

    fun restoreReviewSnapshot(entryBefore: VocabEntry, decrementTodayLog: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("stage", entryBefore.stage)
            put("ease_factor", entryBefore.easeFactor)
            put("next_review_at", entryBefore.nextReviewAt)
            put("last_reviewed_at", entryBefore.lastReviewedAt)
            put("mastered", if (entryBefore.mastered) 1 else 0)
            put("updated_at", entryBefore.updatedAt)
        }
        db.beginTransaction()
        try {
            db.update("vocab", cv, "id = ?", arrayOf(entryBefore.id.toString()))
            if (decrementTodayLog) {
                db.execSQL(
                    "UPDATE review_log SET reviewed_count = MAX(0, reviewed_count - 1) WHERE day_key = ?",
                    arrayOf(todayKey())
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun startOfDayPlusDays(days: Int): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, days)
        cal.set(Calendar.HOUR_OF_DAY, 4) // 4 AM next review day reset
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun todayKey(): String = LocalDate.now().format(dayFmt)

    private fun incrementTodayReviewLog(db: SQLiteDatabase = writableDatabase) {
        val key = todayKey()
        db.execSQL(
            """
            INSERT INTO review_log (day_key, reviewed_count) VALUES (?, 1)
            ON CONFLICT(day_key) DO UPDATE SET reviewed_count = reviewed_count + 1
            """.trimIndent(),
            arrayOf(key)
        )
    }

    fun getReviewedTodayCount(): Int {
        readableDatabase.rawQuery(
            "SELECT reviewed_count FROM review_log WHERE day_key = ? LIMIT 1",
            arrayOf(todayKey())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getStudyStreakDays(): Int {
        val reviewedDays = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT day_key FROM review_log WHERE reviewed_count > 0",
            null
        ).use { c ->
            while (c.moveToNext()) reviewedDays.add(c.getString(0))
        }
        if (reviewedDays.isEmpty()) return 0

        var cursorDay = LocalDate.now()
        var streak = 0
        // If user hasn't reviewed today yet, still count streak ending yesterday
        if (cursorDay.format(dayFmt) !in reviewedDays) {
            cursorDay = cursorDay.minusDays(1)
        }
        while (cursorDay.format(dayFmt) in reviewedDays) {
            streak++
            cursorDay = cursorDay.minusDays(1)
        }
        return streak
    }

    fun getDueCountNow(): Int {
        val now = System.currentTimeMillis()
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM vocab WHERE mastered = 0 AND next_review_at <= ?",
            arrayOf(now.toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getTodaySummary(dailyLimit: Int): TodayReviewSummary {
        return TodayReviewSummary(
            dueTotal = getDueCountNow(),
            reviewedToday = getReviewedTodayCount(),
            dailyLimit = dailyLimit,
            streakDays = getStudyStreakDays()
        )
    }

    /**
     * Queries today's scientifically capped SRS queue:
     *  - Respects dailyLimit + extraBonus minus already reviewedToday
     *  - Prioritizes overdue scheduled reviews (stage > 0) before new words (stage = 0)
     *  - Within same bucket, prioritizes higher lookup_count (words you repeatedly stumbled on in X)
     */
    fun queryTodayReviewQueue(dailyLimit: Int, extraBonus: Int = 0): List<VocabEntry> {
        val reviewedToday = getReviewedTodayCount()
        val remainingQuota = if (dailyLimit <= 0) {
            200
        } else {
            (dailyLimit + extraBonus - reviewedToday).coerceAtLeast(0)
        }
        if (remainingQuota <= 0) return emptyList()

        val now = System.currentTimeMillis()
        val baseList = mutableListOf<VocabEntry>()
        readableDatabase.rawQuery(
            """
            SELECT * FROM vocab
            WHERE mastered = 0 AND next_review_at <= ?
            ORDER BY (CASE WHEN stage > 0 THEN 0 ELSE 1 END) ASC,
                     next_review_at ASC,
                     lookup_count DESC,
                     updated_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(now.toString(), remainingQuota.toString())
        ).use { c ->
            while (c.moveToNext()) {
                baseList.add(readEntry(c))
            }
        }
        return attachSentencesToWords(baseList)
    }

    // ==================== STANDARD CRUD & QUERIES ====================

    fun findByWord(word: String): VocabEntry? {
        val base = readableDatabase.rawQuery(
            "SELECT * FROM vocab WHERE word = ? COLLATE NOCASE LIMIT 1",
            arrayOf(word.trim())
        ).use { c ->
            if (c.moveToFirst()) readEntry(c) else null
        } ?: return null
        return attachSentencesToWords(listOf(base)).first()
    }

    fun findById(id: Long): VocabEntry? {
        val base = readableDatabase.rawQuery(
            "SELECT * FROM vocab WHERE id = ? LIMIT 1",
            arrayOf(id.toString())
        ).use { c ->
            if (c.moveToFirst()) readEntry(c) else null
        } ?: return null
        return attachSentencesToWords(listOf(base)).first()
    }

    fun getLinkedWordsForSentenceText(sentenceText: String): List<LinkedWordBrief> {
        val norm = normalizeSentenceKey(sentenceText)
        if (norm.isEmpty()) return emptyList()
        val list = mutableListOf<LinkedWordBrief>()
        readableDatabase.rawQuery(
            """
            SELECT v.id, v.word, v.phonetic, v.translation, v.mastered
            FROM vocab v
            INNER JOIN vocab_sentences vs ON v.id = vs.vocab_id
            INNER JOIN sentences s ON s.id = vs.sentence_id
            WHERE s.norm_text = ?
            ORDER BY vs.created_at ASC
            """.trimIndent(),
            arrayOf(norm)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    LinkedWordBrief(
                        vocabId = c.getLong(0),
                        word = c.getString(1).orEmpty(),
                        phonetic = c.getString(2).orEmpty(),
                        translation = c.getString(3).orEmpty(),
                        mastered = c.getInt(4) == 1
                    )
                )
            }
        }
        return list
    }

    fun upsertLookup(
        word: String,
        phonetic: String,
        translation: String,
        tags: String,
        contextSentence: String,
        author: String
    ): VocabEntry {
        val cleanWord = word.trim().take(120)
        val cleanCtx = TextSanitizer.cleanSentence(contextSentence)
        val cleanAuthor = author.trim().take(60)
        val now = System.currentTimeMillis()
        val db = writableDatabase

        var vocabId = -1L
        db.beginTransaction()
        try {
            val existing = db.rawQuery(
                "SELECT * FROM vocab WHERE word = ? COLLATE NOCASE LIMIT 1",
                arrayOf(cleanWord)
            ).use { c ->
                if (c.moveToFirst()) readEntry(c) else null
            }

            if (existing != null) {
                val newContext = if (cleanCtx.isNotBlank()) cleanCtx else existing.contextSentence
                val newAuthor = if (cleanAuthor.isNotBlank()) cleanAuthor else existing.author
                val newPhonetic = if (phonetic.isNotBlank()) phonetic else existing.phonetic
                val newTranslation = if (translation.isNotBlank()) translation else existing.translation
                val newTags = if (tags.isNotBlank()) tags else existing.tags
                val newCount = existing.lookupCount + 1

                val cv = ContentValues().apply {
                    put("phonetic", newPhonetic)
                    put("translation", newTranslation)
                    put("tags", newTags)
                    put("context_sentence", newContext)
                    put("author", newAuthor)
                    put("lookup_count", newCount)
                    // Looking up a previously mastered word again brings it back into active review!
                    if (existing.mastered) {
                        put("mastered", 0)
                        put("stage", 0)
                        put("next_review_at", now)
                    }
                    put("updated_at", now)
                }
                db.update("vocab", cv, "id = ?", arrayOf(existing.id.toString()))
                vocabId = existing.id
            } else {
                val cv = ContentValues().apply {
                    put("word", cleanWord)
                    put("phonetic", phonetic)
                    put("translation", translation)
                    put("tags", tags)
                    put("context_sentence", cleanCtx)
                    put("author", cleanAuthor)
                    put("ai_note", "")
                    put("user_note", "")
                    put("lookup_count", 1)
                    put("mastered", 0)
                    put("stage", 0)
                    put("ease_factor", 2.5f)
                    put("next_review_at", 0L)
                    put("last_reviewed_at", 0L)
                    put("created_at", now)
                    put("updated_at", now)
                }
                vocabId = db.insert("vocab", null, cv)
            }

            if (cleanCtx.isNotBlank() && vocabId > 0L) {
                linkSentenceInternal(db, vocabId, cleanCtx, cleanAuthor, now)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return findById(vocabId) ?: VocabEntry(
            id = vocabId,
            word = cleanWord,
            phonetic = phonetic,
            translation = translation,
            tags = tags,
            contextSentence = cleanCtx,
            author = cleanAuthor,
            lookupCount = 1,
            createdAt = now,
            updatedAt = now
        )
    }

    fun updateAiNote(word: String, aiNote: String) {
        val cv = ContentValues().apply {
            put("ai_note", aiNote.trim())
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("vocab", cv, "word = ? COLLATE NOCASE", arrayOf(word.trim()))
    }

    fun updateUserNote(id: Long, userNote: String) {
        val cv = ContentValues().apply {
            put("user_note", userNote.trim())
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("vocab", cv, "id = ?", arrayOf(id.toString()))
    }

    fun setMastered(id: Long, mastered: Boolean) {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("mastered", if (mastered) 1 else 0)
            put("stage", if (mastered) SrsScheduler.MASTERED_STAGE else 0)
            put("next_review_at", if (mastered) now + 60L * 24L * 3600L * 1000L else 0L)
            put("updated_at", now)
        }
        writableDatabase.update("vocab", cv, "id = ?", arrayOf(id.toString()))
    }

    fun deleteById(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("vocab_sentences", "vocab_id = ?", arrayOf(id.toString()))
            db.delete("vocab", "id = ?", arrayOf(id.toString()))
            cleanupOrphanSentences(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteByWord(word: String) {
        val existing = findByWord(word) ?: return
        deleteById(existing.id)
    }

    private fun cleanupOrphanSentences(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM sentences WHERE id NOT IN (SELECT DISTINCT sentence_id FROM vocab_sentences)"
        )
    }

    fun query(filter: VocabFilter = VocabFilter.ALL, search: String = ""): List<VocabEntry> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()

        when (filter) {
            VocabFilter.ALL -> Unit
            VocabFilter.LEARNING -> where.add("v.mastered = 0")
            VocabFilter.MASTERED -> where.add("v.mastered = 1")
            VocabFilter.FREQUENT -> where.add("v.lookup_count >= 2")
            VocabFilter.WITH_CONTEXT -> where.add(
                "(length(trim(v.context_sentence)) > 0 OR EXISTS (SELECT 1 FROM vocab_sentences vs WHERE vs.vocab_id = v.id))"
            )
        }

        val q = search.trim()
        if (q.isNotEmpty()) {
            where.add(
                "(v.word LIKE ? OR v.translation LIKE ? OR v.context_sentence LIKE ? OR v.author LIKE ? " +
                    "OR EXISTS (SELECT 1 FROM vocab_sentences vs INNER JOIN sentences s ON s.id = vs.sentence_id " +
                    "WHERE vs.vocab_id = v.id AND (s.text LIKE ? OR s.author LIKE ?)))"
            )
            val like = "%$q%"
            repeat(6) { args.add(like) }
        }

        val whereSql = if (where.isEmpty()) "" else "WHERE " + where.joinToString(" AND ")
        val orderSql = if (filter == VocabFilter.FREQUENT) {
            "ORDER BY v.lookup_count DESC, v.updated_at DESC"
        } else {
            "ORDER BY v.updated_at DESC"
        }

        val baseList = mutableListOf<VocabEntry>()
        readableDatabase.rawQuery("SELECT v.* FROM vocab v $whereSql $orderSql", args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                baseList.add(readEntry(c))
            }
        }
        return attachSentencesToWords(baseList)
    }

    fun querySentences(search: String = ""): List<SentenceItem> {
        val db = readableDatabase
        val q = search.trim()
        val whereSql = if (q.isEmpty()) "" else {
            "WHERE s.text LIKE ? OR s.author LIKE ? OR EXISTS (" +
                "SELECT 1 FROM vocab_sentences vs2 INNER JOIN vocab v2 ON v2.id = vs2.vocab_id " +
                "WHERE vs2.sentence_id = s.id AND (v2.word LIKE ? OR v2.translation LIKE ?))"
        }
        val args = if (q.isEmpty()) emptyArray() else arrayOf("%$q%", "%$q%", "%$q%", "%$q%")

        val sentences = mutableListOf<SentenceItem>()
        db.rawQuery(
            """
            SELECT s.id, s.text, s.author, s.created_at
            FROM sentences s
            $whereSql
            ORDER BY s.created_at DESC
            """.trimIndent(),
            args
        ).use { c ->
            while (c.moveToNext()) {
                sentences.add(
                    SentenceItem(
                        id = c.getLong(0),
                        text = c.getString(1).orEmpty(),
                        author = c.getString(2).orEmpty(),
                        createdAt = c.getLong(3)
                    )
                )
            }
        }
        if (sentences.isEmpty()) return emptyList()

        val wordsBySentence = loadWordsBySentenceIds(sentences.map { it.id })
        return sentences.map { s -> s.copy(linkedWords = wordsBySentence[s.id].orEmpty()) }
    }

    private fun attachSentencesToWords(words: List<VocabEntry>): List<VocabEntry> {
        if (words.isEmpty()) return emptyList()
        val db = readableDatabase
        val rawMap = HashMap<Long, MutableList<SentenceItem>>()
        val allSentenceIds = LinkedHashSet<Long>()

        // Chunk IN (...) batches below SQLite's 999 bind-parameter limit so 1,000+ word vocabularies never crash
        for (chunk in words.map { it.id }.chunked(400)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val idArgs = chunk.map { it.toString() }.toTypedArray()
            db.rawQuery(
                """
                SELECT vs.vocab_id, s.id, s.text, s.author, s.created_at
                FROM vocab_sentences vs
                INNER JOIN sentences s ON s.id = vs.sentence_id
                WHERE vs.vocab_id IN ($placeholders)
                ORDER BY vs.created_at DESC
                """.trimIndent(),
                idArgs
            ).use { c ->
                while (c.moveToNext()) {
                    val vid = c.getLong(0)
                    val sid = c.getLong(1)
                    allSentenceIds.add(sid)
                    val item = SentenceItem(
                        id = sid,
                        text = c.getString(2).orEmpty(),
                        author = c.getString(3).orEmpty(),
                        createdAt = c.getLong(4)
                    )
                    rawMap.getOrPut(vid) { mutableListOf() }.add(item)
                }
            }
        }

        val wordsBySentence = if (allSentenceIds.isNotEmpty()) {
            loadWordsBySentenceIds(allSentenceIds.toList())
        } else {
            emptyMap()
        }

        return words.map { w ->
            val attached = rawMap[w.id].orEmpty().map { s ->
                s.copy(linkedWords = wordsBySentence[s.id].orEmpty())
            }
            val primaryText = attached.firstOrNull()?.text ?: w.contextSentence
            val primaryAuthor = attached.firstOrNull()?.author?.ifBlank { w.author } ?: w.author
            w.copy(
                contextSentence = primaryText,
                author = primaryAuthor,
                sentences = attached
            )
        }
    }

    private fun loadWordsBySentenceIds(sentenceIds: List<Long>): Map<Long, List<LinkedWordBrief>> {
        if (sentenceIds.isEmpty()) return emptyMap()
        val result = HashMap<Long, MutableList<LinkedWordBrief>>()
        val db = readableDatabase
        for (chunk in sentenceIds.chunked(400)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            db.rawQuery(
                """
                SELECT vs.sentence_id, v.id, v.word, v.phonetic, v.translation, v.mastered
                FROM vocab_sentences vs
                INNER JOIN vocab v ON v.id = vs.vocab_id
                WHERE vs.sentence_id IN ($placeholders)
                ORDER BY vs.created_at ASC
                """.trimIndent(),
                args
            ).use { c ->
                while (c.moveToNext()) {
                    val sid = c.getLong(0)
                    result.getOrPut(sid) { mutableListOf() }.add(
                        LinkedWordBrief(
                            vocabId = c.getLong(1),
                            word = c.getString(2).orEmpty(),
                            phonetic = c.getString(3).orEmpty(),
                            translation = c.getString(4).orEmpty(),
                            mastered = c.getInt(5) == 1
                        )
                    )
                }
            }
        }
        return result
    }

    fun getStats(): VocabStats {
        var total = 0
        var mastered = 0
        var withCtx = 0
        var sentenceCount = 0
        readableDatabase.rawQuery(
            """
            SELECT COUNT(*),
                   SUM(CASE WHEN mastered = 1 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN length(trim(context_sentence)) > 0 THEN 1 ELSE 0 END)
            FROM vocab
            """.trimIndent(),
            null
        ).use { c ->
            if (c.moveToFirst()) {
                total = c.getInt(0)
                mastered = c.getInt(1)
                withCtx = c.getInt(2)
            }
        }
        readableDatabase.rawQuery("SELECT COUNT(*) FROM sentences", null).use { c ->
            if (c.moveToFirst()) sentenceCount = c.getInt(0)
        }
        val dueNow = getDueCountNow()
        return VocabStats(
            total = total,
            learning = (total - mastered).coerceAtLeast(0),
            mastered = mastered,
            withContext = withCtx,
            sentenceCount = sentenceCount,
            dueNow = dueNow
        )
    }

    private fun readEntry(c: android.database.Cursor): VocabEntry {
        val stageIdx = c.getColumnIndex("stage")
        val easeIdx = c.getColumnIndex("ease_factor")
        val nextIdx = c.getColumnIndex("next_review_at")
        val lastIdx = c.getColumnIndex("last_reviewed_at")
        return VocabEntry(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            word = c.getString(c.getColumnIndexOrThrow("word")).orEmpty(),
            phonetic = c.getString(c.getColumnIndexOrThrow("phonetic")).orEmpty(),
            translation = c.getString(c.getColumnIndexOrThrow("translation")).orEmpty(),
            tags = c.getString(c.getColumnIndexOrThrow("tags")).orEmpty(),
            contextSentence = c.getString(c.getColumnIndexOrThrow("context_sentence")).orEmpty(),
            author = c.getString(c.getColumnIndexOrThrow("author")).orEmpty(),
            aiNote = c.getString(c.getColumnIndexOrThrow("ai_note")).orEmpty(),
            userNote = c.getString(c.getColumnIndexOrThrow("user_note")).orEmpty(),
            lookupCount = c.getInt(c.getColumnIndexOrThrow("lookup_count")),
            mastered = c.getInt(c.getColumnIndexOrThrow("mastered")) == 1,
            stage = if (stageIdx >= 0) c.getInt(stageIdx) else 0,
            easeFactor = if (easeIdx >= 0) c.getFloat(easeIdx) else 2.5f,
            nextReviewAt = if (nextIdx >= 0) c.getLong(nextIdx) else 0L,
            lastReviewedAt = if (lastIdx >= 0) c.getLong(lastIdx) else 0L,
            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
            updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
        )
    }
}
