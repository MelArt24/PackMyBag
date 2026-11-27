package com.am24.login

import com.am24.AccessTokens
import com.am24.registration.hash
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.security.MessageDigest
import java.sql.SQLException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64
import java.util.HexFormat
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoginDatabaseTest {
    @Test
    fun `login stores only the refresh token hash and failed inserts leave no session`() {
        val jdbcUrl = System.getenv("LOGIN_TEST_DB_JDBC_URL")
        assumeTrue("A migrated PostgreSQL test database is required", !jdbcUrl.isNullOrBlank())
        val config = HikariConfig().apply {
            setJdbcUrl(requireNotNull(jdbcUrl))
            username = System.getenv("LOGIN_TEST_DB_USERNAME")
            password = System.getenv("LOGIN_TEST_DB_PASSWORD")
            maximumPoolSize = 1
        }

        HikariDataSource(config).use { pool ->
            val userId = UUID.randomUUID()
            val password = " a long password "
            pool.connection.use { connection ->
                connection.createStatement().use { statement ->
                    for (table in listOf("users", "auth_sessions", "refresh_tokens")) {
                        statement.execute("CREATE TEMP TABLE $table (LIKE public.$table INCLUDING ALL)")
                    }
                }
                connection.prepareStatement(
                    "INSERT INTO users (id, nickname, email, password_hash) VALUES (?, 'Ab', 'user@example.com', ?)"
                ).use { statement ->
                    statement.setObject(1, userId)
                    statement.setString(2, hash(password))
                    statement.executeUpdate()
                }
            }

            val repository = LoginRepository(pool)
            val service = LoginService(repository, AccessTokens(testSigningConfig()))
            val (first, second) = runBlocking {
                assertNull(service.login("unknown@example.com", password))
                assertNull(service.login("user@example.com", password.trim()))
                Pair(
                    assertNotNull(service.login("user@example.com", password)),
                    assertNotNull(service.login("user@example.com", password))
                )
            }
            assertNotEquals(first.refreshToken, second.refreshToken)
            assertEquals(32, Base64.getUrlDecoder().decode(first.refreshToken).size)
            val expectedHashes = listOf(first, second).map { response ->
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(response.refreshToken.toByteArray()))
            }

            val failure = assertFailsWith<SQLException> {
                repository.createSession(userId, expectedHashes.first(), Instant.now())
            }
            assertEquals("23505", failure.sqlState)
            pool.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT count(*) FROM auth_sessions").use { rows ->
                        assertTrue(rows.next())
                        assertEquals(2, rows.getInt(1))
                    }
                    statement.executeQuery(
                        """
                        SELECT s.user_id, s.created_at, s.expires_at,
                               t.token_hash, t.created_at AS token_created_at, t.expires_at AS token_expires_at
                        FROM auth_sessions s JOIN refresh_tokens t ON t.session_id = s.id
                        """.trimIndent()
                    ).use { rows ->
                        val hashes = mutableListOf<String>()
                        while (rows.next()) {
                            assertEquals(userId, rows.getObject("user_id", UUID::class.java))
                            val createdAt = rows.getObject("created_at", OffsetDateTime::class.java)
                            assertEquals(createdAt.plusDays(365), rows.getObject("expires_at", OffsetDateTime::class.java))
                            assertEquals(createdAt, rows.getObject("token_created_at", OffsetDateTime::class.java))
                            assertEquals(createdAt.plusDays(30), rows.getObject("token_expires_at", OffsetDateTime::class.java))
                            hashes.add(rows.getString("token_hash"))
                        }
                        assertEquals(expectedHashes.sorted(), hashes.sorted())
                    }
                }
            }
        }
    }
}
