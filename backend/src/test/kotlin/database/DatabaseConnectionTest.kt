package com.am24.database

import com.typesafe.config.ConfigFactory
import io.ktor.server.config.HoconApplicationConfig
import io.ktor.server.testing.testApplication
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DatabaseConnectionTest {
    @Test
    fun `connects to PostgreSQL`() = testApplication {

        val databaseVariables = listOf("DB_JDBC_URL", "DB_USERNAME", "DB_PASSWORD")
        assumeTrue(
            "PostgreSQL environment variables are required",
            databaseVariables.all { !System.getenv(it).isNullOrBlank() }
        )

        environment {
            config = HoconApplicationConfig(ConfigFactory.load().withoutPath("ktor.application.modules"))
        }
        application {
            val pool = createDatabasePool()

            pool.connection.use { connection ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT 1").use { result ->
                        assertTrue(result.next())
                        assertEquals(1, result.getInt(1))
                    }
                }
            }
        }

        startApplication()
    }
}
