package com.am24

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.server.application.Application
import io.ktor.server.auth.authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.config.ApplicationConfig
import java.time.Instant
import java.util.Base64
import java.util.UUID

internal class AccessTokens(config: ApplicationConfig) {
    private val issuer = "packmybag"
    private val audience = "packmybag-api"
    private val algorithm = Algorithm.HMAC256(loadSigningKey(config))

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(issuer)
        .withAudience(audience)
        .withClaimPresence("iat")
        .withClaimPresence("exp")
        .build()

    fun issue(
        userId: UUID,
        sessionId: UUID,
        issuedAt: Instant,
        lifetimeSeconds: Long = LIFETIME_SECONDS
    ): String = JWT.create()
        .withSubject(userId.toString())
        .withClaim("sid", sessionId.toString())
        .withJWTId(UUID.randomUUID().toString())
        .withIssuer(issuer)
        .withAudience(audience)
        .withIssuedAt(issuedAt)
        .withExpiresAt(issuedAt.plusSeconds(lifetimeSeconds))
        .sign(algorithm)

    companion object {
        const val LIFETIME_SECONDS = 900L

        private fun loadSigningKey(config: ApplicationConfig): ByteArray {
            val encodedKey = config.propertyOrNull("auth.jwtSigningKey")?.getString()
            val key = encodedKey?.let {
                runCatching {
                    Base64.getDecoder().decode(it)
                }.getOrNull()
            }
            require(key != null && key.size >= 32) {
                "AUTH_JWT_SIGNING_KEY must encode at least 32 random bytes in Base64"
            }
            return key
        }
    }
}

internal fun Application.configureSecurity(accessTokens: AccessTokens) {
    authentication {
        jwt {
            realm = "PackMyBag"
            verifier(accessTokens.verifier)
            validate { credential ->
                val payload = credential.payload
                val subject = payload.subject
                val userId = subject?.let {
                    runCatching {
                        UUID.fromString(it)
                    }.getOrNull()
                }
                if (userId != null &&
                    userId.toString() == subject &&
                    payload.issuedAt != null &&
                    payload.expiresAt != null
                ) {
                    JWTPrincipal(payload)
                } else {
                    null
                }
            }
        }
    }
}
