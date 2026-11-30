package com.am24.refresh

import com.am24.auth.RefreshTokens
import com.am24.auth.TokenResponse
import java.sql.Connection
import java.time.OffsetDateTime
import java.util.UUID
import javax.sql.DataSource

internal class RefreshRepository(private val dataSource: DataSource) {
    fun rotate(
        currentHash: String,
        replacementHash: String,
        issueTokens: (UUID, UUID, OffsetDateTime, OffsetDateTime) -> TokenResponse?
    ): TokenResponse? = dataSource.connection.use {
        connection ->
            connection.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
            connection.autoCommit = false
            try {
                val response = rotateLocked(
                    connection,
                    currentHash,
                    replacementHash,
                    issueTokens
                )
                connection.commit()
                response
            } catch (failure: Throwable) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Throwable) {
                    if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
    }

    private fun rotateLocked(
        connection: Connection,
        currentHash: String,
        replacementHash: String,
        issueTokens: (UUID, UUID, OffsetDateTime, OffsetDateTime) -> TokenResponse?
    ): TokenResponse? {
        val lockSql = """
            SELECT s.id, s.user_id, s.expires_at, s.revoked_at
            FROM refresh_tokens t JOIN auth_sessions s ON s.id = t.session_id
            WHERE t.token_hash = ?
            FOR UPDATE OF s
        """.trimIndent()
        val session = connection.prepareStatement(lockSql).use { statement ->
            statement.setString(1, currentHash)
            statement.executeQuery().use { row ->
                if (!row.next()) return null
                if (row.getObject("revoked_at") != null) return null
                LockedSession(
                    row.getObject("id", UUID::class.java),
                    row.getObject("user_id", UUID::class.java),
                    row.getObject("expires_at", OffsetDateTime::class.java)
                )
            }
        }

        val tokenSql = """
            SELECT id, expires_at, used_at, clock_timestamp() AS checked_at
            FROM refresh_tokens
            WHERE token_hash = ? AND session_id = ?
        """.trimIndent()
        val token = connection.prepareStatement(tokenSql).use { statement ->
            statement.setString(1, currentHash)
            statement.setObject(2, session.id)
            statement.executeQuery().use { row ->
                if (!row.next()) return null
                CurrentToken(
                    row.getObject("id", UUID::class.java),
                    row.getObject("expires_at", OffsetDateTime::class.java),
                    row.getObject("used_at") != null,
                    row.getObject("checked_at", OffsetDateTime::class.java)
                )
            }
        }

        val now = token.checkedAt
        if (!now.isBefore(session.expiresAt)) return null
        if (token.used) {
            connection.prepareStatement("UPDATE auth_sessions SET revoked_at = ? WHERE id = ?").use { statement ->
                statement.setObject(1, now)
                statement.setObject(2, session.id)
                check(statement.executeUpdate() == 1) { "Expected one revoked session" }
            }
            return null
        }
        if (!now.isBefore(token.expiresAt)) return null

        val response = issueTokens(session.userId, session.id, now, session.expiresAt) ?: return null
        connection.prepareStatement("UPDATE refresh_tokens SET used_at = ? WHERE id = ?").use { statement ->
            statement.setObject(1, now)
            statement.setObject(2, token.id)
            check(statement.executeUpdate() == 1) { "Expected one consumed refresh token" }
        }
        val insertSql = """
            INSERT INTO refresh_tokens (session_id, token_hash, created_at, expires_at)
            VALUES (?, ?, ?, ?)
        """.trimIndent()
        connection.prepareStatement(insertSql).use { statement ->
            statement.setObject(1, session.id)
            statement.setString(2, replacementHash)
            statement.setObject(3, now)
            statement.setObject(4, RefreshTokens.expiresAt(now, session.expiresAt))
            check(statement.executeUpdate() == 1) { "Expected one replacement refresh token" }
        }
        return response
    }

    private class LockedSession(
        val id: UUID,
        val userId: UUID,
        val expiresAt: OffsetDateTime
    )

    private class CurrentToken(
        val id: UUID,
        val expiresAt: OffsetDateTime,
        val used: Boolean,
        val checkedAt: OffsetDateTime
    )
}
