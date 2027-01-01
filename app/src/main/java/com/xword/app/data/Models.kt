package com.xword.app.data

data class DictEntry(
    val word: String,
    val phonetic: String = "",
    val translation: String = "",
    val definition: String = "",
    val tags: List<String> = emptyList(),
    val exchange: String = "",
    val collins: Int = 0,
    val lemmaWord: String? = null,
    val source: String = "离线词库"
)

data class LinkedWordBrief(
    val vocabId: Long,
    val word: String,
    val phonetic: String = "",
    val translation: String = "",
    val mastered: Boolean = false
)

data class SentenceItem(
    val id: Long,
    val text: String,
    val author: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val linkedWords: List<LinkedWordBrief> = emptyList(),
    val translation: String = "",
    val translationSource: String = ""
)

enum class TranslationEngine(val id: String, val label: String) {
    GOOGLE("google", "谷歌翻译"),
    AI("ai", "AI 翻译");

    companion object {
        fun fromId(id: String?): TranslationEngine =
            entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}

enum class ReviewRating {
    FORGOT, // 不认识：重置记忆阶段，本轮稍后重现
    GOOD    // 记住了：按遗忘曲线推迟到下一周期
}

enum class AiProtocol(val id: String, val label: String) {
    OPENAI("openai", "OpenAI 兼容"),
    ANTHROPIC("anthropic", "Anthropic"),
    GEMINI("gemini", "Gemini 原生");

