package com.am24.marketdata.history

import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.decodeHistoricalPrices
import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.uri
import io.ktor.server.response.respondText
import io.ktor.server.testing.testApplication
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TiingoHistoricalPricesTest {
    @Test
    fun requestsAndDecodesIntradayAndDailyRawClose() = testApplication {
        externalServices {
            hosts("https://api.tiingo.com") {
                intercept(ApplicationCallPipeline.Call) {
                    assertEquals("Token fake", call.request.header(HttpHeaders.Authorization))
                    val body = when (call.request.uri) {
                        "/tiingo/equity/intraday/AAPL/prices?startDate=2026-12-04&endDate=2026-12-04&resampleFreq=5min" ->
                            """[{"date":"2026-12-04T14:30:00Z","open":10,"high":13,"low":9,"close":12.123}]"""
                        "/tiingo/equity/intraday/AAPL/prices?startDate=2026-12-04&endDate=2026-12-04&resampleFreq=60min" ->
                            """[{"date":"2026-12-04T10:00:00-05:00","close":13}]"""
                        "/tiingo/daily/AAPL/prices?startDate=2026-12-04&endDate=2026-12-04" ->
                            """[{"date":"2026-12-04T00:00:00.000Z","close":14,"adjClose":8}]"""
                        else -> error("Unexpected request")
                    }
                    call.respondText(body)
                }
            }
        }
        val date = LocalDate.parse("2026-12-04")
        val window = HistoryWindow(date, date)
        TiingoClient("fake", client).use { tiingo ->
            assertEquals(
                listOf(
                    HistoricalPricePoint.Intraday(
                        Instant.parse("2026-12-04T14:30:00Z"),
                        BigDecimal("12.123")
                    )
                ),
                tiingo.getHistoricalPrices(
                    " aapl ",
                    HistoryInterval.FIVE_MINUTES,
                    window
                )
            )
            assertEquals(listOf(HistoricalPricePoint.Intraday(Instant.parse("2026-12-04T15:00:00Z"), BigDecimal("13"))),
                tiingo.getHistoricalPrices("AAPL", HistoryInterval.SIXTY_MINUTES, window))
            assertEquals(listOf(HistoricalPricePoint.Daily(date, BigDecimal("14"))),
                tiingo.getHistoricalPrices("AAPL", HistoryInterval.DAILY, window))
            assertFailsWith<IllegalArgumentException> {
                tiingo.getHistoricalPrices("AAPL/MSFT", HistoryInterval.DAILY, window)
            }
        }
    }

    @Test
    fun skipsInvalidRowsAndRejectsMalformedPayloads() {
        val data = """[null,{"date":"2026-12-04","close":null},{"date":"2026-12-04","close":1e99999},
            {"date":"2026-12-04","adjClose":99},{"date":"2026-12-04","close":"3"},
            {"date":"2026-12-04","close":-1},{"date":"bad","close":3},{"date":"2026-12-04","close":3}]"""
        assertEquals(listOf(HistoricalPricePoint.Daily(LocalDate.parse("2026-12-04"), BigDecimal("3"))),
            decodeHistoricalPrices(data, HistoryInterval.DAILY))
        assertEquals(emptyList(), decodeHistoricalPrices("[]", HistoryInterval.FIVE_MINUTES))
        assertFailsWith<TiingoException> { decodeHistoricalPrices("{}", HistoryInterval.DAILY) }
        assertFailsWith<TiingoException> { decodeHistoricalPrices("[", HistoryInterval.DAILY) }
    }
}
