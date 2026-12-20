
package com.coinhabit.savings_service.controller

import com.coinhabit.savings_service.service.SavingsSummaryService
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.math.BigDecimal
import java.util.UUID
import java.time.LocalDate
import java.time.ZoneOffset
import com.coinhabit.savings_service.service.SavingsAnalytics
import com.coinhabit.savings_service.service.Period
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus

@RestController
@RequestMapping("/api/savings")
class SavingsController(
    private val reports: SavingsAnalytics,
    private val savingsSummaryService: SavingsSummaryService
) {

    @GetMapping("/by-habit")
    fun byHabit(@AuthenticationPrincipal userId: UUID) = reports.byHabit(userId)

    @GetMapping("/analytics")
    fun analytics(@AuthenticationPrincipal userId: UUID,
        @RequestParam(defaultValue = "DAY") period: String,
        @RequestParam(required = false) from: LocalDate?,
        @RequestParam(required = false) to: LocalDate?,
        @RequestParam(required = false) habitId: UUID?) =
        (to ?: LocalDate.now(ZoneOffset.UTC)).let { end ->
            reports.analytics(userId, Period.valueOf(period.uppercase()), from ?: end.minusDays(29), end, habitId)
        }

    @GetMapping("/transactions")
    fun transactions(@AuthenticationPrincipal userId: UUID,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) habitId: UUID?) = reports.journal(userId, page, size, habitId)

    @ResponseStatus(org.springframework.http.HttpStatus.BAD_REQUEST)
    @ExceptionHandler(IllegalArgumentException::class, java.time.DateTimeException::class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException::class)
    fun invalidParameters() = mapOf("status" to 400, "message" to "Некорректные параметры запроса")

    @GetMapping("/me", "/summary")
    fun getMySavings(
        @AuthenticationPrincipal userId: UUID
    ): SavingsSummaryResponse {

        // userId получаем из проверенного JWT,
        // а не из параметров HTTP-запроса.
        val totalSaved = savingsSummaryService
            .getConfirmedTotal(userId)

        return SavingsSummaryResponse(
            totalSaved = totalSaved
        )
    }
}

data class SavingsSummaryResponse(
    val totalSaved: BigDecimal
)
