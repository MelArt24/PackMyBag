package com.am24.marketdata.tiingo

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

class TiingoDailyVolumesTest {
    private val date = LocalDate.parse("2026-11-30")
    private val daily = """[{"date":"2026-11-30T00:00:00.000Z","volume":123,"adjVolume":246,"splitFactor":1.0}]"""

    @Test
    fun readsDailyHistoryWithExchangeDateAndSharesThe429CooldownWithQuotes() = testApplication {
        var elapsed = Duration.ZERO
        var calls = 0
        val gate = TiingoRequestGate({ elapsed }, { elapsed += it })
        externalServices {
            hosts("https://api.tiingo.com") {
                intercept(ApplicationCallPipeline.Call) {
                    assertEquals("Token fake", call.request.header(HttpHeaders.Authorization))
                    when (call.request.uri) {
                        "/tiingo/daily/AAPL/prices?startDate=2026-10-16&endDate=2026-11-30" -> {
                            if (++calls == 1) {
                                call.response.header(HttpHeaders.RetryAfter, "17")
                                call.respondText("", status = HttpStatusCode.TooManyRequests)
                            } else {
                                call.respondText(daily)
                            }
                        }
                        "/tiingo/equity/intraday/AAPL" -> call.respondText("[]")
                        else -> error("Unexpected request")
                    }
                }
            }
        }
        TiingoClient("fake", client, gate).use { tiingo ->
            val error = assertFailsWith<TiingoException> { tiingo.getDailyVolumes(" aapl ", date.minusDays(45), date) }
            assertTrue(error.rateLimited)
            assertEquals(17.seconds, error.retryAfter)
            tiingo.getQuotes(listOf("AAPL"))
            assertEquals(17.seconds, elapsed)
            assertEquals(listOf(DailyStockVolume(date, 123, 246, BigDecimal.ONE)),
                tiingo.getDailyVolumes("AAPL", date.minusDays(45), date))
            assertEquals(18.seconds, elapsed)
        }
    }

    @Test
    fun enforcesRollingQuota() = runBlocking {
        var elapsed = Duration.ZERO
        val gate = TiingoRequestGate({ elapsed }, { elapsed += it })
        repeat(40) { gate.run {} }
        assertEquals(39.seconds, elapsed)
        gate.run {}
        assertEquals(1.hours, elapsed)
    }

    @Test
    fun rejectsMalformedHistoryAndInvalidVolumeFields() {
        for (invalid in listOf("{}", "[null]", daily.replace("123", "-1"), daily.replace("123", "1.5"),
            daily.replace("123", "null"), daily.replace("246", "\"246\""), daily.replace("1.0", "0"),
            daily.replace("2026-11-30", "2026-11-31"))) {
            assertFailsWith<TiingoException> { decodeDailyStockVolumes(invalid) }
        }
        assertEquals(date, decodeDailyStockVolumes(daily.replace("T00:00:00.000Z", "")).single().date)
    }

}
