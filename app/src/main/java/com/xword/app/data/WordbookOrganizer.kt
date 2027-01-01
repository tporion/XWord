package com.xword.app.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

data class WordbookSection(
    val key: String,
    val title: String,
    val items: List<VocabSummary>,
    val isOldMonth: Boolean = false
)

/**
 * Pure-Kotlin wordbook & memory-curve organizer engineered for 500-5,000+ words.
 * Zero Android dependencies so every sorting, grouping, search, and aggregation path
 * can be exhaustively verified and benchmarked on the JVM.
 */
object WordbookOrganizer {

    const val AUTO_COLLAPSE_THRESHOLD = 40

    fun filterAndSort(
        summaries: List<VocabSummary>,
        filter: VocabFilter,
        sortOrder: WordSortOrder
    ): List<VocabSummary> {
        val filtered = when (filter) {
            VocabFilter.ALL -> summaries
            VocabFilter.LEARNING -> summaries.filter { !it.mastered }
            VocabFilter.MASTERED -> summaries.filter { it.mastered }
            VocabFilter.FREQUENT -> summaries.filter { it.lookupCount >= 2 }
            VocabFilter.WITH_CONTEXT -> summaries.filter { it.hasContext }
        }
        return when (sortOrder) {
            WordSortOrder.RECENT -> {
                if (filter == VocabFilter.FREQUENT) {
                    filtered.sortedWith(
                        compareByDescending<VocabSummary> { it.lookupCount }
                            .thenByDescending { it.updatedAt }
                    )
                } else {
                    filtered.sortedByDescending { it.updatedAt }
                }
            }
            WordSortOrder.DUE_SOON -> filtered.sortedWith(
                compareBy<VocabSummary> { if (it.mastered) 1 else 0 }
                    .thenBy { it.nextReviewAt }
                    .thenByDescending { it.lookupCount }
            )
            WordSortOrder.MOST_LOOKED_UP -> filtered.sortedWith(
                compareByDescending<VocabSummary> { it.lookupCount }
                    .thenByDescending { it.updatedAt }
            )
            WordSortOrder.ALPHA -> filtered.sortedWith(
                compareBy<VocabSummary> { it.word.lowercase(Locale.ROOT) }
                    .thenBy { it.word }
            )
        }
    }

    fun groupByDate(
        summaries: List<VocabSummary>,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<WordbookSection> {
        if (summaries.isEmpty()) return emptyList()
        val today = StudyDayClock.studyDate(nowMs, zone)
        val todayYm = YearMonth.from(today)

        val todayList = mutableListOf<VocabSummary>()
        val yesterdayList = mutableListOf<VocabSummary>()
        val weekList = mutableListOf<VocabSummary>()
        val thisMonthList = mutableListOf<VocabSummary>()
        val oldMonths = LinkedHashMap<YearMonth, MutableList<VocabSummary>>()

        for (item in summaries) {
            val date = StudyDayClock.studyDate(item.updatedAt, zone)
            val delta = ChronoUnit.DAYS.between(date, today).toInt()
            when {
                delta <= 0 -> todayList.add(item)
                delta == 1 -> yesterdayList.add(item)
                delta in 2..6 -> weekList.add(item)
                YearMonth.from(date) == todayYm -> thisMonthList.add(item)
                else -> oldMonths.getOrPut(YearMonth.from(date)) { mutableListOf() }.add(item)
            }
        }

        val sections = mutableListOf<WordbookSection>()
        if (todayList.isNotEmpty()) {
            sections.add(WordbookSection(key = "today", title = "今天", items = todayList))
        }
        if (yesterdayList.isNotEmpty()) {
            sections.add(WordbookSection(key = "yesterday", title = "昨天", items = yesterdayList))
        }
        if (weekList.isNotEmpty()) {
            sections.add(WordbookSection(key = "week", title = "近 7 天", items = weekList))
        }
        if (thisMonthList.isNotEmpty()) {
            sections.add(WordbookSection(key = "this_month", title = "本月更早", items = thisMonthList))
        }
        if (oldMonths.isNotEmpty()) {
            for (ym in oldMonths.keys.sortedDescending()) {
                val list = oldMonths[ym].orEmpty()
                if (list.isNotEmpty()) {
                    sections.add(
                        WordbookSection(
                            key = "month_${ym.year}_${ym.monthValue}",
                            title = "${ym.year}年${ym.monthValue}月",
                            items = list,
                            isOldMonth = true
                        )
                    )
                }
            }
        }
        return sections
    }

    fun defaultCollapsedKeys(sections: List<WordbookSection>, totalWords: Int): Set<String> {
        if (totalWords <= AUTO_COLLAPSE_THRESHOLD) return emptySet()
        return sections.asSequence()
            .filter { it.isOldMonth }
            .map { it.key }
            .toSet()
    }

    fun searchSummaries(
        summaries: List<VocabSummary>,
        query: String,
        limit: Int = 200
    ): List<VocabSummary> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty() || limit <= 0) return emptyList()

