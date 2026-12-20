package com.coinhabit.game

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.Date
import javax.crypto.SecretKey
import io.jsonwebtoken.JwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.HttpStatusEntryPoint
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
@Service
class JwtService(
    @Value("\${jwt.secret}")
    private val secret: String
) {

    private val signingKey: SecretKey = Keys.hmacShaKeyFor(
        secret.toByteArray(StandardCharsets.UTF_8)
    )

    @Value("\${AUTH_SESSION_URL:http://localhost:8080/api/auth/session}")
    private lateinit var sessionUrl: String

    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()

    private fun verifiedClaims(token: String): io.jsonwebtoken.Claims {
        val claims = Jwts.parser().verifyWith(signingKey).build().parseSignedClaims(token).payload
        require(claims.expiration?.after(Date()) == true)
        val id = requireNotNull(claims["userId"] as? String)
        require(UUID.fromString(id).toString() == id && claims.subject == id)
        require(claims["guest"] == null || claims["guest"] is Boolean)
        return claims
    }

    fun registered(token: String) = verifiedClaims(token)["guest"] == false

    fun extractUserId(token: String): UUID {
        val claims = verifiedClaims(token)
        return UUID.fromString(claims.subject)
    }

    fun isTokenValid(token: String): Boolean = runCatching { verifiedClaims(token) }.isSuccess

    // A guest can upgrade before exp. Only Auth knows whether the guest still exists.
    fun authenticate(token: String): UUID {
        val claims = verifiedClaims(token)
        if (claims["guest"] != false) {
            val request = HttpRequest.newBuilder(URI.create(sessionUrl))
                .timeout(Duration.ofSeconds(3))
                .header("Authorization", "Bearer $token")
                .GET().build()
            val status = try {
                client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw java.io.IOException(e)
            }
            when (status) {
                204 -> Unit
                401, 403 -> throw IllegalArgumentException("Inactive guest")
                else -> throw java.io.IOException("Auth unavailable")
            }
        }
        return UUID.fromString(claims.subject)
    }
}

class JwtAuthenticationFilter(
    private val jwtService: JwtService
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {

        val authHeader = request.getHeader(
            HttpHeaders.AUTHORIZATION
        )

        // Если токен не передан, продолжаем обработку.
        // Позже SecurityConfig запретит доступ
        // к защищённым API без авторизации.
        if (
            authHeader == null ||
            !authHeader.startsWith("Bearer ")
        ) {
            filterChain.doFilter(request, response)
            return
        }

        val token = authHeader
            .removePrefix("Bearer ")
            .trim()

        // Проверяем подпись и срок действия JWT.
        val userId = try {
            jwtService.authenticate(token)
        } catch (_: java.io.IOException) {
            response.status = 503
            return
        } catch (e: JwtException) {
            rejectRequest(response)
            return
        } catch (e: IllegalArgumentException) {
            rejectRequest(response)
            return
        }

        // Сохраняем подтверждённый userId
        // в контексте безопасности.
        val authentication =
            UsernamePasswordAuthenticationToken(
                userId,
                null,
                emptyList()
            )

        val context = SecurityContextHolder
            .createEmptyContext()

        context.authentication = authentication

        SecurityContextHolder.setContext(context)

        filterChain.doFilter(request, response)
    }

    private fun rejectRequest(
        response: HttpServletResponse
    ) {
        SecurityContextHolder.clearContext()

        response.sendError(
            HttpServletResponse.SC_UNAUTHORIZED,
            "Invalid or expired token"
        )
    }
}

@Configuration
@EnableWebSecurity
class SecurityConfig {

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        jwtService: JwtService
    ): SecurityFilterChain {

        return http
            .csrf { csrf ->
                csrf.disable()
            }
            .cors { cors ->
                cors.disable()
            }
            .sessionManagement { session ->
                session.sessionCreationPolicy(
                    SessionCreationPolicy.STATELESS
                )
            }
            .authorizeHttpRequests { requests ->
                requests
                    .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers("/api/gamification/**")
                    .authenticated()
                    .anyRequest()
                    .denyAll()
            }
            .exceptionHandling { exceptions ->
                exceptions.authenticationEntryPoint(
                    HttpStatusEntryPoint(
                        HttpStatus.UNAUTHORIZED
                    )
                )
            }
            .httpBasic { basic ->
                basic.disable()
            }
            .formLogin { form ->
                form.disable()
            }
            .addFilterBefore(
                JwtAuthenticationFilter(jwtService),
                UsernamePasswordAuthenticationFilter::class.java
            )
            .build()
    }
}