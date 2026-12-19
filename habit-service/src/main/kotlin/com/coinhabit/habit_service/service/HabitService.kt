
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


@Service
class HabitService(
    private val habitRepository: HabitRepository,
    private val outbox: HabitDayOutboxRepository,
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
    private fun Habit.pending(now: Instant) = HabitDayPlanner.planCompletedDays(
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
    private fun settle(h: Habit, now: Instant) {
        val days = h.pending(now)
        if (days.isEmpty()) return
        val id = requireNotNull(h.id)
        outbox.saveAll(days.map { day ->
            HabitDayOutbox(
                id = UUID.nameUUIDFromBytes("habit-day:$id:${day.successfulDay}".toByteArray()),
                habitId = id, userId = h.userId, successfulDay = day.successfulDay,
                currentStreakDays = day.currentStreakDays, monthlySpend = h.monthlySpend
            )
        })
        h.recordedAmount += h.daily() * days.size.toBigDecimal()
        h.lastRecordedDay = days.last().successfulDay
    }

    @Transactional
    fun process(id: UUID) {
        val habit = habitRepository.findById(id).orElse(null) ?: return
        if (habit.status == "active") settle(habit, clock.instant())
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
        val h = owned(habitId, userId)
        require(h.status == "active") { "Привычка в архиве" }
        val now = clock.instant()
        if (h.lastRelapseAt?.let { h.today(it) } == h.today(now)) return
        settle(h, now)
        h.completedDaysBeforeCurrentStreak = Math.addExact(h.completedDaysBeforeCurrentStreak, h.streak(now))
        h.currentStreakDays = 0
        h.lastRelapseAt = now
        habitRepository.save(h)
    }
}
