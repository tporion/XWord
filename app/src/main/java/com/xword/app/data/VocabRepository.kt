package com.xword.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.xword.app.util.TextSanitizer
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class VocabFilter {
    ALL, LEARNING, MASTERED, FREQUENT, WITH_CONTEXT
}

data class DbSignature(
    val wordCount: Int,
    val maxUpdatedAt: Long,
    val sentenceCount: Int,
    val totalReviewed: Int
)

/**
 * SQLite vocabulary repository (v7):
 *  - Write-Ahead Logging (WAL) enabled for concurrent read/write smoothness
 *  - Many-to-Many Words <-> Tweet Sentences (`vocab`, `sentences`, `vocab_sentences`) with cached translations
 *  - Ebbinghaus / SM-2 Spaced Repetition fields (`stage`, `ease_factor`, `next_review_at`, `last_reviewed_at`)
 *  - Daily study log (`review_log`) unified on StudyDayClock (4:00 AM cutoff)
 *  - Commercial-scale indexes (`idx_vocab_updated`, `idx_vocab_due`, `idx_vocab_stage`, `idx_vocab_lookup`)
 *  - Automatic lossless migration from v1-v6
 */
class VocabRepository(context: Context) : SQLiteOpenHelper(context, "xword_vocab.db", null, 7) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        try {
            db.enableWriteAheadLogging()
        } catch (_: Throwable) {
        }
    }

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
        db.execSQL("CREATE INDEX idx_vocab_stage ON vocab(stage, next_review_at)")
        db.execSQL("CREATE INDEX idx_vocab_lookup ON vocab(lookup_count DESC, updated_at DESC)")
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
        if (oldVersion < 5) {
            cleanExistingBilingualSentencesSafe(db)
        }
        if (oldVersion < 6) {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_vocab_stage ON vocab(stage, next_review_at)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_vocab_lookup ON vocab(lookup_count DESC, updated_at DESC)")
        }
        if (oldVersion < 7) {
            addSentenceTranslationColumnsSafe(db)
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

    private fun cleanExistingBilingualSentencesSafe(db: SQLiteDatabase) {
        try {
            fun hasBilingualLines(raw: String): Boolean {
                val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
                if ('\n' !in normalized) return false
                return TextSanitizer.stripBilingualCjkLines(normalized) != normalized
            }

            // 1. Clean bilingual multi-line vocab.context_sentence entries
            val vocabUpdates = mutableListOf<Pair<Long, String>>()
            db.rawQuery(
                "SELECT id, word, context_sentence FROM vocab WHERE length(trim(context_sentence)) > 0",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val word = c.getString(1).orEmpty()
                    val raw = c.getString(2).orEmpty()
                    if (!hasBilingualLines(raw)) continue
                    val cleaned = TextSanitizer.extractFocusedEnglishSentence(raw, word)
                    if (cleaned.isNotEmpty() && cleaned != raw) {
                        vocabUpdates.add(id to cleaned)
                    }
                }
            }
            for ((id, cleaned) in vocabUpdates) {
                val cv = ContentValues().apply { put("context_sentence", cleaned) }
                db.update("vocab", cv, "id = ?", arrayOf(id.toString()))
            }

            // 2. Clean bilingual multi-line sentences.text entries (and norm_text safely when no collision)
            val sentRows = mutableListOf<Triple<Long, String, String>>()
            db.rawQuery("SELECT id, text, norm_text FROM sentences", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val raw = c.getString(1).orEmpty()
                    val oldNorm = c.getString(2).orEmpty()
                    if (hasBilingualLines(raw)) {
                        sentRows.add(Triple(id, raw, oldNorm))
                    }
                }
            }
            for ((id, raw, oldNorm) in sentRows) {
                val linkedWords = mutableListOf<String>()
                db.rawQuery(
                    """
                    SELECT v.word FROM vocab v
                    INNER JOIN vocab_sentences vs ON v.id = vs.vocab_id
                    WHERE vs.sentence_id = ?
                    """.trimIndent(),
                    arrayOf(id.toString())
                ).use { wc ->
                    while (wc.moveToNext()) {
                        linkedWords.add(wc.getString(0).orEmpty())
                    }
                }
                val cleaned = if (linkedWords.size == 1) {
                    TextSanitizer.extractFocusedEnglishSentence(raw, linkedWords[0])
                } else {
                    TextSanitizer.cleanSentence(TextSanitizer.stripBilingualCjkLines(raw))
                }
                if (cleaned.isNotEmpty() && cleaned != raw) {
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
                translation TEXT DEFAULT '',
                translation_source TEXT DEFAULT '',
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

    private fun addSentenceTranslationColumnsSafe(db: SQLiteDatabase) {
        val existingCols = HashSet<String>()
        db.rawQuery("PRAGMA table_info(sentences)", null).use { c ->
            while (c.moveToNext()) {
                existingCols.add(c.getString(1).lowercase(Locale.ROOT))
            }
        }
        if ("translation" !in existingCols) {
            db.execSQL("ALTER TABLE sentences ADD COLUMN translation TEXT DEFAULT ''")
        }
        if ("translation_source" !in existingCols) {
            db.execSQL("ALTER TABLE sentences ADD COLUMN translation_source TEXT DEFAULT ''")
        }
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
        timestamp: Long,
        translation: String = "",
        translationSource: String = ""
    ): Long {
        val cleaned = sentenceText.trim()
        val norm = normalizeSentenceKey(cleaned)
        val cleanTr = translation.trim()
        val cleanSrc = if (cleanTr.isNotEmpty()) translationSource.trim() else ""
        var sentenceId = -1L

        db.rawQuery(
            "SELECT id, author, translation FROM sentences WHERE norm_text = ? LIMIT 1",
            arrayOf(norm)
        ).use { c ->
            if (c.moveToFirst()) {
                sentenceId = c.getLong(0)
                val existingAuthor = c.getString(1).orEmpty()
                val existingTr = c.getString(2).orEmpty()
                val ucv = ContentValues()
                if (existingAuthor.isBlank() && author.isNotBlank()) {
                    ucv.put("author", author.trim())
                }
                if (existingTr.isBlank() && cleanTr.isNotEmpty()) {
                    ucv.put("translation", cleanTr)
                    ucv.put("translation_source", cleanSrc)
                }
                if (ucv.size() > 0) {
                    db.update("sentences", ucv, "id = ?", arrayOf(sentenceId.toString()))
                }
            }
        }

        if (sentenceId < 0L) {
            val scv = ContentValues().apply {
                put("text", cleaned)
                put("norm_text", norm)
                put("author", author.trim())
                put("translation", cleanTr)
                put("translation_source", cleanSrc)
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

    /**
     * Persists a sentence translation without touching `vocab.updated_at` so wordbook sorting
     * and review sync timestamps stay untouched.
     */
    fun updateSentenceTranslation(
        sentenceId: Long,
        sentenceText: String,
        vocabId: Long,
        translation: String,
        source: String
    ): Long {
        val cleanTr = translation.trim()
        if (cleanTr.isEmpty()) return sentenceId
        val cleanSrc = source.trim()
        val cleanedText = sentenceText.trim()
        val db = writableDatabase
        db.beginTransaction()
        try {
            var resolvedId = sentenceId
            if (resolvedId > 0L) {
                val cv = ContentValues().apply {
                    put("translation", cleanTr)
                    put("translation_source", cleanSrc)
                }
                val rows = db.update("sentences", cv, "id = ?", arrayOf(resolvedId.toString()))
                if (rows > 0) {
                    db.setTransactionSuccessful()
                    return resolvedId
                }
                resolvedId = -1L
            }
            if (cleanedText.isNotEmpty()) {
                val norm = normalizeSentenceKey(cleanedText)
                db.rawQuery("SELECT id FROM sentences WHERE norm_text = ? LIMIT 1", arrayOf(norm)).use { c ->
                    if (c.moveToFirst()) resolvedId = c.getLong(0)
                }
                if (resolvedId > 0L) {
                    val cv = ContentValues().apply {
                        put("translation", cleanTr)
                        put("translation_source", cleanSrc)
                    }
                    db.update("sentences", cv, "id = ?", arrayOf(resolvedId.toString()))
                } else {
                    resolvedId = linkSentenceInternal(
                        db = db,
                        vocabId = vocabId,
                        sentenceText = cleanedText,
                        author = "",
                        timestamp = System.currentTimeMillis(),
                        translation = cleanTr,
                        translationSource = cleanSrc
                    )
                }
            }
            db.setTransactionSuccessful()
            return resolvedId
        } finally {
            db.endTransaction()
        }
    }

    // ==================== SRS SPACED REPETITION ENGINE ====================

    /**
     * Records a user's flashcard rating and schedules the next review timestamp using
     * Ebbinghaus / SM-2 spaced repetition intervals unified on [StudyDayClock].
     */
    fun recordReview(id: Long, rating: ReviewRating): VocabEntry? =
        recordReviewWithDayKey(id, rating)?.first

    fun recordReviewWithDayKey(id: Long, rating: ReviewRating): Pair<VocabEntry, String>? {
        val existing = findById(id) ?: return null
        val now = System.currentTimeMillis()
        val dayMs = 24L * 3600L * 1000L
        val loggedDayKey = StudyDayClock.studyDayKey(now)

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
                    StudyDayClock.nextStudyDayEpochMs(intervalDays, now)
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
                incrementReviewLog(db, loggedDayKey)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val updated = findById(id) ?: return null
        return updated to (if (rating == ReviewRating.GOOD) loggedDayKey else "")
    }

    fun restoreReviewSnapshot(entryBefore: VocabEntry, decrementDayKey: String?) {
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
            if (!decrementDayKey.isNullOrBlank()) {
                db.execSQL(
                    "UPDATE review_log SET reviewed_count = MAX(0, reviewed_count - 1) WHERE day_key = ?",
                    arrayOf(decrementDayKey)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun incrementReviewLog(db: SQLiteDatabase, dayKey: String) {
        db.execSQL(
            """
            INSERT INTO review_log (day_key, reviewed_count) VALUES (?, 1)
            ON CONFLICT(day_key) DO UPDATE SET reviewed_count = reviewed_count + 1
            """.trimIndent(),
            arrayOf(dayKey)
        )
    }

    fun getDbSignature(): DbSignature {
        var wordCount = 0
        var maxUpdatedAt = 0L
        var sentenceCount = 0
        var totalReviewed = 0
        val db = readableDatabase
        db.rawQuery("SELECT COUNT(*), COALESCE(MAX(updated_at), 0) FROM vocab", null).use { c ->
            if (c.moveToFirst()) {
                wordCount = c.getInt(0)
                maxUpdatedAt = c.getLong(1)
            }
        }
        db.rawQuery("SELECT COUNT(*) FROM sentences", null).use { c ->
            if (c.moveToFirst()) sentenceCount = c.getInt(0)
        }
        db.rawQuery("SELECT COALESCE(SUM(reviewed_count), 0) FROM review_log", null).use { c ->
            if (c.moveToFirst()) totalReviewed = c.getInt(0)
        }
        return DbSignature(wordCount, maxUpdatedAt, sentenceCount, totalReviewed)
    }

    fun getReviewedTodayCount(nowMs: Long = System.currentTimeMillis()): Int {
        readableDatabase.rawQuery(
            "SELECT reviewed_count FROM review_log WHERE day_key = ? LIMIT 1",
            arrayOf(StudyDayClock.studyDayKey(nowMs))
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getAllReviewLogs(): List<BackupReviewDay> {
        val list = mutableListOf<BackupReviewDay>()
        readableDatabase.rawQuery(
            "SELECT day_key, reviewed_count FROM review_log WHERE reviewed_count > 0 ORDER BY day_key ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(BackupReviewDay(dayKey = c.getString(0), reviewedCount = c.getInt(1)))
            }
        }
        return list
    }

    fun getStudyStreakDays(nowMs: Long = System.currentTimeMillis()): Int {
        val reviewedDays = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT day_key FROM review_log WHERE reviewed_count > 0",
            null
        ).use { c ->
            while (c.moveToNext()) reviewedDays.add(c.getString(0))
        }
        if (reviewedDays.isEmpty()) return 0

        var cursorDay = StudyDayClock.studyDate(nowMs)
        var streak = 0
        if (StudyDayClock.dayKeyOf(cursorDay) !in reviewedDays) {
            cursorDay = cursorDay.minusDays(1)
        }
        while (StudyDayClock.dayKeyOf(cursorDay) in reviewedDays) {
            streak++
            cursorDay = cursorDay.minusDays(1)
        }
        return streak
    }

    fun getDueCountNow(nowMs: Long = System.currentTimeMillis()): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM vocab WHERE mastered = 0 AND next_review_at <= ?",
            arrayOf(nowMs.toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun getNextUpcomingLabel(nowMs: Long = System.currentTimeMillis()): String {
        val today = StudyDayClock.studyDate(nowMs)
        var earliest: java.time.LocalDate? = null
        var earliestCount = 0
        readableDatabase.rawQuery(
            "SELECT next_review_at FROM vocab WHERE mastered = 0 AND next_review_at > ?",
            arrayOf(nowMs.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val ts = c.getLong(0)
                if (ts > nowMs) {
                    val d = StudyDayClock.studyDate(ts)
                    if (earliest == null || d.isBefore(earliest)) {
                        earliest = d
                        earliestCount = 1
                    } else if (d == earliest) {
                        earliestCount++
                    }
                }
            }
        }
        val minDate = earliest ?: return ""
        val deltaDays = ChronoUnit.DAYS.between(today, minDate).toInt()
        val whenLabel = when {
            deltaDays <= 0 -> "今天稍后"
            deltaDays == 1 -> "明天"
            deltaDays == 2 -> "后天"
            else -> "${deltaDays}天后"
        }
        return "$whenLabel $earliestCount 词"
    }

    fun getTodaySummary(dailyLimit: Int): TodayReviewSummary {
        val now = System.currentTimeMillis()
        val due = getDueCountNow(now)
        return TodayReviewSummary(
            dueTotal = due,
            reviewedToday = getReviewedTodayCount(now),
            dailyLimit = dailyLimit,
            streakDays = getStudyStreakDays(now),
            nextUpcomingLabel = if (due == 0) getNextUpcomingLabel(now) else ""
        )
    }

    /**
     * Queries today's scientifically capped SRS queue:
     *  - Respects dailyLimit + extraBonus minus already reviewedToday
     *  - Prioritizes overdue scheduled reviews (stage > 0) before new words (stage = 0)
     *  - Within same bucket, prioritizes higher lookup_count (words you repeatedly stumbled on in X)
     */
    fun queryTodayReviewQueue(dailyLimit: Int, extraBonus: Int = 0): List<VocabEntry> {
        val now = System.currentTimeMillis()
        val reviewedToday = getReviewedTodayCount(now)
        val remainingQuota = if (dailyLimit <= 0) {
            200
        } else {
            (dailyLimit + extraBonus - reviewedToday).coerceAtLeast(0)
        }
        if (remainingQuota <= 0) return emptyList()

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

    /**
     * Returns unmastered words for free practice mode ("自由巩固") without modifying SRS intervals.
     */
    fun queryPracticeQueue(limit: Int = 20): List<VocabEntry> {
        val safeLimit = limit.coerceIn(1, 50)
        val baseList = mutableListOf<VocabEntry>()
        readableDatabase.rawQuery(
            """
            SELECT * FROM vocab
            WHERE mastered = 0
            ORDER BY next_review_at ASC, stage ASC, lookup_count DESC, updated_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(safeLimit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                baseList.add(readEntry(c))
            }
        }
        return attachSentencesToWords(baseList)
    }

    /**
     * Lightweight summary scan optimized for 5,000+ word lists, search, and curve charts
     * without materializing full sentence graphs.
     */
    fun queryAllSummaries(): List<VocabSummary> {
        val list = mutableListOf<VocabSummary>()
        readableDatabase.rawQuery(
            """
            SELECT v.id, v.word, v.phonetic, v.translation, v.context_sentence,
                   COALESCE(sc.cnt, 0), v.lookup_count, v.mastered, v.stage,
                   v.ease_factor, v.next_review_at, v.last_reviewed_at,
                   v.created_at, v.updated_at
            FROM vocab v
            LEFT JOIN (
                SELECT vocab_id, COUNT(*) AS cnt
                FROM vocab_sentences
                GROUP BY vocab_id
            ) sc ON sc.vocab_id = v.id
            ORDER BY v.updated_at DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                val ctx = c.getString(4).orEmpty()
                val scnt = c.getInt(5)
                list.add(
                    VocabSummary(
                        id = c.getLong(0),
                        word = c.getString(1).orEmpty(),
                        phonetic = c.getString(2).orEmpty(),
                        translation = c.getString(3).orEmpty(),
                        contextSentence = ctx,
                        sentenceCount = if (scnt > 0) scnt else if (ctx.isNotBlank()) 1 else 0,
                        lookupCount = c.getInt(6),
                        mastered = c.getInt(7) == 1,
                        stage = c.getInt(8),
                        easeFactor = c.getFloat(9),
                        nextReviewAt = c.getLong(10),
                        lastReviewedAt = c.getLong(11),
                        createdAt = c.getLong(12),
                        updatedAt = c.getLong(13)
                    )
                )
            }
        }
        return list
    }

    /**
     * Builds the full Memory Curve & Forecast snapshot from lightweight summaries in one O(N) pass.
     */
    fun getMemoryCurveData(summaries: List<VocabSummary>? = null): MemoryCurveData {
        val now = System.currentTimeMillis()
        val today = StudyDayClock.studyDate(now)
        val words = summaries ?: queryAllSummaries()
        val logMap = HashMap<String, Int>()
        val minKey = StudyDayClock.dayKeyOf(today.minusDays(13))
        readableDatabase.rawQuery(
            "SELECT day_key, reviewed_count FROM review_log WHERE day_key >= ?",
            arrayOf(minKey)
        ).use { c ->
            while (c.moveToNext()) {
                logMap[c.getString(0)] = c.getInt(1)
            }
        }
        val todayKey = StudyDayClock.dayKeyOf(today)
        return WordbookOrganizer.aggregateMemoryCurve(
            summaries = words,
            reviewLogByDay = logMap,
            reviewedToday = logMap[todayKey] ?: 0,
            streakDays = getStudyStreakDays(now),
            nowMs = now
        )
    }

    /**
     * Atomically imports a parsed [VocabBackupData] with lossless smart merge:
     * - Existing words keep higher SRS stage / lookupCount and preserve non-empty notes
     * - Linked sentences are merged without duplicates
     * - review_log takes MAX(existing, imported) per day
     */
    fun importBackup(backup: VocabBackupData): ImportBackupResult {
        val db = writableDatabase
        var addedWords = 0
        var mergedWords = 0
        var skippedInvalid = 0
        var mergedDays = 0

        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            for (rec in backup.words) {
                val cleanWord = rec.word.trim().take(120)
                if (cleanWord.isEmpty()) {
                    skippedInvalid++
                    continue
                }

                val existing = db.rawQuery(
                    "SELECT * FROM vocab WHERE word = ? COLLATE NOCASE LIMIT 1",
                    arrayOf(cleanWord)
                ).use { c ->
                    if (c.moveToFirst()) readEntry(c) else null
                }

                val vocabId: Long
                if (existing != null) {
                    val keepImportedSrs = rec.stage > existing.stage ||
                        (rec.stage == existing.stage && rec.lastReviewedAt > existing.lastReviewedAt)
                    val finalStage = if (keepImportedSrs) rec.stage else existing.stage
                    val finalMastered = existing.mastered || rec.mastered || finalStage >= SrsScheduler.MASTERED_STAGE
                    val finalEase = if (keepImportedSrs) rec.easeFactor else existing.easeFactor
                    val finalNext = if (keepImportedSrs) rec.nextReviewAt else existing.nextReviewAt
                    val finalLast = maxOf(existing.lastReviewedAt, rec.lastReviewedAt)

                    val cv = ContentValues().apply {
                        put("phonetic", existing.phonetic.ifBlank { rec.phonetic })
                        put("translation", existing.translation.ifBlank { rec.translation })
                        put("tags", existing.tags.ifBlank { rec.tags })
                        put("context_sentence", existing.contextSentence.ifBlank { rec.contextSentence })
                        put("ai_note", existing.aiNote.ifBlank { rec.aiNote })
                        put("user_note", existing.userNote.ifBlank { rec.userNote })
                        put("lookup_count", maxOf(existing.lookupCount, rec.lookupCount))
                        put("mastered", if (finalMastered) 1 else 0)
                        put("stage", if (finalMastered) SrsScheduler.MASTERED_STAGE else finalStage)
                        put("ease_factor", finalEase)
                        put("next_review_at", finalNext)
                        put("last_reviewed_at", finalLast)
                        put("updated_at", maxOf(existing.updatedAt, rec.updatedAt))
                    }
                    db.update("vocab", cv, "id = ?", arrayOf(existing.id.toString()))
                    vocabId = existing.id
                    mergedWords++
                } else {
                    val createdAt = if (rec.createdAt > 0L) rec.createdAt else now
                    val updatedAt = if (rec.updatedAt > 0L) rec.updatedAt else createdAt
                    val cv = ContentValues().apply {
                        put("word", cleanWord)
                        put("phonetic", rec.phonetic)
                        put("translation", rec.translation)
                        put("tags", rec.tags)
                        put("context_sentence", rec.contextSentence)
                        put("author", "")
                        put("ai_note", rec.aiNote)
                        put("user_note", rec.userNote)
                        put("lookup_count", rec.lookupCount.coerceAtLeast(1))
                        put("mastered", if (rec.mastered) 1 else 0)
                        put("stage", rec.stage.coerceIn(0, SrsScheduler.MASTERED_STAGE))
                        put("ease_factor", rec.easeFactor.coerceIn(1.3f, 3.0f))
                        put("next_review_at", rec.nextReviewAt)
                        put("last_reviewed_at", rec.lastReviewedAt)
                        put("created_at", createdAt)
                        put("updated_at", updatedAt)
                    }
                    vocabId = db.insert("vocab", null, cv)
                    if (vocabId > 0L) addedWords++
                }

                if (vocabId > 0L) {
                    val allSentences = LinkedHashSet<String>()
                    rec.sentences.forEach { s -> if (s.isNotBlank()) allSentences.add(s) }
                    if (rec.contextSentence.isNotBlank()) allSentences.add(rec.contextSentence)
                    for (sentence in allSentences) {
                        val cachedTr = backup.sentenceTranslations[sentence].orEmpty()
                        linkSentenceInternal(
                            db = db,
                            vocabId = vocabId,
                            sentenceText = sentence,
                            author = "",
                            timestamp = maxOf(rec.updatedAt, now),
                            translation = cachedTr,
                            translationSource = ""
                        )
                    }
                }
            }

            for (log in backup.reviewLogs) {
                if (log.dayKey.isBlank() || log.reviewedCount <= 0) continue
                db.execSQL(
                    """
                    INSERT INTO review_log (day_key, reviewed_count) VALUES (?, ?)
                    ON CONFLICT(day_key) DO UPDATE SET reviewed_count = MAX(reviewed_count, excluded.reviewed_count)
                    """.trimIndent(),
                    arrayOf(log.dayKey, log.reviewedCount.toString())
                )
                mergedDays++
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return ImportBackupResult(
            addedWords = addedWords,
            mergedWords = mergedWords,
            skippedInvalid = skippedInvalid,
            mergedReviewDays = mergedDays
        )
    }

    /**
     * One-time safe normalization of existing sentence-initial capitalized words
     * (e.g., "Literally" -> "literally") using the offline 307k dictionary as authority.
     */
    fun normalizeSavedWordCasings(offlineDict: OfflineDictDb): Int {
        val db = writableDatabase
        val candidates = mutableListOf<Pair<Long, String>>()
        db.rawQuery("SELECT id, word FROM vocab", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val word = c.getString(1).orEmpty()
                if (word.length >= 2 && word[0] in 'A'..'Z' && word.indexOf(' ') < 0 &&
                    word.drop(1).all { it in 'a'..'z' || it == '\'' || it == '-' }
                ) {
                    val normalized = offlineDict.normalizeWordCasing(word)
                    if (normalized.isNotEmpty() && normalized != word && normalized.equals(word, ignoreCase = true)) {
                        candidates.add(id to normalized)
                    }
                }
            }
        }
        if (candidates.isEmpty()) return 0
        var updated = 0
        db.beginTransaction()
        try {
            for ((id, normalized) in candidates) {
                val cv = ContentValues().apply { put("word", normalized) }
                updated += db.update("vocab", cv, "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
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
        author: String,
        aiNote: String = ""
    ): VocabEntry {
        val cleanWord = word.trim().take(120)
        val cleanCtx = TextSanitizer.cleanSentence(contextSentence)
        val cleanAuthor = author.trim().take(60)
        val cleanAiNote = aiNote.trim()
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
                    if (cleanAiNote.isNotBlank()) {
                        put("ai_note", cleanAiNote)
                    }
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
                    put("ai_note", cleanAiNote)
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
            aiNote = cleanAiNote,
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

    fun setMasteredBatch(ids: Collection<Long>, mastered: Boolean): Int {
        if (ids.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("mastered", if (mastered) 1 else 0)
            put("stage", if (mastered) SrsScheduler.MASTERED_STAGE else 0)
            put("next_review_at", if (mastered) now + 60L * 24L * 3600L * 1000L else 0L)
            put("updated_at", now)
        }
        var updated = 0
        db.beginTransaction()
        try {
            for (chunk in ids.distinct().chunked(400)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = chunk.map { it.toString() }.toTypedArray()
                updated += db.update("vocab", cv, "id IN ($placeholders)", args)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updated
    }

    fun deleteById(id: Long) {
        deleteByIdsWithBackup(listOf(id))
    }

    fun deleteByIdsWithBackup(ids: Collection<Long>): List<VocabEntry> {
        val uniqueIds = ids.distinct()
        if (uniqueIds.isEmpty()) return emptyList()
        val db = writableDatabase
        val baseBackups = mutableListOf<VocabEntry>()
        for (chunk in uniqueIds.chunked(400)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            db.rawQuery("SELECT * FROM vocab WHERE id IN ($placeholders)", args).use { c ->
                while (c.moveToNext()) {
                    baseBackups.add(readEntry(c))
                }
            }
        }
        val fullBackups = attachSentencesToWords(baseBackups)

        db.beginTransaction()
        try {
            for (chunk in uniqueIds.chunked(400)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = chunk.map { it.toString() }.toTypedArray()
                db.delete("vocab_sentences", "vocab_id IN ($placeholders)", args)
                db.delete("vocab", "id IN ($placeholders)", args)
            }
            cleanupOrphanSentences(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return fullBackups
    }

    fun restoreDeletedEntries(entries: Collection<VocabEntry>): Int {
        if (entries.isEmpty()) return 0
        val db = writableDatabase
        var restored = 0
        db.beginTransaction()
        try {
            for (e in entries) {
                val existsSameWord = db.rawQuery(
                    "SELECT id FROM vocab WHERE word = ? COLLATE NOCASE LIMIT 1",
                    arrayOf(e.word.trim())
                ).use { it.moveToFirst() }
                if (existsSameWord) continue

                val cv = ContentValues().apply {
                    if (e.id > 0L) put("id", e.id)
                    put("word", e.word.trim().take(120))
                    put("phonetic", e.phonetic)
                    put("translation", e.translation)
                    put("tags", e.tags)
                    put("context_sentence", e.contextSentence)
                    put("author", e.author)
                    put("ai_note", e.aiNote)
                    put("user_note", e.userNote)
                    put("lookup_count", e.lookupCount.coerceAtLeast(1))
                    put("mastered", if (e.mastered) 1 else 0)
                    put("stage", e.stage.coerceIn(0, SrsScheduler.MASTERED_STAGE))
                    put("ease_factor", e.easeFactor.coerceIn(1.3f, 3.0f))
                    put("next_review_at", e.nextReviewAt)
                    put("last_reviewed_at", e.lastReviewedAt)
                    put("created_at", e.createdAt)
                    put("updated_at", e.updatedAt)
                }
                var newId = db.insertWithOnConflict("vocab", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                if (newId < 0L) {
                    cv.remove("id")
                    newId = db.insertWithOnConflict("vocab", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
                if (newId > 0L) {
                    restored++
                    if (e.sentences.isNotEmpty()) {
                        for (s in e.sentences) {
                            if (s.text.isNotBlank()) {
                                linkSentenceInternal(
                                    db = db,
                                    vocabId = newId,
                                    sentenceText = s.text,
                                    author = s.author,
                                    timestamp = s.createdAt,
                                    translation = s.translation,
                                    translationSource = s.translationSource
                                )
                            }
                        }
                    } else if (e.contextSentence.isNotBlank()) {
                        linkSentenceInternal(db, newId, e.contextSentence, e.author, e.updatedAt)
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return restored
    }

    fun deleteByWord(word: String) {
        val existing = findByWord(word) ?: return
        deleteById(existing.id)
    }

    private fun cleanupOrphanSentences(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM sentences WHERE NOT EXISTS (SELECT 1 FROM vocab_sentences vs WHERE vs.sentence_id = sentences.id)"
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
                "(v.word LIKE ? ESCAPE '\\' OR v.translation LIKE ? ESCAPE '\\' OR v.context_sentence LIKE ? ESCAPE '\\' OR v.author LIKE ? ESCAPE '\\' " +
                    "OR EXISTS (SELECT 1 FROM vocab_sentences vs INNER JOIN sentences s ON s.id = vs.sentence_id " +
                    "WHERE vs.vocab_id = v.id AND (s.text LIKE ? ESCAPE '\\' OR s.author LIKE ? ESCAPE '\\')))"
            )
            val like = "%${escapeLike(q)}%"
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
            "WHERE s.text LIKE ? ESCAPE '\\' OR s.author LIKE ? ESCAPE '\\' OR EXISTS (" +
                "SELECT 1 FROM vocab_sentences vs2 INNER JOIN vocab v2 ON v2.id = vs2.vocab_id " +
                "WHERE vs2.sentence_id = s.id AND (v2.word LIKE ? ESCAPE '\\' OR v2.translation LIKE ? ESCAPE '\\'))"
        }
        val escapedLike = if (q.isEmpty()) "" else "%${escapeLike(q)}%"
        val args = if (q.isEmpty()) emptyArray() else arrayOf(escapedLike, escapedLike, escapedLike, escapedLike)

        val sentences = mutableListOf<SentenceItem>()
        db.rawQuery(
            """
            SELECT s.id, s.text, s.author, s.created_at, s.translation, s.translation_source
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
                        createdAt = c.getLong(3),
                        translation = c.getString(4).orEmpty(),
                        translationSource = c.getString(5).orEmpty()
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
                SELECT vs.vocab_id, s.id, s.text, s.author, s.created_at, s.translation, s.translation_source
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
                        createdAt = c.getLong(4),
                        translation = c.getString(5).orEmpty(),
                        translationSource = c.getString(6).orEmpty()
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
                   COALESCE(SUM(CASE WHEN mastered = 1 THEN 1 ELSE 0 END), 0),
                   COALESCE(SUM(CASE WHEN length(trim(context_sentence)) > 0
                       OR EXISTS (SELECT 1 FROM vocab_sentences vs WHERE vs.vocab_id = vocab.id) THEN 1 ELSE 0 END), 0)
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

    private fun escapeLike(raw: String): String {
        return raw
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
    }
}
