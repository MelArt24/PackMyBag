package com.am24.login

import com.am24.auth.RefreshTokens
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import javax.sql.DataSource

internal class LoginCredentials(
    val userId: UUID,
    val passwordHash: String
)

internal class LoginRepository(
    private val dataSource: DataSource
) {
    fun findCredentials(normalizedEmail: String): LoginCredentials? {
        val sql = "SELECT id, password_hash FROM users WHERE lower(email) = ?"

        return dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setString(1, normalizedEmail)
                statement.executeQuery().use { result ->
                    if (result.next()) {
                        LoginCredentials(result.getObject("id",UUID::class.java), result.getString("password_hash"))
                    } else {
                        null
                    }
                }
            }
        }
    }

    fun createSession(
        userId: UUID,
        refreshTokenHash: String,
        issuedAt: Instant
    ): UUID {
        val sql = """
            WITH new_session AS (
                INSERT INTO auth_sessions (user_id, created_at, expires_at)
                VALUES (?, ?, ?)
                RETURNING id
            )
            INSERT INTO refresh_tokens (session_id, token_hash, created_at, expires_at)
            SELECT id, ?, ?, ? FROM new_session
            RETURNING session_id
        """.trimIndent()
        val createdAt = issuedAt.atOffset(ZoneOffset.UTC)
        val sessionExpiresAt = createdAt.plusDays(365)
        val refreshExpiresAt = RefreshTokens.expiresAt(createdAt, sessionExpiresAt)

        return dataSource.connection.use { connection ->
            connection.prepareStatement(sql).use { statement ->
                statement.setObject(1, userId)
                statement.setObject(2, createdAt)
                statement.setObject(3, sessionExpiresAt)
                statement.setString(4, refreshTokenHash)
                statement.setObject(5, createdAt)
                statement.setObject(6, refreshExpiresAt)

                statement.executeQuery().use { result ->
                    check(result.next())
                    result.getObject("session_id", UUID::class.java)
                }
            }
        }
    }
}
