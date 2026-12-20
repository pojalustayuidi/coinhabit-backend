package com.coinhabit.savings_service.listener

import com.coinhabit.savings_service.repository.Reversals
import com.coinhabit.savings_service.repository.SavingsReversal
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class Revocation(
    val version: Int,
    val eventId: UUID,
    val originalEventId: UUID,
    val userId: UUID,
    val habitId: UUID,
    val successfulDay: LocalDate,
    val amount: BigDecimal,
    val occurredAt: Instant
)

@Component
class RevocationListener(private val reversals: Reversals) {
    @Transactional
    @RabbitListener(queues = ["coinhabit.savings.revoked"])
    fun receive(event: Revocation) {
        require(event.version == 1 && event.amount.signum() >= 0)
        val prior = reversals.findByOriginalEventId(event.originalEventId)
        if (prior != null) {
            require(prior.userId == event.userId && prior.habitId == event.habitId &&
                prior.successfulDay == event.successfulDay && prior.amount.compareTo(event.amount) == 0)
            return
        }
        reversals.save(SavingsReversal(event.eventId, event.originalEventId, event.userId,
            event.habitId, event.successfulDay, event.amount, event.occurredAt))
    }
}
