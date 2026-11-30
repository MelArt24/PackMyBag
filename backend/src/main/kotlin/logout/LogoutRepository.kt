package com.am24.logout

import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource
import kotlin.use

internal class LogoutRepository(private val dataSource: DataSource) {
    fun revokeSession(
        userId: UUID,
        sessionId: UUID
    ) = dataSource.connection.use { connection ->
        connection.autoCommit = false

        try {
            revokeLocked(
                connection,
                userId,
                sessionId,
            )
            connection.commit()
        } catch (failure: Throwable) {
            try {
                connection.rollback()
            } catch (rollbackFailure: Throwable) {
                if (rollbackFailure !== failure) failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
    }

    private fun revokeLocked(
        connection: Connection,
        userId: UUID,
        sessionId: UUID
    ) {
        val sql = """
            SELECT id FROM auth_sessions 
            WHERE id = ? AND user_id = ? 
            AND revoked_at IS NULL 
            FOR UPDATE
        """.trimIndent()
        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, sessionId)
            statement.setObject(2, userId)

            statement.executeQuery().use { result ->
                if(!result.next()) {
                    return
                }
            }
        }

        val revokeSql = """
            UPDATE auth_sessions 
            SET revoked_at = clock_timestamp() 
            WHERE id = ? AND user_id = ? AND expires_at > clock_timestamp()
        """.trimIndent()

        connection.prepareStatement(revokeSql).use { statement ->
            statement.setObject(1, sessionId)
            statement.setObject(2, userId)
            statement.executeUpdate()
        }
    }
}