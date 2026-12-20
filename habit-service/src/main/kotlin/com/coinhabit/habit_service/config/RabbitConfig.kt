
@file:Suppress("DEPRECATION", "removal")

package com.coinhabit.habit_service.config

import com.fasterxml.jackson.databind.SerializationFeature
import org.springframework.amqp.core.*
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter
import org.springframework.amqp.support.converter.JacksonUtils
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class RabbitConfig {

    @Bean
    fun habitEventsExchange(): TopicExchange {
        return TopicExchange("habit.events")
    }

    // Declare durable destinations before publishing, even on a new broker
    // while one of the downstream services is still starting.
    @Bean
    fun destinations(habitEventsExchange: TopicExchange): Declarables {
        val savingsDlx = DirectExchange("coinhabit.savings.dlx")
        val failed = Queue("coinhabit.savings.days.dlq")
        val failedKey = "coinhabit.savings.days.failed"
        fun savingsQueue(name: String) = QueueBuilder.durable(name)
            .deadLetterExchange(savingsDlx.name).deadLetterRoutingKey(failedKey).build()
        val days = savingsQueue("coinhabit.savings.days")
        val revoked = savingsQueue("coinhabit.savings.revoked")
        val gameDlx = FanoutExchange("game.failed")
        val game = QueueBuilder.durable("coinhabit.game.days").deadLetterExchange(gameDlx.name).build()
        val gameFailed = Queue("game.dlq")
        fun route(queue: Queue, key: String) = BindingBuilder.bind(queue).to(habitEventsExchange).with(key)
        return Declarables(
            savingsDlx, failed, days, revoked, gameDlx, game, gameFailed,
            BindingBuilder.bind(failed).to(savingsDlx).with(failedKey),
            BindingBuilder.bind(gameFailed).to(gameDlx),
            route(days, "habit.day.passed"), route(revoked, "habit.day.revoked"),
            route(game, "habit.day.passed"), route(game, "habit.day.revoked"), route(game, "habit.relapsed")
        )
    }

    @Bean
    fun messageConverter(): Jackson2JsonMessageConverter {

        val objectMapper = JacksonUtils
            .enhancedObjectMapper()

        // Даты отправляем строками ISO-8601:
        // "2026-10-30", а не [2026, 10, 30].
        objectMapper.disable(
            SerializationFeature.WRITE_DATES_AS_TIMESTAMPS
        )

        return Jackson2JsonMessageConverter(
            objectMapper
        )
    }
}
