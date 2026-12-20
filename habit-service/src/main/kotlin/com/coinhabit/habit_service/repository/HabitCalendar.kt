package com.coinhabit.habit_service.repository

import jakarta.persistence.*
import org.springframework.data.jpa.repository.JpaRepository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "habit_day_records", uniqueConstraints = [
    UniqueConstraint(name = "uk_calendar_day", columnNames = ["habit_id", "day_date"])
])
class HabitDayRecord(
    @Id val id: UUID,
    @Column(name = "habit_id", nullable = false) val habitId: UUID,
    @Column(name = "day_date", nullable = false) val dayDate: LocalDate,
    @Column(nullable = false) var status: String,
    @Column(nullable = false, precision = 14, scale = 2) var amount: BigDecimal,
    val originalEventId: UUID? = null,
    var reportedAt: Instant? = null,
    @field:org.hibernate.annotations.ColumnDefault("false")
    @Column(nullable = false) val startsSeries: Boolean = false
)

interface HabitCalendar : JpaRepository<HabitDayRecord, UUID> {
    fun findByHabitIdAndDayDate(habitId: UUID, dayDate: LocalDate): HabitDayRecord?
    fun findAllByHabitIdOrderByDayDateAsc(habitId: UUID): List<HabitDayRecord>
    fun findAllByHabitIdAndDayDateBetween(habitId: UUID, from: LocalDate, to: LocalDate): List<HabitDayRecord>
}

@Entity
@Table(name = "habit_change_outbox")
class HabitChange(
    @Id val id: UUID,
    @Column(nullable = false) val habitId: UUID,
    @Column(nullable = false) val userId: UUID,
    @Column(nullable = false) val dayDate: LocalDate,
    @Column(nullable = false) val eventType: String,
    @Column(nullable = false) val createdAt: Instant,
    val originalEventId: UUID? = null,
    @Column(nullable = false, precision = 14, scale = 2) val amount: BigDecimal = BigDecimal.ZERO,
    @Column(nullable = false) var published: Boolean = false
)

interface HabitChanges : JpaRepository<HabitChange, UUID> {
    fun findTop100ByEventTypeAndPublishedFalseOrderByCreatedAtAsc(eventType: String): List<HabitChange>
}
