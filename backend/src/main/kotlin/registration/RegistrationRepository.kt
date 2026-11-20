package com.am24.registration

import org.postgresql.util.PSQLException
import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

class EmailAlreadyRegisteredException(cause: Throwable) :
    RuntimeException("Email is already registered", cause)

class RegistrationRepository(private val dataSource: DataSource) {
    private fun insertUser(
        connection: Connection,
        normalizedEmail: String,
        nickname: String,
        passwordHash: String
    ): UUID {
        val sql = """
            INSERT INTO users (email, nickname, password_hash)
            VALUES (?, ?, ?)
            RETURNING id
        """.trimIndent()

        return connection.prepareStatement(sql).use { statement ->
            statement.setString(1, normalizedEmail)
            statement.setString(2, nickname)
            statement.setString(3, passwordHash)

            statement.executeQuery().use { result ->
                check(result.next()) { "User insert did not return an ID" }
                result.getObject("id", UUID::class.java)
            }
        }
    }

    private fun insertUserProgress(
        connection: Connection,
        userId: UUID
    ) {
        val sql = """
            INSERT INTO user_progress (user_id)
            VALUES (?)
        """.trimIndent()

        connection.prepareStatement(sql).use { statement ->
            statement.setObject(1, userId)
            val insertedRows = statement.executeUpdate()
            check(insertedRows == 1) { "Expected one user progress row, got $insertedRows" }
        }
    }

    fun createUser(
        normalizedEmail: String,
        nickname: String,
        passwordHash: String
    ): UUID {
        return dataSource.connection.use { connection ->
            connection.autoCommit = false

            try {
                val userId = insertUser(connection, normalizedEmail, nickname, passwordHash)
                insertUserProgress(connection, userId)
                connection.commit()
                userId
            } catch (failure: Throwable) {
                try {
                    connection.rollback()
                } catch (rollbackFailure: Throwable) {
                    if (rollbackFailure !== failure) {
                        failure.addSuppressed(rollbackFailure)
                    }
                }
                if (failure is PSQLException
                    && failure.sqlState == "23505"
                    && failure.serverErrorMessage?.constraint == "ux_users_email_lower") {
                    throw EmailAlreadyRegisteredException(failure)
                }
                throw failure
            }
        }
    }
}

