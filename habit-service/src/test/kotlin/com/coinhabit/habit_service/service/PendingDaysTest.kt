package com.coinhabit.habit_service.service

import java.time.LocalDate
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class PendingDaysTest {
    @Test
    fun longHistoryKeepsItsCursorAndStreak() {
        val zone = ZoneId.of("Europe/Moscow")
        val first = LocalDate.of(2016, 1, 1)
        val start = first.atStartOfDay(zone).toInstant()
        val end = first.plusYears(10)
        val full = HabitDayPlanner.window(start, null, end, zone, null)
        assertEquals(3653, full.size)
        assertFalse(end in full)
        val batch = full.planned(100)
        assertEquals(100, batch.size)
        val rest = HabitDayPlanner.window(start, null, end, zone, batch.last().successfulDay)
        assertEquals(3553, rest.size)
        assertEquals(PlannedHabitDay(first.plusDays(100), 101), rest.planned(1).single())
        assertFalse(batch.last().successfulDay in rest)
        val relapse = end.minusDays(2).atStartOfDay(zone).toInstant()
        assertEquals(listOf(PlannedHabitDay(end.minusDays(1), 1)),
            HabitDayPlanner.window(start, relapse, end, zone, null).planned())
        assertEquals(0, HabitDayPlanner.window(start, end.atStartOfDay(zone).toInstant(), end, zone, null).size)
    }
}
