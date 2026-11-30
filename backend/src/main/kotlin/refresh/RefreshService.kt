package com.am24.refresh

import com.am24.AccessTokens
import com.am24.auth.RefreshTokens
import com.am24.auth.TokenResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.temporal.ChronoUnit

internal class RefreshService(
    private val repository: RefreshRepository,
    private val accessTokens: AccessTokens
) {
    suspend fun refresh(currentToken: String): TokenResponse? = withContext(Dispatchers.IO) {
        val replacement = RefreshTokens.generate()
        repository.rotate(
            RefreshTokens.hash(currentToken),
            RefreshTokens.hash(replacement)
        ) { userId, sessionId, now, expiresAt ->
            val issuedAt = now.toInstant().truncatedTo(ChronoUnit.SECONDS)
            val remainingSeconds = expiresAt.toEpochSecond() - issuedAt.epochSecond
            val lifetime = minOf(remainingSeconds, AccessTokens.LIFETIME_SECONDS)
            if (lifetime <= 0) return@rotate null

            val accessToken = accessTokens.issue(userId, sessionId, issuedAt, lifetime)

            TokenResponse(
                accessToken,
                replacement,
                "Bearer",
                lifetime
            )
        }
    }
}
