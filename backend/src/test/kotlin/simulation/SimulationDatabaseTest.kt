package com.am24.simulation

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assume.assumeTrue
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SimulationDatabaseTest {
    @Test
    fun `concurrent creation leaves one active run and preserves history and progression`() {
        val jdbcUrl = System.getenv("SIMULATION_TEST_DB_JDBC_URL")
        assumeTrue("Set SIMULATION_TEST_DB_JDBC_URL to a disposable local PostgreSQL database", !jdbcUrl.isNullOrBlank())
        require(Regex("""jdbc:postgresql://(localhost|127\.0\.0\.1):[0-9]+/packmybag_simulation_test""").matches(requireNotNull(jdbcUrl))) {
            "Use a local database named packmybag_simulation_test"
        }

        val schema = "simulation_test_" + UUID.randomUUID().toString().replace("-", "")
        val config = HikariConfig().apply {
            setJdbcUrl(jdbcUrl)
            username = System.getenv("SIMULATION_TEST_DB_USERNAME")
            password = System.getenv("SIMULATION_TEST_DB_PASSWORD")
            maximumPoolSize = 4
        }
        HikariDataSource(config).use { adminPool ->
            adminPool.execute("CREATE SCHEMA $schema")
            try {
                config.schema = schema
                HikariDataSource(config).use { pool ->
                    pool.execute(Files.readString(Path.of("../database/packmybag_schema.sql")))
                    verifyInitialization(pool)
                }
            } finally {
                adminPool.execute("DROP SCHEMA $schema CASCADE")
            }
        }
    }

    private fun verifyInitialization(pool: HikariDataSource) {
        val owner = UUID.randomUUID()
        val other = UUID.randomUUID()
        pool.execute("""
            INSERT INTO users (id, nickname, email, password_hash)
            VALUES ('$owner', 'Owner', 'owner@example.com', 'unused'),
                   ('$other', 'Other', 'other@example.com', 'unused');
            INSERT INTO user_progress (user_id, total_xp) VALUES ('$owner', 42);
            INSERT INTO achievements (code, name, description, icon_key)
            VALUES ('test', 'Test', 'Test', 'test');
            INSERT INTO user_achievements (user_id, achievement_id)
            SELECT '$owner', id FROM achievements;
        """.trimIndent())

        val repository = SimulationRepository(pool)
        val service = SimulationService(repository)
        assertNull(repository.findActive(owner))
        pool.execute("""
            INSERT INTO simulation_runs (user_id, initial_cash_usd, cash_balance_usd, ended_at, final_value_usd)
            VALUES ('$owner', 500, 250, now(), 400);
        """.trimIndent())
        assertNull(repository.findActive(owner))

        val archivedSql = "SELECT row_to_json(s)::text FROM simulation_runs s WHERE ended_at IS NOT NULL"
        val progressSql = "SELECT row_to_json(p)::text FROM user_progress p"
        val achievementSql = "SELECT row_to_json(a)::text FROM user_achievements a"
        val archived = pool.read(archivedSql)
        val progress = pool.read(progressSql)
        val achievement = pool.read(achievementSql)

        val amounts = listOf(BigDecimal("100.00"), BigDecimal("20000.00"), BigDecimal("1000.25"))
        val tokens = AccessTokens(testSigningConfig())
        val token = tokens.issue(owner, UUID.randomUUID(), Instant.now())
        var winningAmount: BigDecimal? = null
        testApplication {
            environment { config = MapApplicationConfig() }
            application {
                configureSecurity(tokens)
                configureSerialization()
                configureStatusPages()
                routing { simulationRoutes(service::findActive, service::create) }
            }
            startApplication()
            val outcomes = coroutineScope {
                val start = CompletableDeferred<Unit>()
                val requests = amounts.map { amount ->
                    async {
                        start.await()
                        val response = client.post("/simulations") {
                            bearerAuth(token)
                            contentType(ContentType.Application.Json)
                            setBody("""{"initialCashUsd":"$amount"}""")
                        }
                        amount to response.status
                    }
                }
                start.complete(Unit)
                requests.awaitAll()
            }
            winningAmount = outcomes.single { (_, status) -> status == HttpStatusCode.Created }.first
            assertEquals(amounts.size - 1, outcomes.count { (_, status) -> status == HttpStatusCode.Conflict })
        }
        val active = assertNotNull(repository.findActive(owner))
        assertEquals(winningAmount, active.initialCashUsd)
        assertEquals(winningAmount, active.cashBalanceUsd)
        assertEquals("1", pool.read("SELECT count(*) FROM simulation_runs WHERE ended_at IS NULL AND user_id = '$owner'"))
        assertEquals(null, pool.read("SELECT final_value_usd FROM simulation_runs WHERE id = '${active.id}'"))
        assertNull(repository.create(owner, BigDecimal("123.45")))
        assertEquals(active, repository.findActive(owner))

        assertNull(repository.findActive(other))
        val otherActive = assertNotNull(repository.create(other, BigDecimal("321.00")))
        assertEquals(otherActive, repository.findActive(other))
        pool.execute("UPDATE simulation_runs SET cash_balance_usd = 0 WHERE id = '${active.id}'")
        assertEquals(active.copy(cashBalanceUsd = BigDecimal("0.00")), repository.findActive(owner))
        assertEquals(archived, pool.read(archivedSql))
        assertEquals(progress, pool.read(progressSql))
        assertEquals(achievement, pool.read(achievementSql))

        val failure = assertFailsWith<SQLException> {
            repository.create(UUID.randomUUID(), BigDecimal("100.00"))
        }
        assertEquals("23503", failure.sqlState)
    }

    private fun HikariDataSource.execute(sql: String) {
        connection.use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
    }

    private fun HikariDataSource.read(sql: String): String? =
        connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { rows ->
                    check(rows.next())
                    val value = rows.getString(1)
                    check(!rows.next())
                    value
                }
            }
        }
}
