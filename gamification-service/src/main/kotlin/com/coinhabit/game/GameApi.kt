package com.coinhabit.game

import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

data class Level(val xp: Long, val level: Int, val nextLevelXp: Long)
data class DailyXp(val date: LocalDate, val habits: Int, val xp: Int)
data class Achievement(val code: String, val target: Int, val progress: Int, val earned: Boolean)
data class Rank(val rank: Int, val nickname: String, val xp: Long, val level: Int, val mine: Boolean)
data class Join(val nickname: String)

class Score(facts: List<Fact>) {
    // A relapse or reversal wins regardless of delivery order.
    private val starts = facts.filter { it.startsSeries }.map { it.habitId to it.dayDate }.toSet()
    private val valid = facts.groupBy { it.habitId to it.dayDate }
        .filterValues { day -> day.all { it.success } }.keys
    val days = valid.groupingBy { it.second }.eachCount().map { (date, count) ->
        DailyXp(date, count, when (count) { 1 -> 10; 2 -> 13; else -> 15 })
    }.sortedByDescending { it.date }
    val progress = level(days.sumOf { it.xp.toLong() })

    fun badges(): List<Achievement> {
        var best = 0
        for ((habit, dates) in valid.groupBy({ it.first }, { it.second })) {
            var last: LocalDate? = null
            var length = 0
            for (day in dates.sorted()) {
                length = if (last?.plusDays(1) == day && (habit to day) !in starts) length + 1 else 1
                best = maxOf(best, length)
                last = day
            }
        }
        return listOf(1, 3, 7, 14, 30, 60, 100).map {
            Achievement("STREAK_$it", it, minOf(best, it), best >= it)
        } + listOf(100, 500, 1000).map {
            Achievement("XP_$it", it, minOf(progress.xp, it.toLong()).toInt(), progress.xp >= it)
        }
    }

    companion object {
        fun level(xp: Long): Level {
            var level = 1
            var threshold = 70L
            while (xp >= threshold) {
                level++
                threshold += 70 + 30L * (level - 1)
            }
            return Level(xp, level, threshold)
        }
    }
}

@RestController
@RequestMapping("/api/gamification")
@Transactional(readOnly = true)
class GameApi(private val facts: Facts, private val competitors: Competitors, private val jwt: JwtService) {
    private fun score(id: UUID) = Score(facts.findAllByUserId(id))

    @GetMapping("/progress")
    fun progress(@AuthenticationPrincipal id: UUID) = score(id).progress

    @GetMapping("/achievements")
    fun badges(@AuthenticationPrincipal id: UUID) = score(id).badges()

    @GetMapping("/transactions")
    fun days(@AuthenticationPrincipal id: UUID, @RequestParam(defaultValue="30") limit: Int,
             @RequestParam(defaultValue="0") offset: Int): List<DailyXp> {
        checkPage(limit, offset)
        return score(id).days.drop(offset).take(limit)
    }

    private fun checkPage(limit: Int, offset: Int) {
        if (limit !in 1..100 || offset < 0) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
    }

    @PutMapping("/leaderboard/me")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun join(@AuthenticationPrincipal id: UUID, @RequestHeader("Authorization") header: String,
             @RequestBody request: Join) {
        if (!jwt.registered(header.removePrefix("Bearer ").trim())) throw ResponseStatusException(HttpStatus.FORBIDDEN)
        val name = request.nickname.trim()
        if (!name.matches(Regex("[\\p{L}\\p{N}_ -]{2,32}"))) throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        val joined = competitors.findById(id).orElse(null)?.joinedOn ?: LocalDate.now(ZoneOffset.UTC)
        competitors.save(Competitor(id, name, joined))
    }

    @DeleteMapping("/leaderboard/me")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun leave(@AuthenticationPrincipal id: UUID) = competitors.deleteById(id)

    @GetMapping("/leaderboard")
    fun board(@AuthenticationPrincipal id: UUID, @RequestParam(defaultValue="20") limit: Int,
              @RequestParam(defaultValue="0") offset: Int): List<Rank> {
        checkPage(limit, offset)
        val scores = facts.ranked(LocalDate.now(ZoneOffset.UTC)).groupBy { it.userId }
            .mapValues { Score(it.value).progress }
        return competitors.findAll().sortedWith(compareByDescending<Competitor> { scores[it.id]?.xp ?: 0L }
            .thenBy { it.joinedOn }.thenBy { it.id }).drop(offset).take(limit).mapIndexed { i, player ->
                val result = scores[player.id] ?: Score.level(0)
                Rank(offset + i + 1, player.nickname, result.xp, result.level, player.id == id)
            }
    }
}
