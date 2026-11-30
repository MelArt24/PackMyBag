package com.am24.login

import com.am24.AccessTokens
import com.am24.auth.RefreshTokens
import com.am24.auth.TokenResponse
import com.am24.registration.hash
import com.am24.registration.verifyPassword
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val MAX_PARALLEL_PASSWORD_CHECKS = 2

internal class LoginService(
    private val repository: LoginRepository,
    private val accessTokens: AccessTokens
) {
    private val passwordDispatcher = Dispatchers.Default.limitedParallelism(MAX_PARALLEL_PASSWORD_CHECKS)
    private val dummyPasswordHash = hash(RefreshTokens.generate())

    suspend fun login(normalizedEmail: String, password: String): TokenResponse? {
        val credentials = withContext(Dispatchers.IO) {
            repository.findCredentials(normalizedEmail)
        }
        val matches = withContext(passwordDispatcher) {
            verifyPassword(password, credentials?.passwordHash ?: dummyPasswordHash)
        }
        if (!matches || credentials == null) return null

        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val refreshToken = RefreshTokens.generate()
        val refreshTokenHash = RefreshTokens.hash(refreshToken)

        val sessionId = withContext(Dispatchers.IO) {
            repository.createSession(
                credentials.userId,
                refreshTokenHash,
                issuedAt
            )
        }

        val accessToken = accessTokens.issue(credentials.userId, sessionId, issuedAt)

        return TokenResponse(
            accessToken,
            refreshToken,
            "Bearer",
            AccessTokens.LIFETIME_SECONDS
        )
    }
}
