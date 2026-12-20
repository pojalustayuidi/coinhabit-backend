package com.coinhabit.savings_service.service

import jakarta.persistence.EntityManager
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.util.UUID

data class HabitTotal(val habitId: UUID, val totalSaved: BigDecimal)
data class Point(val date: LocalDate, val amount: BigDecimal)
data class Operation(val eventId: UUID, val habitId: UUID, val date: LocalDate,
    val type: String, val amount: BigDecimal, val occurredAt: Instant)
data class Journal(val page: Int, val size: Int, val hasNext: Boolean, val items: List<Operation>)

enum class Period {
    DAY, WEEK, MONTH;
    fun start(day: LocalDate): LocalDate = when (this) {
        DAY -> day
        WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> day.withDayOfMonth(1)
    }
    fun next(day: LocalDate): LocalDate = when (this) {
        DAY -> day.plusDays(1)
        WEEK -> day.plusWeeks(1)
        MONTH -> day.plusMonths(1)
    }
}

@Service
@Transactional(readOnly = true)
class SavingsAnalytics(private val em: EntityManager) {
    private val match = """
        r.originalEventId = t.eventId and r.userId = t.userId
        and r.habitId = t.habitId and r.successfulDay = t.successfulDay
    """
    private val net = """
        from SavingsTransaction t where t.userId = :owner
        and not exists (select r.id from SavingsReversal r where $match)
    """

    fun byHabit(owner: UUID): List<HabitTotal> =
        em.createQuery("""
            select t.habitId, sum(case when r.id is null then t.savedAmount else 0 end)
            from SavingsTransaction t left join SavingsReversal r on $match
            where t.userId = :owner group by t.habitId order by t.habitId
        """, HabitTotal::class.java).setParameter("owner", owner).resultList

    fun analytics(owner: UUID, period: Period, from: LocalDate, to: LocalDate, habitId: UUID?): List<Point> {
        require(from.year in 1..9999 && to.year in 1..9999 && from <= to && to <= from.plusDays(365))
        val filter = if (habitId == null) "" else "and t.habitId = :habit"
        val query = em.createQuery("""
            select t.successfulDay, sum(t.savedAmount) $net
            and t.successfulDay between :first and :last $filter
            group by t.successfulDay
        """, Point::class.java).setParameter("owner", owner)
            .setParameter("first", from).setParameter("last", to)
        if (habitId != null) query.setParameter("habit", habitId)
        val totals = mutableMapOf<LocalDate, BigDecimal>()
        for (row in query.resultList) totals.merge(period.start(row.date), row.amount, BigDecimal::add)
        return generateSequence(period.start(from), period::next).takeWhile { it <= to }
            .map { Point(it, totals[it] ?: BigDecimal.ZERO.setScale(2)) }.toList()
    }

    fun journal(owner: UUID, page: Int, size: Int, habitId: UUID?): Journal {
        require(page >= 0 && size in 1..100 && page.toLong() * size <= Int.MAX_VALUE - size - 1)
        val filter = if (habitId == null) "" else "and t.habitId = :habit"
        // Only pair reversals with their actual accrual, including out-of-order delivery.
        val query = em.createQuery("""
            select t.eventId as eid, t.habitId, t.successfulDay, 'ACCRUAL', t.savedAmount, t.createdAt as stamp
            from SavingsTransaction t where t.userId = :owner $filter
            union all
            select r.id as eid, t.habitId, t.successfulDay, 'REVERSAL', -t.savedAmount, r.occurredAt as stamp
            from SavingsTransaction t join SavingsReversal r on $match
            where t.userId = :owner $filter
            order by 6 desc, 1 desc
        """, Operation::class.java).setParameter("owner", owner)
        if (habitId != null) query.setParameter("habit", habitId)
        val rows = query.setFirstResult(page * size).setMaxResults(size + 1).resultList
        return Journal(page, size, rows.size > size, rows.take(size))
    }
}
