package com.am24.login

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class AccessTokensTest {
    private val tokens = AccessTokens(testSigningConfig())

    @Test
    fun `access tokens can use a shorter lifetime and are distinct within one second`() {
        val userId = UUID.randomUUID()
        val sessionId = UUID.randomUUID()
        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val first = tokens.issue(userId, sessionId, issuedAt, 120)
        val second = tokens.issue(userId, sessionId, issuedAt, 120)

        assertNotEquals(tokens.verifier.verify(first).id, tokens.verifier.verify(second).id)
        assertEquals(issuedAt.plusSeconds(120), tokens.verifier.verify(first).expiresAtAsInstant)
    }

    @Test
    fun `access token uses HS256 and expires after 15 minutes`() {
        val userId = UUID.randomUUID()
        val sessionId = UUID.randomUUID()
        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val token = tokens.verifier.verify(tokens.issue(userId, sessionId, issuedAt))

        assertEquals("HS256", token.algorithm)
        assertEquals(userId.toString(), token.subject)
        assertEquals(sessionId.toString(), token.getClaim("sid").asString())
        assertEquals("packmybag", token.issuer)
        assertEquals(listOf("packmybag-api"), token.audience)
        assertEquals(issuedAt, token.issuedAtAsInstant)
        assertEquals(issuedAt.plusSeconds(900), token.expiresAtAsInstant)
        assertFailsWith<JWTVerificationException> {
            tokens.verifier.verify(tokens.issue(userId, sessionId, issuedAt.minusSeconds(901)))
        }
        assertFailsWith<JWTVerificationException> {
            AccessTokens(testSigningConfig(2)).verifier.verify(tokens.issue(userId, sessionId, issuedAt))
        }
    }

    @Test
    fun `missing malformed and short signing keys are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            AccessTokens(MapApplicationConfig())
        }
        for (key in listOf("!", Base64.getEncoder().encodeToString(ByteArray(31)))) {
            assertFailsWith<IllegalArgumentException> {
                AccessTokens(MapApplicationConfig("auth.jwtSigningKey" to key))
            }
        }
    }

    @Test
    fun `protected routes require a valid user identity in the access token`() = testApplication {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            routing {
                authenticate {
                    get("/protected") {
                        call.respondText(checkNotNull(call.principal<JWTPrincipal>()?.payload?.subject))
                    }
                }
            }
        }

        val now = Instant.now()
        val validToken = tokens.issue(UUID.randomUUID(), UUID.randomUUID(), now)
        val invalidSubjectToken = JWT.create()
            .withSubject("invalid-user-id")
            .withIssuer("packmybag")
            .withAudience("packmybag-api")
            .withIssuedAt(now)
            .withExpiresAt(now.plusSeconds(900))
            .sign(Algorithm.HMAC256(ByteArray(32) { 1 }))

        assertEquals(
            HttpStatusCode.OK,
            client.get("/protected") {
                bearerAuth(validToken)
            }.status)
        assertEquals(
            HttpStatusCode.Unauthorized,
            client.get("/protected") {
                bearerAuth(invalidSubjectToken)
            }.status
        )
    }
}

internal fun testSigningConfig(byte: Byte = 1): MapApplicationConfig = MapApplicationConfig(
    "auth.jwtSigningKey" to Base64.getEncoder().encodeToString(ByteArray(32) { byte })
)
