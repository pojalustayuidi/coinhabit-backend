package com.coinhabit.game

import jakarta.persistence.*
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.amqp.core.*
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.context.annotation.Bean
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.UUID

@SpringBootApplication
class Game {
    @Bean
    fun topology(): Declarables {
        val exchange = TopicExchange("habit.events")
        val dlx = FanoutExchange("game.failed")
        val failed = Queue("game.dlq")
        val queue = QueueBuilder.durable("coinhabit.game.days").deadLetterExchange(dlx.name).build()
        return Declarables(exchange, dlx, queue, failed, BindingBuilder.bind(failed).to(dlx),
            *listOf("habit.day.passed", "habit.day.revoked", "habit.relapsed").map {
                BindingBuilder.bind(queue).to(exchange).with(it)
            }.toTypedArray())
    }
}

fun main(args: Array<String>) { runApplication<Game>(*args) }

@Entity
@Table(name = "game_facts")
class Fact(@Id val id: UUID, val userId: UUID, val habitId: UUID, val dayDate: LocalDate, val success: Boolean,
    @Column(nullable = false) val startsSeries: Boolean = false)

@Entity
@Table(name = "competitors")
class Competitor(@Id val id: UUID, @Column(name="alias_name", length=80) val nickname: String,
    val joinedOn: LocalDate)

interface Competitors : JpaRepository<Competitor, UUID>

interface Facts : JpaRepository<Fact, UUID> {
    fun findAllByUserId(userId: UUID): List<Fact>
    // Reduce corrections before counting distinct successful habits per day.
    // The left join retains new competitors with no eligible days.
    @Query(value = """
        with successful as (
            select f.user_id, f.day_date, f.habit_id
            from game_facts f join competitors c on c.id = f.user_id
            where f.day_date > c.joined_on and f.day_date < :today
            group by f.user_id, f.day_date, f.habit_id
            having bool_and(f.success)
        ), daily as (
            select user_id, day_date,
                   case count(*) when 1 then 10 when 2 then 13 else 15 end as points
            from successful group by user_id, day_date
        )
        select c.id as id, c.alias_name as nickname, coalesce(sum(d.points), 0) as xp
        from competitors c left join daily d on d.user_id = c.id
        group by c.id, c.alias_name, c.joined_on
        order by xp desc, c.joined_on, c.id
        limit :pageSize offset :skipRows
    """, nativeQuery = true)
    fun ranked(today: LocalDate, pageSize: Int, skipRows: Int): List<BoardRow>
}

interface BoardRow {
    val id: UUID
    val nickname: String
    val xp: Long
}

@Component
class GameListener(private val facts: Facts) {
    private val json = com.fasterxml.jackson.databind.ObjectMapper()

    @RabbitListener(queues = ["coinhabit.game.days"])
    @Transactional
    fun receive(message: Message) {
        val body = json.readTree(message.body)
        val route = message.messageProperties.receivedRoutingKey
        require(route in setOf("habit.day.passed", "habit.day.revoked", "habit.relapsed"))
        val id = UUID.fromString(body.path("eventId").asText())
        if (facts.existsById(id)) return
        facts.save(Fact(id, UUID.fromString(body.path("userId").asText()),
            UUID.fromString(body.path("habitId").asText()), LocalDate.parse(body.path("successfulDay").asText()),
            route == "habit.day.passed", body.path("currentStreakDays").asInt() == 1))
    }
}
