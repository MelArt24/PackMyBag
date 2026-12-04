package com.am24.marketdata.tiingo

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.quotes.PreviousClose
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.header
import io.ktor.server.request.uri
import io.ktor.server.response.respondText
import io.ktor.server.testing.testApplication
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TiingoBatchTest {
    @Test
    fun fetchesNormalizedUniqueTickersInOneRequestAndParsesRowsIndependently() = testApplication {
        val requests = AtomicInteger()
        externalServices {
            hosts("https://api.tiingo.com") {
                intercept(io.ktor.server.application.ApplicationCallPipeline.Call) {
                    requests.incrementAndGet()
                    assertEquals("/tiingo/equity/intraday/AAPL,MSFT,NVDA,AMZN", call.request.uri)
                    assertEquals("Token test-token", call.request.header(HttpHeaders.Authorization))
                    call.respondText("""
                        [
                          {"ticker":"MSFT","timestamp":"2026-12-03T12:00:00Z","tngoLast":55},
                          {"ticker":"NVDA","timestamp":{},"tngoLast":30},
                          null,
                          {"ticker":"AMZN","timestamp":"invalid","tngoLast":0},
                          {"ticker":"TSLA","timestamp":"2026-12-03T12:00:00Z","tngoLast":30},
                          {"ticker":"aapl","timestamp":"2026-12-03T06:53:53.562765269-05:00",
                           "tngoLast":100.000000500000000000000000001,
                           "prevClose":100.000000000000000000000000001,"prevDate":"2026-12-02"}
                        ]
                    """.trimIndent())
                }
            }
        }
        TiingoClient("test-token", client).use { tiingo ->
            assertTrue(tiingo.getQuotes(emptyList()).isEmpty())
            assertEquals(0, requests.get())
            val quotes = tiingo.getInitialQuotes(listOf(" aapl ", "MsFt", "AAPL", "nvda", "amzn"))
                .associateBy { it.quote.ticker }
            assertEquals(1, requests.get())
            assertEquals(setOf("AAPL", "MSFT"), quotes.keys)
            val aapl = quotes.getValue("AAPL")
            assertEquals(BigDecimal("100.000000500000000000000000001"), aapl.quote.priceUsd)
            assertEquals(Instant.parse("2026-12-03T11:53:53.562765269Z"), aapl.quote.quotedAt)
            assertEquals(BigDecimal("0.000000"), aapl.quote.dayChangePct)
            assertEquals(ChangeBasis.PREVIOUS_CLOSE, aapl.quote.changeBasis)
            assertEquals(
                PreviousClose(BigDecimal("100.000000000000000000000000001"), LocalDate.parse("2026-12-02")),
                aapl.previousClose,
            )
        }
    }

    @Test
    fun reportsHttpAndMalformedPayloadFailures() = testApplication {
        val requests = AtomicInteger()
        externalServices {
            hosts("https://api.tiingo.com") {
                intercept(io.ktor.server.application.ApplicationCallPipeline.Call) {
                    when (requests.incrementAndGet()) {
                        1 -> call.respondText("", status = HttpStatusCode.TooManyRequests)
                        2 -> call.respondText("{}")
                        else -> call.respondText("[]")
                    }
                }
            }
        }
        TiingoClient("test-token", client).use { tiingo ->
            assertFailsWith<TiingoException> { tiingo.getQuotes(listOf("AAPL")) }
            assertFailsWith<TiingoException> { tiingo.getQuotes(listOf("AAPL")) }
            assertTrue(tiingo.getQuotes(listOf("AAPL")).isEmpty())
        }
    }
}
