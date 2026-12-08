package com.am24.history

import com.am24.AccessTokens
import com.am24.assets.CatalogAsset
import com.am24.configureSecurity
import com.am24.configureSerialization
import com.am24.configureStatusPages
import com.am24.login.testSigningConfig
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.history.*
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import com.am24.portfolio.*
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.Route
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class HistoricalDataRoutesTest {
    private val tokens = AccessTokens(testSigningConfig())
    private val owner = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val asset = CatalogAsset(UUID.randomUUID(), "STOCK", "AAPL", "Apple", "NASDAQ", "USD", "share", BigDecimal.ONE)
    private val simulation = UUID.randomUUID()
    private val session = UUID.randomUUID()
    private val now = Instant.parse("2026-12-04T22:01:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    @Test
    fun assetPeriodsSerializeExactShapesInChronologicalOrder() = testApplication {
        val history = HistoricalPriceService({ asset }, { _, interval, _ ->
            if (interval == HistoryInterval.DAILY) {
                listOf("2026-12-04", "2026-12-03").map {
                    HistoricalPricePoint.Daily(LocalDate.parse(it), BigDecimal("1E+2"))
                }
            } else {
                listOf("2026-12-04T15:30:00Z", "2026-12-04T14:30:00.123Z").map {
                    HistoricalPricePoint.Intraday(Instant.parse(it), BigDecimal("100.0000000001"))
                }
            }
        }, clock)
        setup { assetHistoryRoutes(history::getHistory) }

        for (period in HistoricalPeriod.entries) {
            val response = client.get("/assets/${asset.id}/history?period=${period.wireValue}") { bearerAuth(token()) }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            val points = if (period.interval == HistoryInterval.DAILY) {
                """[{"sessionDate":"2026-12-03","priceUsd":"100.0000000000"},{"sessionDate":"2026-12-04","priceUsd":"100.0000000000"}]"""
            } else {
                """[{"timestamp":"2026-12-04T14:30:00.123Z","priceUsd":"100.0000000001"},{"timestamp":"2026-12-04T15:30:00Z","priceUsd":"100.0000000001"}]"""
            }
            assertEquals(json("""
                {"assetId":"${asset.id}","ticker":"AAPL","period":"${period.wireValue}",
                 "interval":"${period.interval.wireValue}","priceBasis":"RAW_CLOSE","source":"TIINGO",
                 "fetchedAt":"$now","points":$points}
            """), response.json())
        }
    }

    @Test
    fun assetFailuresUseDocumentedStatusesAndSafeBodies() = testApplication {
        val failures = HistoryFailure.entries.filterNot { it == HistoryFailure.INVALID_PERIOD }
        val ids = failures.associateBy { UUID.randomUUID() }
        setup {
            assetHistoryRoutes { id, _ ->
                val failure = ids[id]
                if (failure == null) error("private details")
                throw HistoricalPriceException(
                    failure, if (failure == HistoryFailure.HISTORY_RATE_LIMITED) 1250.milliseconds else null,
                    IllegalStateException("private details"),
                )
            }
        }

        for ((id, failure) in ids) {
            val response = client.get("/assets/$id/history?period=1D") { bearerAuth(token()) }
            val status = when (failure) {
                HistoryFailure.ASSET_NOT_FOUND -> HttpStatusCode.NotFound
                HistoryFailure.UNSUPPORTED_ASSET -> HttpStatusCode.UnprocessableEntity
                else -> HttpStatusCode.ServiceUnavailable
            }
            assertEquals(status, response.status)
            assertEquals(if (failure == HistoryFailure.HISTORY_RATE_LIMITED) "2" else null, response.headers[HttpHeaders.RetryAfter])
            val body = response.json()
            assertEquals(setOf("code", "error"), body.keys)
            assertEquals(JsonPrimitive(failure.name), body["code"])
            assertTrue("private details" !in body.toString())
        }
        val unexpected = client.get("/assets/${asset.id}/history?period=1D") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.InternalServerError, unexpected.status)
        assertEquals("500: Internal server error", unexpected.bodyAsText())
    }

    @Test
    fun successfulEmptyAssetHistoryHasNoPoints() = testApplication {
        val history = HistoricalPriceService({ asset }, { _, _, _ -> emptyList() }, clock)
        setup { assetHistoryRoutes(history::getHistory) }
        val response = client.get("/assets/${asset.id}/history?period=1D") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.json().getValue("points").jsonArray.isEmpty())
    }

    @Test
    fun rateLimitWithoutProviderDelayOmitsRetryAfter() = testApplication {
        setup {
            assetHistoryRoutes { _, _ -> throw HistoricalPriceException(HistoryFailure.HISTORY_RATE_LIMITED) }
        }
        val response = client.get("/assets/${asset.id}/history?period=1D") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertNull(response.headers[HttpHeaders.RetryAfter])
    }

    @Test
    fun bothRoutesAuthenticateAndValidateBeforeRetrieval() = testApplication {
        setup {
            assetHistoryRoutes { _, _ -> error("Unexpected retrieval") }
            portfolioHistoryRoutes { _, _ -> error("Unexpected retrieval") }
        }
        for (path in listOf("/assets/${asset.id}/history", "/portfolio/history")) {
            for (credential in listOf(null, "invalid", token(issuedAt = Instant.now().minusSeconds(901)))) {
                val response = client.get("$path?period=1W") {
                    if (credential != null) bearerAuth(credential)
                }
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertTrue(response.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
            }
            for (query in listOf("", "?period", "?period=", "?period=1w", "?Period=1W", "?period=1W&period=1W", "?period=1W&%70eriod", "?period=2W")) {
                val response = client.get(path + query) { bearerAuth(token()) }
                assertEquals(HttpStatusCode.BadRequest, response.status)
                assertEquals(JsonPrimitive("INVALID_PERIOD"), response.json()["code"])
            }
        }
        for (id in listOf("invalid", "1-2-3-4-5")) {
            val response = client.get("/assets/$id/history?period=1D") { bearerAuth(token()) }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(JsonPrimitive("INVALID_ASSET_ID"), response.json()["code"])
        }
    }

    @Test
    fun portfolioPreservesSameDayOrderingAndNullsAndUsesTheAuthenticatedUser() = testApplication {
        val started = Instant.parse("2026-12-04T22:00:00Z")
        val position = PortfolioPosition(asset.id, asset.ticker, asset.name, BigDecimal.ONE, BigDecimal.TEN)
        val state = PortfolioState(simulation, BigDecimal("1E+3"), BigDecimal("990"), listOf(position))
        val today = LocalDate.parse("2026-12-05")
        val service = PortfolioHistoryService({ user, _, value ->
            if (user == owner) {
                PortfolioHistoryRead(state, started, value(state), listOf(
                    PortfolioHistorySnapshot(today, null, ValuationStatus.UNAVAILABLE),
                ))
            } else {
                assertEquals(other, user)
                null
            }
        }, MarketQuoteCache(), clock)
        setup { portfolioHistoryRoutes(service::findHistory) }
        val path = "/portfolio/history?period=1M&userId=$owner"
        val response = client.get(path) { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(json("""
            {"simulationId":"$simulation","period":"1M","points":[
              {"type":"INITIAL","timestamp":"$started","totalValueUsd":"1000.00","valuationStatus":"COMPLETE"},
              {"type":"HISTORICAL","snapshotDate":"$today","totalValueUsd":null,"valuationStatus":"UNAVAILABLE"},
              {"type":"LIVE","timestamp":"$now","totalValueUsd":null,"valuationStatus":"UNAVAILABLE"}
            ]}
        """), response.json())

        val missing = client.get(path) { bearerAuth(token(other)) }
        assertEquals(HttpStatusCode.NotFound, missing.status)
        assertEquals("no-store", missing.headers[HttpHeaders.CacheControl])
        assertEquals(json("""{"error":"Active simulation not found"}"""), missing.json())
    }

    @Test
    fun portfolioRangesUseKyivDateAndPreserveStoredGapsAndStaleValues() = testApplication {
        val started = Instant.parse("2024-06-01T08:00:00Z")
        val position = PortfolioPosition(asset.id, asset.ticker, asset.name, BigDecimal.ONE, BigDecimal.TEN)
        val state = PortfolioState(simulation, BigDecimal("500"), BigDecimal("490"), listOf(position))
        val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = clock)).apply {
            update(asset.id, MarketPriceUpdate(asset.ticker, BigDecimal("15"), now.minusSeconds(600), MarketDataSource.TIINGO))
        }
        val dates = listOf("2024-06-01", "2025-12-05", "2025-12-06", "2026-11-05", "2026-11-06",
            "2026-11-28", "2026-11-29", "2026-12-04", "2026-12-06").map(LocalDate::parse)
        val expectedDates = mapOf(
            PortfolioHistoryPeriod.WEEK to dates.subList(6, 8),
            PortfolioHistoryPeriod.MONTH to dates.subList(4, 8),
            PortfolioHistoryPeriod.YEAR to dates.subList(2, 8),
            PortfolioHistoryPeriod.ALL to dates.subList(0, 8),
        )
        val service = PortfolioHistoryService({ _, period, value ->
            val live = value(state)
            val range = period.dates(started, live.valuedAt)
            assertEquals(LocalDate.parse("2026-12-05"), range.endInclusive)
            assertEquals(expectedDates.getValue(period).first(), range.start)
            val stored = dates.filter { it in range }.map {
                PortfolioHistorySnapshot(it, BigDecimal("501.25"), ValuationStatus.STALE_QUOTES)
            }
            PortfolioHistoryRead(state, started, live, stored)
        }, cache, clock)
        setup { portfolioHistoryRoutes(service::findHistory) }

        for (period in PortfolioHistoryPeriod.entries) {
            val response = client.get("/portfolio/history?period=${period.wireValue}") { bearerAuth(token()) }
            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.json()
            assertEquals(JsonPrimitive(period.wireValue), body["period"])
            val points = body.getValue("points").jsonArray.map { it.jsonObject }
            val historical = points.filter { it["type"] == JsonPrimitive("HISTORICAL") }
            assertEquals(expectedDates.getValue(period).map { JsonPrimitive(it.toString()) }, historical.map { it["snapshotDate"] })
            assertTrue(historical.all { it["totalValueUsd"] == JsonPrimitive("501.25") && it["valuationStatus"] == JsonPrimitive("STALE_QUOTES") })
            if (period == PortfolioHistoryPeriod.ALL) assertEquals(JsonPrimitive("INITIAL"), points.first()["type"])
            else assertTrue(points.none { it["type"] == JsonPrimitive("INITIAL") })
            val live = points.last()
            assertEquals(JsonPrimitive("LIVE"), live["type"])
            assertEquals(JsonPrimitive("505.00"), live["totalValueUsd"])
            assertEquals(JsonPrimitive("STALE_QUOTES"), live["valuationStatus"])
            assertNull(live["snapshotDate"])
        }
    }

    @Test
    fun newCashOnlySimulationIncludesInitialAndLiveWithoutSnapshots() = testApplication {
        val started = now.minusSeconds(1)
        val state = PortfolioState(simulation, BigDecimal("500"), BigDecimal("500"), emptyList())
        val service = PortfolioHistoryService({ _, _, value ->
            PortfolioHistoryRead(state, started, value(state), emptyList())
        }, MarketQuoteCache(), clock)
        setup { portfolioHistoryRoutes(service::findHistory) }
        val response = client.get("/portfolio/history?period=1W") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(json("""
            {"simulationId":"$simulation","period":"1W","points":[
              {"type":"INITIAL","timestamp":"$started","totalValueUsd":"500.00","valuationStatus":"COMPLETE"},
              {"type":"LIVE","timestamp":"$now","totalValueUsd":"500.00","valuationStatus":"COMPLETE"}
            ]}
        """), response.json())
    }

    @Test
    fun portfolioMonthAndYearUseClampedCalendarSubtraction() {
        val started = Instant.parse("2023-01-01T12:00:00Z")
        val march = Instant.parse("2026-03-31T12:00:00Z")
        val leapDay = Instant.parse("2024-02-29T12:00:00Z")
        assertEquals(LocalDate.parse("2026-03-01"), PortfolioHistoryPeriod.MONTH.dates(started, march).start)
        assertEquals(LocalDate.parse("2023-03-01"), PortfolioHistoryPeriod.YEAR.dates(started, leapDay).start)
    }

    @Test
    fun portfolioUnexpectedFailureUsesTheStandardError() = testApplication {
        setup { portfolioHistoryRoutes { _, _ -> error("private details") } }
        val response = client.get("/portfolio/history?period=ALL") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun ApplicationTestBuilder.setup(routes: Route.() -> Unit) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity(tokens)
            routing { routes() }
        }
    }

    private fun token(user: UUID = owner, issuedAt: Instant = Instant.now()) = tokens.issue(user, session, issuedAt)
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
    private suspend fun HttpResponse.json() = json(bodyAsText())
}
