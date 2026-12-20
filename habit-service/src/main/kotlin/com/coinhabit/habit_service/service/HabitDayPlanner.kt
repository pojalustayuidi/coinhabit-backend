
package com.coinhabit.habit_service.service

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class PlannedHabitDay(
    val successfulDay: LocalDate,
    val currentStreakDays: Int
)

// Half-open interval. Summary and calendar reads never allocate one object per historical day.
data class PendingDays(val streakStart: LocalDate, val first: LocalDate, val end: LocalDate) {
    val size = Math.toIntExact(ChronoUnit.DAYS.between(first, end).coerceAtLeast(0L))
    operator fun contains(day: LocalDate) = day >= first && day < end

    fun planned(limit: Int = size): List<PlannedHabitDay> {
        val offset = ChronoUnit.DAYS.between(streakStart, first)
        return List(minOf(size, limit)) { index ->
            PlannedHabitDay(first.plusDays(index.toLong()), Math.toIntExact(offset + index + 1))
        }
    }
}

object HabitDayPlanner {
    fun window(
        startDate: Instant, lastRelapseAt: Instant?, today: LocalDate,
        zoneId: ZoneId, lastRecordedDay: LocalDate?
    ): PendingDays {
        val start = lastRelapseAt?.atZone(zoneId)?.toLocalDate()?.plusDays(1)
            ?: startDate.atZone(zoneId).toLocalDate()
        val first = if (lastRecordedDay != null && lastRecordedDay >= start)
            lastRecordedDay.plusDays(1) else start
        return PendingDays(start, first, today)
    }

    fun planCompletedDays(
        startDate: Instant, lastRelapseAt: Instant?, today: LocalDate,
        zoneId: ZoneId, lastRecordedDay: LocalDate?
    ): List<PlannedHabitDay> =
        window(startDate, lastRelapseAt, today, zoneId, lastRecordedDay).planned()
}
