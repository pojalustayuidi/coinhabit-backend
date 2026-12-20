
package com.coinhabit.habit_service.service

import com.coinhabit.habit_service.dto.HabitRequest
import com.coinhabit.habit_service.dto.HabitResponse
import com.coinhabit.habit_service.entity.Habit
import com.coinhabit.habit_service.repository.HabitRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.Clock
import com.coinhabit.habit_service.dto.HabitPatch
import com.coinhabit.habit_service.entity.HabitDayOutbox
import com.coinhabit.habit_service.repository.HabitDayOutboxRepository
import java.util.NoSuchElementException
import java.util.UUID
import com.coinhabit.habit_service.repository.*


@Service
class HabitService(
    private val habitRepository: HabitRepository,
    private val outbox: HabitDayOutboxRepository,
    private val calendar: HabitCalendar,
    private val changes: HabitChanges,
    private val clock: Clock
) {
    private fun title(value: String) = value.trim().also {
        require(it.isNotBlank() && it.length <= 120 && it.none(Char::isISOControl)) { "Некорректное название" }
    }

    private fun amount(value: BigDecimal): BigDecimal {
        require(value.signum() > 0 && value <= BigDecimal("99999999.99")) { "Некорректная сумма" }
        return value.setScale(2, RoundingMode.HALF_UP).also {
            require(it.signum() > 0) { "Слишком маленькая сумма" }
        }
    }

    @Transactional
    fun createHabits(userId: UUID, requests: List<HabitRequest>) {
        require(requests.size in 1..50) { "Укажите от 1 до 50 привычек" }
        val now = clock.instant()
        val habits = requests.map { request ->
            val timezone = request.timezone ?: "UTC"
            require(timezone in ZoneId.getAvailableZoneIds()) { "Неизвестный часовой пояс" }
            val zone = ZoneId.of(timezone)
            val today = now.atZone(zone).toLocalDate()
            val start = request.startDate ?: today
            require(start in today.minusYears(10)..today) { "Недопустимая дата начала" }
            Habit(userId = userId, title = title(request.title), monthlySpend = amount(request.monthlySpend),
                startDate = if (request.startDate == null) now else start.atStartOfDay(zone).toInstant(),
                timezone = timezone)
        }
        habitRepository.saveAll(habits)
    }

    private fun Habit.today(now: Instant) = now.atZone(ZoneId.of(timezone)).toLocalDate()
    private fun Habit.relapse() = lastRelapseAt?.takeIf { it >= (resumedAt ?: startDate) || today(it) == today(resumedAt ?: startDate) }
    private fun Habit.streak(now: Instant) = HabitStreakCalculator.calculateCurrentStreak(
        resumedAt ?: startDate, relapse(), today(now), ZoneId.of(timezone)
    )
    private fun Habit.daily() = monthlySpend.divide(BigDecimal("30"), 2, RoundingMode.HALF_UP)
    private fun Habit.pending(now: Instant) = HabitDayPlanner.window(
        resumedAt ?: startDate, relapse(), today(now), ZoneId.of(timezone), lastRecordedDay
    )

    private fun Habit.response(now: Instant): HabitResponse {
        val active = status == "active"
        val current = if (active) streak(now) else currentStreakDays
        val unrecorded = if (active) pending(now).size else 0
        return HabitResponse(requireNotNull(id), title, monthlySpend, startDate, current, status, lastRelapseAt,
            recordedAmount + daily() * unrecorded.toBigDecimal(), timezone,
            Math.addExact(completedDaysBeforeCurrentStreak, current))
    }

    @Transactional(readOnly = true)
    fun getUserHabits(userId: UUID, status: String? = null): List<HabitResponse> {
        require(status == null || status == "active" || status == "archived") { "Неизвестный статус" }
        val now = clock.instant()
        return habitRepository.findAllByUserId(userId).filter { status == null || it.status == status }
            .map { it.response(now) }
    }

    private fun owned(id: UUID, owner: UUID): Habit {
        val habit = habitRepository.findById(id).orElseThrow { NoSuchElementException("Привычка не найдена") }
        if (habit.userId != owner) throw SecurityException("Нет доступа к привычке")
        return habit
    }

    @Transactional
    fun getHabit(id: UUID, owner: UUID) = owned(id, owner).response(clock.instant())

    // Update the cursor, estimate and durable events under the same row lock.
    private fun settle(h: Habit, now: Instant, exclude: LocalDate? = null, limit: Int = Int.MAX_VALUE) {
        val days = h.pending(now).planned(limit).filterNot { it.successfulDay == exclude }
        if (days.isEmpty()) return
        val id = requireNotNull(h.id)
        val events = days.map { day ->
            HabitDayOutbox(
                id = UUID.nameUUIDFromBytes("habit-day:$id:${day.successfulDay}".toByteArray()),
                habitId = id, userId = h.userId, successfulDay = day.successfulDay,
                currentStreakDays = if (exclude != null && day.successfulDay > exclude)
                    minOf(day.currentStreakDays, java.time.temporal.ChronoUnit.DAYS.between(exclude, day.successfulDay).toInt())
                else day.currentStreakDays, monthlySpend = h.monthlySpend
            )
        }
        outbox.saveAll(events)
        calendar.saveAll(events.map {
            HabitDayRecord(it.id, id, it.successfulDay, "SUCCESS", h.daily(), it.id, startsSeries = it.currentStreakDays == 1)
        })
        h.recordedAmount += h.daily() * days.size.toBigDecimal()
        h.lastRecordedDay = days.last().successfulDay
    }

    @Transactional
    fun process(id: UUID): Boolean {
        val habit = habitRepository.findById(id).orElse(null) ?: return false
        if (habit.status != "active") return false
        val now = clock.instant()
        settle(habit, now, limit = 100)
        return habit.pending(now).size > 0
    }

    @Transactional
    fun updateHabit(habitId: UUID, userId: UUID, request: HabitRequest) {
        require(request.startDate == null && request.timezone == null) { "Дата и часовой пояс задаются при создании" }
        patch(habitId, userId, HabitPatch(request.title, request.monthlySpend))
    }

    @Transactional
    fun patch(id: UUID, userId: UUID, request: HabitPatch): HabitResponse {
        val h = owned(id, userId)
        require(h.status == "active") { "Привычка в архиве" }
        require(request.title != null || request.monthlySpend != null) { "Нет изменений" }
        val newTitle = request.title?.let(::title) ?: h.title
        val newAmount = request.monthlySpend?.let(::amount) ?: h.monthlySpend
        val now = clock.instant()
        settle(h, now)
        h.title = newTitle
        h.monthlySpend = newAmount
        habitRepository.save(h)
        return h.response(now)
    }

    @Transactional
    fun archiveHabit(habitId: UUID, userId: UUID): HabitResponse {
        val h = owned(habitId, userId)
        val now = clock.instant()
        if (h.status == "active") {
            settle(h, now)
            h.currentStreakDays = h.streak(now)
            h.status = "archived"
            habitRepository.save(h)
        }
        return h.response(now)
    }

    @Transactional
    fun restore(id: UUID, owner: UUID): HabitResponse {
        val h = owned(id, owner)
        val now = clock.instant()
        if (h.status == "archived") {
            h.completedDaysBeforeCurrentStreak = Math.addExact(h.completedDaysBeforeCurrentStreak, h.currentStreakDays)
            h.currentStreakDays = 0
            h.resumedAt = now
            h.status = "active"
        }
        return h.response(now)
    }

    @Transactional
    fun relapseHabit(habitId: UUID, userId: UUID) {
        report(habitId, userId, null)
    }

    @Transactional
    fun report(id: UUID, owner: UUID, date: LocalDate?): Report {
        val h = owned(id, owner)
        require(h.status == "active") { "Привычка в архиве" }
        val now = clock.instant()
        val today = h.today(now)
        val day = date ?: today
        require(day in today.minusDays(7)..today && day >= h.today(h.startDate)) { "Недопустимая дата" }
        val old = calendar.findByHabitIdAndDayDate(id, day)
        if (old?.status == "RELAPSED" || h.lastRelapseAt?.let { h.today(it) } == day)
            return Report(false, day, h.response(now))
        require(day == today || old?.status == "SUCCESS" || day in h.pending(now)) {
            "Нет данных за эту дату"
        }
        val total = h.completedDaysBeforeCurrentStreak + h.streak(now)
        settle(h, now, day)
        if (old != null) {
            changes.save(HabitChange(UUID.randomUUID(), id, owner, day, "HabitDayRevoked", now,
                old.originalEventId, old.amount))
            h.recordedAmount -= old.amount
        }
        val record = old ?: HabitDayRecord(UUID.randomUUID(), id, day, "RELAPSED", BigDecimal.ZERO)
        record.status = "RELAPSED"
        record.amount = BigDecimal.ZERO
        record.reportedAt = now
        calendar.save(record)
        changes.save(HabitChange(UUID.randomUUID(), id, owner, day, "HabitRelapsed", now))
        if (h.lastRelapseAt?.let { h.today(it) < day } != false)
            h.lastRelapseAt = if (day == today) now else day.atStartOfDay(ZoneId.of(h.timezone)).toInstant()
        h.currentStreakDays = h.streak(now)
        h.completedDaysBeforeCurrentStreak = total - h.currentStreakDays - (if (day < today) 1 else 0)
        habitRepository.save(h)
        return Report(true, day, h.response(now))
    }

    @Transactional
    fun history(id: UUID, owner: UUID, from: LocalDate?, to: LocalDate?): List<Entry> {
        val h = owned(id, owner)
        val now = clock.instant()
        val today = h.today(now)
        val end = to ?: today
        val start = from ?: maxOf(h.today(h.startDate), end.minusDays(29))
        require(start <= end && end <= today && start >= end.minusDays(365)) { "Период до 366 дней" }
        val rows = calendar.findAllByHabitIdAndDayDateBetween(id, start, end).associateBy { it.dayDate }
        val pending = if (h.status == "active") h.pending(now) else null
        return start.datesUntil(end.plusDays(1)).toList().map { day ->
            val row = rows[day]
            when {
                row != null -> Entry(day, row.status, row.amount)
                pending != null && day in pending -> Entry(day, "SUCCESS", h.daily())
                day == today && h.status == "active" -> Entry(day, "PENDING", BigDecimal.ZERO)
                else -> Entry(day, "NO_DATA", BigDecimal.ZERO)
            }
        }
    }

    @Transactional
    fun stats(id: UUID, owner: UUID): Stats {
        val h = owned(id, owner)
        val now = clock.instant()
        val view = h.response(now)
        val records = calendar.findAllByHabitIdOrderByDayDateAsc(id)
        val starts = records.filter { it.startsSeries }.map { it.dayDate }.toSet()
        val successes = records.filter { it.status == "SUCCESS" }.map { it.dayDate }
        var best = view.currentStreakDays
        var run = 0
        var previous: LocalDate? = null
        for (day in successes) {
            run = if (previous?.plusDays(1) == day && day !in starts && h.resumedAt?.let { h.today(it) } != day) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        // Extend the last stored run without enumerating the pending interval.
        if (h.status == "active") {
            val pending = h.pending(now)
            val prefix = if (previous?.plusDays(1) == pending.first && pending.first > pending.streakStart) run else 0
            best = maxOf(best, prefix + pending.size)
        }
        return Stats(view.currentStreakDays, best, view.totalSuccessfulDays,
            records.count { it.status == "RELAPSED" }, view.savedAmount)
    }
}

data class Entry(val date: LocalDate, val status: String, val amount: BigDecimal)
data class Stats(val currentStreak: Int, val longestStreak: Int, val totalSuccessfulDays: Int,
    val relapseCount: Int, val savedAmount: BigDecimal)
data class Report(val created: Boolean, val relapseDate: LocalDate, val habit: HabitResponse)
