package com.am24.assets

import com.am24.AccessTokens
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.login.testSigningConfig
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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

class AssetCatalogRouteTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val asset = CatalogAsset(
        UUID.fromString("d1c8f432-a33a-4f79-8c67-ff8e5960f456"),
        "STOCK", "AAPL", "Apple Inc.", "NASDAQ", "USD", "share", BigDecimal("1E-12"),
    )
    private val responseJson = """
        {"id":"${asset.id}","typeCode":"STOCK","ticker":"AAPL","name":"Apple Inc.",
         "marketCode":"NASDAQ","quoteCurrency":"USD","unit":"share","quantityStep":"0.000000000001"}
    """.trimIndent()

    @Test
    fun `returns every metadata field and serializes exact fractional quantity as a plain string`() = testApplication {
        setup(list = { _, _ -> listOf(asset) }, find = { asset.takeIf { row -> row.id == it } })

        val listing = client.get("/assets") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, listing.status)
        assertJson("[$responseJson]", listing.bodyAsText())

        val detail = client.get("/assets/${asset.id.toString().uppercase()}") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, detail.status)
        assertJson(responseJson, detail.bodyAsText())
    }

    @Test
    fun `passes combined filters trims search and returns an empty array`() = testApplication {
        val filters = mutableListOf<Pair<String?, String?>>()
        setup(list = { type, search ->
            filters += type to search
            emptyList()
        })

        val combined = client.get("/assets") {
            bearerAuth(token())
            parameter("type", "ETF")
            parameter("search", "  aPp  ")
        }
        assertEquals(HttpStatusCode.OK, combined.status)
        assertJson("[]", combined.bodyAsText())

        val blank = client.get("/assets") {
            bearerAuth(token())
            parameter("search", "   ")
        }
        assertEquals(HttpStatusCode.OK, blank.status)
        assertEquals(listOf("ETF" to "aPp", null to null), filters)
    }

    @Test
    fun `rejects unknown types and search longer than 150 characters`() = testApplication {
        setup(list = { type, search ->
            when {
                type == "UNKNOWN" -> null
                search?.length == 150 -> emptyList()
                else -> error("Invalid input reached repository")
            }
        })
        val unknown = client.get("/assets?type=UNKNOWN") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.BadRequest, unknown.status)
        assertJson("""{"error":"Invalid field","field":"type"}""", unknown.bodyAsText())

        val maxLength = client.get("/assets") {
            bearerAuth(token())
            parameter("search", " ${"a".repeat(150)} ")
        }
        assertEquals(HttpStatusCode.OK, maxLength.status)

        val tooLong = client.get("/assets?search=${"a".repeat(151)}") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.BadRequest, tooLong.status)
        assertJson("""{"error":"Invalid field","field":"search"}""", tooLong.bodyAsText())
    }

    @Test
    fun `rejects malformed UUIDs and returns 404 for missing or inactive assets`() = testApplication {
        val missingId = UUID.randomUUID()
        val inactiveId = UUID.randomUUID()
        setup(find = { id ->
            assertTrue(id in setOf(missingId, inactiveId))
            null
        })
        for (id in listOf("invalid", "1-1-1-1-1")) {
            val invalid = client.get("/assets/$id") { bearerAuth(token()) }
            assertEquals(HttpStatusCode.BadRequest, invalid.status)
            assertJson("""{"error":"Invalid field","field":"id"}""", invalid.bodyAsText())
        }
        for (id in listOf(missingId, inactiveId)) {
            val response = client.get("/assets/$id") { bearerAuth(token()) }
            assertEquals(HttpStatusCode.NotFound, response.status)
            assertJson("""{"error":"Asset not found"}""", response.bodyAsText())
        }
    }

    @Test
    fun `both endpoints challenge missing invalid and expired bearer tokens`() = testApplication {
        setup()
        for (path in listOf("/assets", "/assets/${asset.id}")) {
            for (credential in listOf(null, "invalid", token(Instant.now().minusSeconds(901)))) {
                val response = client.get(path) { if (credential != null) bearerAuth(credential) }
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
            }
        }
    }

    private fun ApplicationTestBuilder.setup(
        list: suspend (String?, String?) -> List<CatalogAsset>? = { _, _ -> error("Unexpected list request") },
        find: suspend (UUID) -> CatalogAsset? = { error("Unexpected detail request") },
    ) {
        environment { config = testSigningConfig() }
        application {
            configureSerialization()
            configureSecurity(tokens)
            routing { assetCatalogRoutes(list, find) }
        }
    }

    private fun token(issuedAt: Instant = Instant.now()): String =
        tokens.issue(UUID.randomUUID(), UUID.randomUUID(), issuedAt)

    private fun assertJson(expected: String, actual: String) {
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(actual))
    }
}
