package com.am24.simulation

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimulationRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val user = UUID.randomUUID()
    private val otherUser = UUID.randomUUID()
    private val simulationId = UUID.randomUUID()
    private val startedAt = Instant.parse("2026-12-03T08:00:00Z")

    @Test
    fun `get returns only the authenticated user's active simulation including zero cash`() = testApplication {
        setup(findActive = { owner ->
            if (owner == user) simulation(BigDecimal("1000"), BigDecimal.ZERO) else null
        })

        val active = client.get("/simulations/active") { bearerAuth(token(user)) }
        assertEquals(HttpStatusCode.OK, active.status)
        assertEquals("no-store", active.headers[HttpHeaders.CacheControl])
        assertJson(responseJson("1000.00", "0.00"), active.bodyAsText())

        val missing = client.get("/simulations/active") { bearerAuth(token(otherUser)) }
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertEquals("no-store", missing.headers[HttpHeaders.CacheControl])
        assertJson("""{"error":"Active simulation not found"}""", missing.bodyAsText())
    }

    @Test
    fun `create accepts bounds and fractional amounts and returns exact decimal strings`() = testApplication {
        setup(create = { owner, amount ->
            assertEquals(user, owner)
            simulation(amount)
        })

        for ((input, output) in listOf("100" to "100.00", "20000.00" to "20000.00", "0100.25" to "100.25", "100.5" to "100.50")) {
            val response = client.create("""{"initialCashUsd":"$input"}""")
            assertEquals(HttpStatusCode.Created, response.status)
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            assertJson(responseJson(output, output), response.bodyAsText())
        }
    }

    @Test
    fun `create distinguishes invalid amounts from invalid JSON`() = testApplication {
        setup()

        for (amount in listOf("99.99", "20000.01", "1e3", "+100", "-100", "100.000", " 100", "100 ", "100.", ".100", "100,00", "")) {
            val response = client.create("""{"initialCashUsd":"$amount"}""")
            assertEquals(HttpStatusCode.BadRequest, response.status, amount)
            assertJson("""{"error":"Invalid field","field":"initialCashUsd"}""", response.bodyAsText())
        }

        for (body in listOf("", "{", "{}", "[]", "null", """{"initialCashUsd":100}""",
            """{"initialCashUsd":true}""", """{"initialCashUsd":null}""", """{"initialCashUsd":[]}""",
            """{"initialCashUsd":{}}""", """{"initialCashUsd":"100","userId":"$otherUser"}""")) {
            val response = client.create(body)
            assertEquals(HttpStatusCode.BadRequest, response.status, body)
            assertJson("""{"error":"Invalid simulation JSON"}""", response.bodyAsText())
        }
    }

    @Test
    fun `create rejects unsupported content types`() = testApplication {
        setup()
        for (type in listOf(null, ContentType.Text.Plain)) {
            val response = client.create("""{"initialCashUsd":"100"}""", type = type)
            assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
        }
    }

    @Test
    fun `both routes challenge missing invalid and expired tokens`() = testApplication {
        setup()
        for (credential in listOf(null, "invalid", token(user, Instant.now().minusSeconds(901)))) {
            val get = client.get("/simulations/active") {
                if (credential != null) bearerAuth(credential)
            }
            val post = client.create("""{"initialCashUsd":"100"}""", credential)
            for (response in listOf(get, post)) {
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
            }
        }
    }

    @Test
    fun `create reports an active simulation conflict and unexpected failures separately`() = testApplication {
        setup(create = { _, amount ->
            if (amount == BigDecimal("100")) null else error("Unexpected database failure")
        })
        val conflict = client.create("""{"initialCashUsd":"100"}""")
        assertEquals(HttpStatusCode.Conflict, conflict.status)
        assertJson("""{"error":"Active simulation already exists"}""", conflict.bodyAsText())

        val failure = client.create("""{"initialCashUsd":"200"}""")
        assertEquals(HttpStatusCode.InternalServerError, failure.status)
        assertEquals("500: Internal server error", failure.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(
        findActive: suspend (UUID) -> Simulation? = { error("Unexpected lookup") },
        create: suspend (UUID, BigDecimal) -> Simulation? = { _, _ -> error("Unexpected creation") },
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSecurity(tokens)
            configureSerialization()
            configureStatusPages()
            routing { simulationRoutes(findActive, create) }
        }
    }

    private fun token(owner: UUID, issuedAt: Instant = Instant.now()): String =
        tokens.issue(owner, UUID.randomUUID(), issuedAt)

    private suspend fun HttpClient.create(
        body: String,
        credential: String? = token(user),
        type: ContentType? = ContentType.Application.Json,
    ) = post("/simulations") {
        if (credential != null) bearerAuth(credential)
        if (type != null) contentType(type)
        setBody(body)
    }

    private fun simulation(initial: BigDecimal, cash: BigDecimal = initial) =
        Simulation(simulationId, initial, cash, startedAt)

    private fun responseJson(initial: String, cash: String) =
        """{"id":"$simulationId","initialCashUsd":"$initial","cashBalanceUsd":"$cash","startedAt":"$startedAt"}"""

    private fun assertJson(expected: String, actual: String) {
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(actual))
    }
}
