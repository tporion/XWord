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
    val linkedWords: List<LinkedWordBrief> = emptyList()
)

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

enum class TtsProtocol(val id: String, val label: String) {
    OPENAI("openai", "OpenAI TTS 兼容"),
    GEMINI("gemini", "Gemini TTS");

    companion object {
        fun fromId(id: String?): TtsProtocol =
            entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

enum class TtsScope(val id: String, val label: String) {
    SENTENCE_ONLY("sentence_only", "仅例句"),
    ALL("all", "单词与例句");

    companion object {
        fun fromId(id: String?): TtsScope =
            entries.firstOrNull { it.id == id } ?: SENTENCE_ONLY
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

data class ReviewUndoSnapshot(
    val entryBefore: VocabEntry,
    val rating: ReviewRating,
    val queueBefore: List<VocabEntry>
)

data class VocabStats(
    val total: Int,
    val learning: Int,
    val mastered: Int,
    val withContext: Int,
    val sentenceCount: Int = 0,
    val dueNow: Int = 0
)

data class TodayReviewSummary(
    val dueTotal: Int,
    val reviewedToday: Int,
    val dailyLimit: Int,
    val streakDays: Int
)

object SrsScheduler {
    private val STAGE_INTERVAL_DAYS = intArrayOf(1, 2, 4, 7, 15, 30, 60)
    const val MASTERED_STAGE = 7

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

    fun formatStatusBadge(entry: VocabEntry, nowMs: Long = System.currentTimeMillis()): String {
        if (entry.mastered || entry.stage >= MASTERED_STAGE) return "已掌握"
        if (entry.nextReviewAt <= nowMs) {
            return if (entry.stage == 0) "新词" else "今日到期"
        }
        val diffHours = ((entry.nextReviewAt - nowMs) / (3600L * 1000L)).coerceAtLeast(1L)
        return when {
            diffHours < 24L -> "明天复习"
            else -> "${(diffHours + 23L) / 24L}天后"
        }
    }
}
