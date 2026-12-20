
package com.coinhabit.habit_service.controller

import com.coinhabit.habit_service.dto.HabitRequest
import com.coinhabit.habit_service.dto.HabitResponse
import com.coinhabit.habit_service.service.HabitService
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/habits")
@Validated
@SecurityRequirement(name = "Bearer Authentication")
class HabitController(
    private val habitService: HabitService
) {

    private fun getCurrentUserId(): UUID {
        val authentication =
            SecurityContextHolder.getContext().authentication

        val userIdString = authentication?.principal as? String
            ?: throw SecurityException(
                "Пользователь не авторизован"
            )

        return UUID.fromString(userIdString)
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createHabits(
        @RequestBody @Valid requests: List<@Valid HabitRequest>
    ) {
        val userId = getCurrentUserId()
        habitService.createHabits(userId, requests)
        org.slf4j.LoggerFactory.getLogger(HabitController::class.java).info("habit.created count={}", requests.size)
    }

    @GetMapping
    @ResponseStatus(HttpStatus.OK)
    fun getUserHabits(@RequestParam(required = false) status: String?): List<HabitResponse> {
        val userId = getCurrentUserId()
        return habitService.getUserHabits(userId, status)
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun updateHabit(
        @PathVariable id: UUID,
        @RequestBody @Valid request: HabitRequest
    ) {
        val userId = getCurrentUserId()

        habitService.updateHabit(
            habitId = id,
            userId = userId,
            request = request
        )
    }

    @PatchMapping("/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun archiveHabit(
        @PathVariable id: UUID
    ) {
        val userId = getCurrentUserId()

        habitService.archiveHabit(
            habitId = id,
            userId = userId
        )
    }

    @PostMapping("/{id}/relapse")
    @ResponseStatus(HttpStatus.OK)
    fun relapseHabit(
        @PathVariable id: UUID
    ) {
        val userId = getCurrentUserId()
        habitService.relapseHabit(id, userId)
    }

    @GetMapping("/{id}")
    fun getHabit(@PathVariable id: UUID) = habitService.getHabit(id, getCurrentUserId())

    @PatchMapping("/{id}")
    fun patch(@PathVariable id: UUID, @RequestBody request: com.coinhabit.habit_service.dto.HabitPatch) =
        habitService.patch(id, getCurrentUserId(), request)

    @PostMapping("/{id}/archive")
    fun archive(@PathVariable id: UUID) = habitService.archiveHabit(id, getCurrentUserId())

    @PostMapping("/{id}/restore")
    fun restore(@PathVariable id: UUID) = habitService.restore(id, getCurrentUserId())

    @GetMapping("/{id}/history")
    fun history(@PathVariable id: UUID,
        @RequestParam(required = false) from: java.time.LocalDate?,
        @RequestParam(required = false) to: java.time.LocalDate?) =
        habitService.history(id, getCurrentUserId(), from, to)

    @GetMapping("/{id}/stats")
    fun stats(@PathVariable id: UUID) = habitService.stats(id, getCurrentUserId())

    @PostMapping("/{id}/relapses")
    fun report(@PathVariable id: UUID, @RequestBody request: RelapseRequest):
        org.springframework.http.ResponseEntity<com.coinhabit.habit_service.service.Report> {
        val result = habitService.report(id, getCurrentUserId(), requireNotNull(request.relapseDate))
        return org.springframework.http.ResponseEntity.status(if (result.created) 201 else 200).body(result)
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException::class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidInput() = mapOf("status" to 400, "message" to "Некорректный формат данных")
}

data class RelapseRequest(val relapseDate: java.time.LocalDate? = null)
