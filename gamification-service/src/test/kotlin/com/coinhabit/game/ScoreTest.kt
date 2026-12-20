package com.coinhabit.game

import java.time.LocalDate
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ScoreTest {
    private val owner = UUID.randomUUID()
    private val habit = UUID.randomUUID()
    private fun fact(day: Int, id: UUID = habit, success: Boolean = true) =
        Fact(UUID.randomUUID(), owner, id, LocalDate.of(2026, 12, day), success)

    @Test
    fun dailyCapAndDuplicates() {
        val records = listOf(fact(1), fact(1)) + List(4) { fact(1, UUID.randomUUID()) }
        assertEquals(listOf(10L,10L,13L,15L,15L,15L), (1..6).map { Score(records.take(it)).progress.xp })
    }

    @Test
    fun correctionOrderAndBadges() {
        val days = (1..7).map { fact(it) }
        assertEquals(Level(70, 2, 170), Score(days).progress)
        val corrections = listOf(fact(4, success=false), fact(4, success=false))
        for (events in listOf(days + corrections, corrections + days)) {
            val score = Score(events)
            assertEquals(Level(60, 1, 70), score.progress)
            assertEquals(listOf("STREAK_1", "STREAK_3"), score.badges().filter { it.earned }.map { it.code })
        }
        assertEquals(Level(300,4,460), Score.level(300))
    }

    @Test
    fun `restore splits consecutive dates without removing XP`() {
        val records = (1..7).map { day ->
            Fact(UUID.randomUUID(), owner, habit, LocalDate.of(2026, 12, day), true, day in listOf(1, 4, 6))
        }
        val score = Score(records)
        assertEquals(70L, score.progress.xp)
        assertEquals(3, score.badges().first { it.code == "STREAK_7" }.progress)
    }
}
