package com.xword.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Unified 4:00 AM study-day boundary used across SRS scheduling, streaks,
 * daily review quotas, undo rollback, date grouping, and curve forecasts.
 */
object StudyDayClock {
    const val DAY_CUTOFF_HOUR = 4

    private val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun studyDate(
        epochMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): LocalDate = Instant.ofEpochMilli(epochMs)
        .atZone(zone)
        .minusHours(DAY_CUTOFF_HOUR.toLong())
        .toLocalDate()

    fun studyDayKey(
        epochMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): String = studyDate(epochMs, zone).format(DAY_FMT)

    fun dayKeyOf(date: LocalDate): String = date.format(DAY_FMT)

    fun nextStudyDayEpochMs(
        daysFromNow: Int,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Long = studyDate(nowMs, zone)
        .plusDays(daysFromNow.toLong())
        .atTime(DAY_CUTOFF_HOUR, 0)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

    fun studyDayOffset(
        targetEpochMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Int = ChronoUnit.DAYS.between(
        studyDate(nowMs, zone),
        studyDate(targetEpochMs, zone)
    ).toInt()
}