        data class Scored(val item: VocabSummary, val score: Int)

        val scored = ArrayList<Scored>()
        for (item in summaries) {
            val wLower = item.word.lowercase(Locale.ROOT)
            val score = when {
                wLower == q -> 100
                wLower.startsWith(q) -> 80
                wLower.contains(q) -> 60
                item.translation.lowercase(Locale.ROOT).contains(q) -> 40
                item.contextSentence.lowercase(Locale.ROOT).contains(q) -> 20
                else -> 0
            }
            if (score > 0) {
                scored.add(Scored(item, score))
            }
        }
        scored.sortWith(
            compareByDescending<Scored> { it.score }
                .thenByDescending { it.item.updatedAt }
        )
        return scored.take(limit).map { it.item }
    }

    /**
     * Single-pass O(N) aggregation for the Apple Health-style Memory Curve page.
     */
    fun aggregateMemoryCurve(
        summaries: List<VocabSummary>,
        reviewLogByDay: Map<String, Int>,
        reviewedToday: Int,
        streakDays: Int,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): MemoryCurveData {
        val today = StudyDayClock.studyDate(nowMs, zone)
        val byStage = Array(SrsScheduler.MASTERED_STAGE + 1) { mutableListOf<VocabSummary>() }
        val forecastBuckets = Array(7) { mutableListOf<VocabSummary>() }

        var dueNow = 0
        var masteredCount = 0
        var earliestFutureDate: LocalDate? = null
        var earliestFutureCount = 0

        for (w in summaries) {
            val isMastered = w.mastered || w.stage >= SrsScheduler.MASTERED_STAGE
            val st = if (isMastered) SrsScheduler.MASTERED_STAGE else w.stage.coerceIn(0, SrsScheduler.MASTERED_STAGE)
            byStage[st].add(w)

            if (isMastered) {
                masteredCount++
                continue
            }

            if (w.nextReviewAt <= nowMs) {
                dueNow++
                forecastBuckets[0].add(w)
            } else {
                val targetDate = StudyDayClock.studyDate(w.nextReviewAt, zone)
                val offset = ChronoUnit.DAYS.between(today, targetDate).toInt()
                if (offset in 0..6) {
                    forecastBuckets[offset].add(w)
                }
                if (earliestFutureDate == null || targetDate.isBefore(earliestFutureDate)) {
                    earliestFutureDate = targetDate
                    earliestFutureCount = 1
                } else if (targetDate == earliestFutureDate) {
                    earliestFutureCount++
                }
            }
        }

        val stageBuckets = (0..SrsScheduler.MASTERED_STAGE).map { st ->
            StageBucket(
                stage = st,
                title = SrsScheduler.STAGE_TITLES[st],
                intervalLabel = SrsScheduler.STAGE_SHORT_LABELS[st],
                words = byStage[st].sortedWith(
                    compareBy<VocabSummary> { it.nextReviewAt }
                        .thenByDescending { it.lookupCount }
                )
            )
        }

        val upcoming7Days = (0..6).map { offset ->
            val date = today.plusDays(offset.toLong())
            val shortLabel = when (offset) {
                0 -> "今天"
                1 -> "明天"
                2 -> "后天"
                else -> shortWeekdayZh(date.dayOfWeek)
            }
            DayForecast(
                dayOffset = offset,
                shortLabel = shortLabel,
                dateLabel = "${date.monthValue}/${date.dayOfMonth}",
                words = forecastBuckets[offset].sortedByDescending { it.lookupCount }
            )
        }

        val recent14Days = (13 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val key = StudyDayClock.dayKeyOf(d)
            DayActivity(
                dayKey = key,
                shortLabel = "${d.monthValue}/${d.dayOfMonth}",
                reviewedCount = reviewLogByDay[key] ?: 0
            )
        }

        val nextUpcomingLabel = earliestFutureDate?.let { d ->
            val delta = ChronoUnit.DAYS.between(today, d).toInt()
            val whenLabel = when {
                delta <= 0 -> "今天稍后"
                delta == 1 -> "明天"
                delta == 2 -> "后天"
                else -> "${delta}天后"
            }
            "$whenLabel $earliestFutureCount 词"
        }.orEmpty()

        return MemoryCurveData(
            stageBuckets = stageBuckets,
            upcoming7Days = upcoming7Days,
            recent14Days = recent14Days,
            totalWords = summaries.size,
            masteredWords = masteredCount,
            learningWords = (summaries.size - masteredCount).coerceAtLeast(0),
            dueNow = dueNow,
            reviewedToday = reviewedToday,
            streakDays = streakDays,
            nextUpcomingLabel = nextUpcomingLabel
        )
    }

    private fun shortWeekdayZh(dow: DayOfWeek): String = when (dow) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
}
