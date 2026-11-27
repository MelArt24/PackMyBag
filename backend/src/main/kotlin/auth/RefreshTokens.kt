package com.am24.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.util.Base64
import java.util.HexFormat

internal object RefreshTokens {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val format = Regex("[A-Za-z0-9_-]{43}")

    fun generate(): String = encoder.encodeToString(ByteArray(32).also(random::nextBytes))

    fun isValidFormat(token: String): Boolean = format.matches(token)

    fun hash(token: String): String = HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.US_ASCII))
    )

    fun expiresAt(issuedAt: OffsetDateTime, sessionExpiresAt: OffsetDateTime): OffsetDateTime =
        minOf(issuedAt.plusDays(30), sessionExpiresAt)
}
