
package com.coinhabit.savings_service.repository

import com.coinhabit.savings_service.entity.SavingsTransaction
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

interface SavingsTransactionRepository :
    JpaRepository<SavingsTransaction, UUID> {

    fun existsByEventId(
        eventId: UUID
    ): Boolean

    fun existsByHabitIdAndSuccessfulDay(
        habitId: UUID,
        successfulDay: LocalDate
    ): Boolean

    @Query(
        """
        SELECT COALESCE(SUM(t.savedAmount), 0)
        FROM SavingsTransaction t
        WHERE t.userId = :userId
          AND NOT EXISTS (
            SELECT r.id FROM SavingsReversal r
            WHERE r.originalEventId = t.eventId AND r.userId = t.userId
              AND r.habitId = t.habitId AND r.successfulDay = t.successfulDay
          )
        """
    )
    fun getTotalSavedByUserId(
        @Param("userId") userId: UUID
    ): BigDecimal
}

@jakarta.persistence.Entity
@jakarta.persistence.Table(name = "savings_reversals")
class SavingsReversal(
    @jakarta.persistence.Id val id: UUID,
    @jakarta.persistence.Column(nullable = false, unique = true) val originalEventId: UUID,
    @jakarta.persistence.Column(nullable = false) val userId: UUID,
    @jakarta.persistence.Column(nullable = false) val habitId: UUID,
    @jakarta.persistence.Column(nullable = false) val successfulDay: LocalDate,
    @jakarta.persistence.Column(nullable = false, precision = 14, scale = 2) val amount: BigDecimal,
    @jakarta.persistence.Column(nullable = false) val occurredAt: java.time.Instant
)

interface Reversals : JpaRepository<SavingsReversal, UUID> {
    fun findByOriginalEventId(originalEventId: UUID): SavingsReversal?
}
