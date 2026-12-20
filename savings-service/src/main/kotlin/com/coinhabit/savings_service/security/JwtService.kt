
package com.coinhabit.savings_service.security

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