    companion object {
        fun fromId(id: String?): AiProtocol =
            entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

enum class NeuralVoice(
    val shortName: String,
    val displayName: String,
    val subtitle: String,
    val shortBadge: String,
    val accentType: Int // 2 = US, 1 = UK
) {
    US_EMMA("en-US-EmmaMultilingualNeural", "美式女声 · Emma", "自然温润，默认推荐", "美式 · Emma", 2),
    US_ANDREW("en-US-AndrewMultilingualNeural", "美式男声 · Andrew", "播客质感，清晰沉稳", "美式 · Andrew", 2),
    US_AVA("en-US-AvaMultilingualNeural", "美式女声 · Ava", "明快流畅，日常对话感", "美式 · Ava", 2),
    UK_HOLLIE("en-GB-HollieNeural", "英式女声 · Hollie", "标准英音，咬字清晰", "英式 · Hollie", 1),
    UK_OLIVER("en-GB-OliverNeural", "英式男声 · Oliver", "纯正英音，优雅低沉", "英式 · Oliver", 1);

    companion object {
        fun fromShortName(name: String?): NeuralVoice =
            entries.firstOrNull { it.shortName == name } ?: US_EMMA
    }
}

enum class TtsScope(val id: String, val label: String) {
    ALL("all", "单词与例句统一"),
    SENTENCE_ONLY("sentence_only", "仅例句");

    companion object {
        fun fromId(id: String?): TtsScope =
            entries.firstOrNull { it.id == id } ?: ALL
    }
}

data class VocabEntry(
    val id: Long = 0,
    val word: String,
    val phonetic: String = "",
    val translation: String = "",
    val tags: String = "",
    val contextSentence: String = "",
    val author: String = "",
    val aiNote: String = "",
    val userNote: String = "",
    val lookupCount: Int = 1,
    val mastered: Boolean = false,
    val stage: Int = 0,
    val easeFactor: Float = 2.5f,
    val nextReviewAt: Long = 0L,
    val lastReviewedAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val sentences: List<SentenceItem> = emptyList()
) {
    val primarySentence: SentenceItem?
        get() = sentences.firstOrNull()
}

data class VocabSummary(
    val id: Long,
    val word: String,
    val phonetic: String = "",
    val translation: String = "",
    val contextSentence: String = "",
    val sentenceCount: Int = 0,
    val lookupCount: Int = 1,
    val mastered: Boolean = false,
    val stage: Int = 0,
    val easeFactor: Float = 2.5f,
    val nextReviewAt: Long = 0L,
    val lastReviewedAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val hasContext: Boolean
        get() = contextSentence.isNotBlank() || sentenceCount > 0
}

fun VocabEntry.toSummary(): VocabSummary = VocabSummary(
    id = id,
    word = word,
    phonetic = phonetic,
    translation = translation,
    contextSentence = contextSentence,
    sentenceCount = if (sentences.isNotEmpty()) sentences.size else if (contextSentence.isNotBlank()) 1 else 0,
    lookupCount = lookupCount,
    mastered = mastered,
    stage = stage,
    easeFactor = easeFactor,
    nextReviewAt = nextReviewAt,
    lastReviewedAt = lastReviewedAt,
    createdAt = createdAt,
    updatedAt = updatedAt
)

data class ReviewUndoSnapshot(
    val entryBefore: VocabEntry,
    val rating: ReviewRating,
    val queueBefore: List<VocabEntry>,
    val loggedDayKey: String = ""
)

data class VocabStats(
    val total: Int,
    val learning: Int,
    val mastered: Int,
    val withContext: Int,
    val sentenceCount: Int = 0,
    val dueNow: Int = 0
)

enum class WordSortOrder(val label: String) {
    RECENT("最近更新"),
    DUE_SOON("即将到期"),
    MOST_LOOKED_UP("查词最多"),
    ALPHA("A → Z")
}

data class TodayReviewSummary(
    val dueTotal: Int,
    val reviewedToday: Int,
    val dailyLimit: Int,
    val streakDays: Int,
    val nextUpcomingLabel: String = ""
)

data class StageBucket(
    val stage: Int,
    val title: String,
    val intervalLabel: String,
    val words: List<VocabSummary>
) {
    val count: Int get() = words.size
}

data class DayForecast(
    val dayOffset: Int,
    val shortLabel: String,
    val dateLabel: String,
    val words: List<VocabSummary>
) {
    val count: Int get() = words.size
}

data class DayActivity(
    val dayKey: String,
    val shortLabel: String,
    val reviewedCount: Int
)

data class MemoryCurveData(
    val stageBuckets: List<StageBucket>,
    val upcoming7Days: List<DayForecast>,
    val recent14Days: List<DayActivity>,
    val totalWords: Int,
    val masteredWords: Int,
    val learningWords: Int,
    val dueNow: Int,
    val reviewedToday: Int,
    val streakDays: Int,
    val nextUpcomingLabel: String
)

data class BackupWordRecord(
    val word: String,
    val phonetic: String = "",
    val translation: String = "",
    val tags: String = "",
    val contextSentence: String = "",
    val author: String = "",
    val aiNote: String = "",
    val userNote: String = "",
    val lookupCount: Int = 1,
    val mastered: Boolean = false,
    val stage: Int = 0,
    val easeFactor: Float = 2.5f,
    val nextReviewAt: Long = 0L,
    val lastReviewedAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val sentences: List<String> = emptyList()
)

data class BackupReviewDay(
    val dayKey: String,
    val reviewedCount: Int
)

data class VocabBackupData(
    val schemaVersion: Int,
    val exportedAt: Long,
    val words: List<BackupWordRecord>,
    val reviewLogs: List<BackupReviewDay>,
    val sentenceTranslations: Map<String, String> = emptyMap()
)

data class ImportBackupResult(
    val addedWords: Int,
    val mergedWords: Int,
    val skippedInvalid: Int,
    val mergedReviewDays: Int
)

object SrsScheduler {
    private val STAGE_INTERVAL_DAYS = intArrayOf(1, 2, 4, 7, 15, 30, 60)
    const val MASTERED_STAGE = 7

    val STAGE_SHORT_LABELS: List<String> = listOf("新词", "1天", "2天", "4天", "7天", "15天", "30天", "掌握")
    val STAGE_TITLES: List<String> = listOf("新词", "第 1 阶", "第 2 阶", "第 3 阶", "第 4 阶", "第 5 阶", "第 6 阶", "已掌握")
    val STAGE_RETENTION_PCT: IntArray = intArrayOf(15, 35, 52, 68, 82, 91, 96, 100)

    fun stageRetentionPercent(stage: Int): Int =
        STAGE_RETENTION_PCT[stage.coerceIn(0, STAGE_RETENTION_PCT.lastIndex)]

    fun computeIntervalDays(currentStage: Int, rating: ReviewRating): Int {
        return when (rating) {
            ReviewRating.FORGOT -> 0
            ReviewRating.GOOD -> {
                val idx = currentStage.coerceIn(0, STAGE_INTERVAL_DAYS.lastIndex)
                STAGE_INTERVAL_DAYS[idx]
            }
        }
    }

    fun previewLabel(currentStage: Int, rating: ReviewRating): String {
        return when (rating) {
            ReviewRating.FORGOT -> "本轮重现"
            ReviewRating.GOOD -> {
                if (currentStage >= MASTERED_STAGE - 1) {
                    "彻底掌握"
                } else {
                    val days = computeIntervalDays(currentStage, rating)
                    if (days == 1) "明天" else "${days}天后"
                }
            }
        }
    }

    fun stageLabel(stage: Int): String {
        val idx = stage.coerceIn(0, STAGE_TITLES.lastIndex)
        return STAGE_TITLES[idx]
    }

    fun formatStatusBadge(
        mastered: Boolean,
        stage: Int,
        nextReviewAt: Long,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (mastered || stage >= MASTERED_STAGE) return "已掌握"
        if (nextReviewAt <= nowMs) {
            return if (stage == 0) "新词" else "今日到期"
        }
        val offset = StudyDayClock.studyDayOffset(nextReviewAt, nowMs)
        return when {
            offset <= 0 -> "今天稍后"
            offset == 1 -> "明天复习"
            else -> "${offset}天后"
        }
    }

    fun formatStatusBadge(entry: VocabEntry, nowMs: Long = System.currentTimeMillis()): String =
        formatStatusBadge(entry.mastered, entry.stage, entry.nextReviewAt, nowMs)

    fun formatStatusBadge(summary: VocabSummary, nowMs: Long = System.currentTimeMillis()): String =
        formatStatusBadge(summary.mastered, summary.stage, summary.nextReviewAt, nowMs)
}
