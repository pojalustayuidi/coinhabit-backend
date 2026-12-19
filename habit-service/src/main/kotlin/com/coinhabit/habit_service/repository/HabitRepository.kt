package com.coinhabit.habit_service.repository

import com.coinhabit.habit_service.entity.Habit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface HabitRepository : JpaRepository<Habit, UUID> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    override fun findById(id: UUID): java.util.Optional<Habit>

    @org.springframework.data.jpa.repository.Query("select h.id from Habit h where h.status = 'active'")
    fun activeIds(): List<UUID>

    fun findAllByUserId(userId: UUID): List<Habit>
    fun findAllByStatus(status: String): List<Habit>
}