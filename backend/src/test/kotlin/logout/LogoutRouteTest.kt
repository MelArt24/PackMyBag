package com.am24.logout

import com.am24.AccessTokens
import com.am24.configureRoutes
import com.am24.configureSecurity
import com.am24.login.testSigningConfig
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class LogoutRouteTest {
    private val tokens = AccessTokens(testSigningConfig())

    @Test
    fun `logout passes verified user and session IDs to the service`() = testApplication {
        environment { config = MapApplicationConfig() }
        val userId = UUID.randomUUID()
        val sessionId = UUID.randomUUID()
        val calls = mutableListOf<Pair<UUID, UUID>>()
        application {
            configureSecurity(tokens)
            configureRoutes(
                logout = { user, session -> calls.add(user to session) },
                register = { _, _, _ -> error("Registration is not part of this test") }
            )
        }

        val token = tokens.issue(userId, sessionId, Instant.now())
        val response = client.post("/auth/logout") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals(listOf(userId to sessionId), calls)
    }

    @Test
    fun `logout rejects missing credentials and invalid session claims`() = testApplication {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureRoutes(
                logout = { _, _ -> error("Invalid credentials reached the service") },
                register = { _, _, _ -> error("Registration is not part of this test") }
            )
        }

        val now = Instant.now()
        val legacyToken = JWT.create()
            .withSubject(UUID.randomUUID().toString())
            .withIssuer("packmybag")
            .withAudience("packmybag-api")
            .withIssuedAt(now)
            .withExpiresAt(now.plusSeconds(900))
        val signer = Algorithm.HMAC256(ByteArray(32) { 1 })
        val invalidTokens = listOf(
            null,
            legacyToken.sign(signer),
            legacyToken.withClaim("sid", "1-1-1-1-1").sign(signer),
            tokens.issue(UUID.randomUUID(), UUID.randomUUID(), now.minusSeconds(901))
        )

        for (token in invalidTokens) {
            val response = client.post("/auth/logout") {
                if (token != null) bearerAuth(token)
            }
            assertEquals(HttpStatusCode.Unauthorized, response.status)
            assertEquals(true, response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer"))
        }
    }
}
