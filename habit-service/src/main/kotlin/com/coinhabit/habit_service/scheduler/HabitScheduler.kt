package com.coinhabit.habit_service.scheduler

import com.coinhabit.habit_service.repository.HabitRepository
import com.coinhabit.habit_service.service.HabitService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock

@org.springframework.context.annotation.Configuration
class HabitTimeConfig {
    @org.springframework.context.annotation.Bean
    fun clock(): Clock = Clock.systemUTC()
}

@Component
class HabitScheduler(private val habits: HabitRepository, private val service: HabitService) {
    private val logger = org.slf4j.LoggerFactory.getLogger(HabitScheduler::class.java)

    @Scheduled(cron = "0 */5 * * * *", zone = "UTC")
    fun processDailyHabits() {
        for (id in habits.activeIds()) {
            try {
                service.process(id)
            } catch (e: Exception) {
                logger.error("Could not process habit {}", id, e)
            }
        }
    }
}
