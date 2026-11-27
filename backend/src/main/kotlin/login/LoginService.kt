package com.am24.login

import com.am24.AccessTokens
import com.am24.registration.hash
import com.am24.registration.verifyPassword
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.HexFormat

private const val MAX_PARALLEL_PASSWORD_CHECKS = 2

internal class LoginService(
    private val repository: LoginRepository,
    private val accessTokens: AccessTokens
) {
    private val random = SecureRandom()
    private val tokenEncoder = Base64.getUrlEncoder().withoutPadding()
    private val passwordDispatcher = Dispatchers.Default.limitedParallelism(MAX_PARALLEL_PASSWORD_CHECKS)
    private val dummyPasswordHash = hash(randomTokenValue())

    suspend fun login(normalizedEmail: String, password: String): LoginResponse? {
        val credentials = withContext(Dispatchers.IO) {
            repository.findCredentials(normalizedEmail)
        }
        val matches = withContext(passwordDispatcher) {
            verifyPassword(password, credentials?.passwordHash ?: dummyPasswordHash)
        }
        if (!matches || credentials == null) return null

        val issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val refreshToken = randomTokenValue()
        val refreshTokenHash = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(refreshToken.toByteArray(Charsets.US_ASCII))
        )
        val accessToken = accessTokens.issue(credentials.userId, issuedAt)

        withContext(Dispatchers.IO) {
            repository.createSession(
                credentials.userId,
                refreshTokenHash,
                issuedAt
            )
        }

        return LoginResponse(
            accessToken,
            refreshToken,
            "Bearer",
            AccessTokens.LIFETIME_SECONDS
        )
    }

    private fun randomTokenValue(): String =
        tokenEncoder.encodeToString(ByteArray(32).also(random::nextBytes))
}
