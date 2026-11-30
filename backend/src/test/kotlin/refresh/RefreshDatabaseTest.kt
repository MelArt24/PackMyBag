package com.am24.refresh

import com.am24.AccessTokens
import com.am24.auth.RefreshTokens
import com.am24.auth.TokenResponse
import com.am24.login.LoginRepository
import com.am24.login.testSigningConfig
import com.am24.logout.LogoutRepository
import com.am24.logout.LogoutService
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.sql.SQLException
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshDatabaseTest {
    @Test
    fun `rotation consumes the old token and caps both new expirations at the session expiry`() = withDatabase {
        val (original, sessionId) = startSession()
        val expiry = Instant.now().plusSeconds(120).truncatedTo(ChronoUnit.SECONDS)
        execute("UPDATE auth_sessions SET expires_at = '$expiry' WHERE id = '$sessionId'")

        val response = assertNotNull(runBlocking { service.refresh(original) })
        assertNotEquals(original, response.refreshToken)
        val jwt = accessTokens.verifier.verify(response.accessToken)
        assertEquals(userId.toString(), jwt.subject)
        assertEquals(sessionId.toString(), jwt.getClaim("sid").asString())
        assertEquals(expiry, jwt.expiresAtAsInstant)
        assertEquals(jwt.expiresAtAsInstant.epochSecond - jwt.issuedAtAsInstant.epochSecond, response.expiresIn)
        assertEquals(expiry, timestamp(
            "SELECT expires_at FROM refresh_tokens WHERE token_hash = '${RefreshTokens.hash(response.refreshToken)}'"
        ))
        assertNotNull(timestamp("SELECT used_at FROM refresh_tokens WHERE token_hash = '${RefreshTokens.hash(original)}'"))
    }

    @Test
    fun `replaying an expired consumed token revokes only its own session`() = withDatabase {
        val (original, sessionId) = startSession(Instant.now().minus(40, ChronoUnit.DAYS))
        val (independent, _) = startSession()
        val originalHash = RefreshTokens.hash(original)
        // Model a rotation that succeeded before the old token expired.
        execute("UPDATE refresh_tokens SET used_at = created_at WHERE token_hash = '$originalHash'")
        val replacement = RefreshTokens.generate()
        execute("""
            INSERT INTO refresh_tokens (session_id, token_hash, expires_at)
            VALUES ('$sessionId', '${RefreshTokens.hash(replacement)}', now() + interval '30 days')
        """.trimIndent())

        assertNull(runBlocking { service.refresh(original) })
        assertNotNull(timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$sessionId'"))
        assertNull(runBlocking { service.refresh(replacement) })
        assertNotNull(runBlocking { service.refresh(independent) })
    }

    @Test
    fun `unknown tokens and expired credentials fail without consumption or revocation`() = withDatabase {
        val (expiredToken, tokenSession) = startSession(Instant.now().minus(40, ChronoUnit.DAYS))
        val (expiredSessionToken, expiredSession) = startSession(Instant.now().minus(366, ChronoUnit.DAYS))
        for ((token, session) in listOf(expiredToken to tokenSession, expiredSessionToken to expiredSession)) {
            assertNull(runBlocking { service.refresh(token) })
            assertNull(timestamp("SELECT used_at FROM refresh_tokens WHERE token_hash = '${RefreshTokens.hash(token)}'"))
            assertNull(timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$session'"))
        }
        assertNull(runBlocking { service.refresh(RefreshTokens.generate()) })
    }

    @Test
    fun `a failed replacement insert rolls back the old token consumption`() = withDatabase {
        val (original, _) = startSession()
        val hash = RefreshTokens.hash(original)
        val error = assertFailsWith<SQLException> {
            repository.rotate(hash, hash) { _, _, _, _ ->
                TokenResponse("access", "replacement", "Bearer", 900)
            }
        }
        assertEquals("23505", error.sqlState)
        assertNull(timestamp("SELECT used_at FROM refresh_tokens WHERE token_hash = '$hash'"))
        assertNotNull(runBlocking { service.refresh(original) })
    }

    @Test
    fun `concurrent use rotates once and the replay revokes the session`() = withDatabase {
        val (original, sessionId) = startSession()
        val results = runBlocking {
            val first = async { service.refresh(original) }
            val second = async { service.refresh(original) }
            listOf(first.await(), second.await())
        }
        val successful = results.filterNotNull().single()
        assertNotNull(timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$sessionId'"))
        assertNull(runBlocking { service.refresh(successful.refreshToken) })
    }

    @Test
    fun `logout is idempotent and revokes only its own session`() = withDatabase {
        val (original, sessionId) = startSession()
        val (independent, _) = startSession()
        runBlocking {
            val rotated = assertNotNull(service.refresh(original))
            logout.logout(userId, sessionId)
            val revokedAt = assertNotNull(timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$sessionId'"))
            logout.logout(userId, sessionId)
            assertEquals(revokedAt, timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$sessionId'"))
            assertNull(service.refresh(rotated.refreshToken))
            assertNotNull(service.refresh(independent))
            accessTokens.verifier.verify(rotated.accessToken)
        }
    }

    @Test
    fun `concurrent refresh cannot leave a usable token after logout`() = withDatabase {
        val (original, sessionId) = startSession()
        runBlocking {
            val refresh = async { service.refresh(original) }
            val revoke = async { logout.logout(userId, sessionId) }
            val rotated = refresh.await()
            revoke.await()
            assertNotNull(timestamp("SELECT revoked_at FROM auth_sessions WHERE id = '$sessionId'"))
            assertNull(service.refresh(rotated?.refreshToken ?: original))
        }
    }

    private fun withDatabase(test: Fixture.() -> Unit) {
        val jdbcUrl = System.getenv("LOGIN_TEST_DB_JDBC_URL")
        assumeTrue("A migrated PostgreSQL test database is required", !jdbcUrl.isNullOrBlank())
        val schemaName = "refresh_test_" + UUID.randomUUID().toString().replace("-", "")
        val config = HikariConfig().apply {
            setJdbcUrl(requireNotNull(jdbcUrl))
            username = System.getenv("LOGIN_TEST_DB_USERNAME")
            password = System.getenv("LOGIN_TEST_DB_PASSWORD")
            maximumPoolSize = 2
        }

        HikariDataSource(config).use { admin ->
            admin.execute("CREATE SCHEMA $schemaName")
            try {
                for (table in listOf("users", "auth_sessions", "refresh_tokens")) {
                    admin.execute("CREATE TABLE $schemaName.$table (LIKE public.$table INCLUDING ALL)")
                }
                config.schema = schemaName
                HikariDataSource(config).use { pool ->
                    val fixture = Fixture(pool)
                    fixture.execute("""
                        INSERT INTO users (id, nickname, email, password_hash)
                        VALUES ('${fixture.userId}', 'Ab', 'user@example.com', 'unused')
                    """.trimIndent())
                    fixture.test()
                }
            } finally {
                admin.execute("DROP SCHEMA $schemaName CASCADE")
            }
        }
    }

    private class Fixture(private val pool: HikariDataSource) {
        val userId: UUID = UUID.randomUUID()
        val accessTokens = AccessTokens(testSigningConfig())
        val repository = RefreshRepository(pool)
        val service = RefreshService(repository, accessTokens)
        val logout = LogoutService(LogoutRepository(pool))

        fun startSession(createdAt: Instant = Instant.now()): Pair<String, UUID> {
            val token = RefreshTokens.generate()
            val hash = RefreshTokens.hash(token)
            LoginRepository(pool).createSession(userId, hash, createdAt)
            val sessionId = pool.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT session_id FROM refresh_tokens WHERE token_hash = '$hash'").use { row ->
                        assertTrue(row.next())
                        row.getObject(1, UUID::class.java)
                    }
                }
            }
            return token to sessionId
        }

        fun execute(sql: String) = pool.execute(sql)

        fun timestamp(sql: String): Instant? = pool.connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { row ->
                    assertTrue(row.next())
                    row.getObject(1, OffsetDateTime::class.java)?.toInstant()
                }
            }
        }
    }

    companion object {
        private fun HikariDataSource.execute(sql: String) {
            connection.use { connection ->
                connection.createStatement().use { it.execute(sql) }
            }
        }
    }
}
