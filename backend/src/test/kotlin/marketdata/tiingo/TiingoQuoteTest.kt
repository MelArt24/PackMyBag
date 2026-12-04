package com.am24.marketdata.tiingo

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketQuote
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TiingoQuoteTest {
    private val quote = TiingoQuoteDto(
        ticker = "AAPL",
        timestamp = "2026-12-03T06:53:53.562765269-05:00",
        tngoLast = JsonPrimitive(BigDecimal("347.23")),
        prevClose = JsonPrimitive(BigDecimal("350.95")),
        prevDate = JsonPrimitive("2026-12-02")
    )

    @Test
    fun mapsReferenceQuote() {
        assertEquals(
            MarketQuote(
                ticker = "AAPL",
                priceUsd = BigDecimal("347.23"),
                quotedAt = Instant.parse("2026-12-03T11:53:53.562765269Z"),
                dayChangePct = BigDecimal("-1.059980"),
                changeBasis = ChangeBasis.PREVIOUS_CLOSE,
                source = MarketDataSource.TIINGO
            ),
            quote.toMarketQuote("aapl")
        )
    }

    @Test
    fun preservesExactJsonDecimalsAndIgnoresUnknownFields() {
        val decoded = decodeTiingoQuote(
            """
            [{
                "ticker": "AAPL",
                "timestamp": "2026-12-04T01:00:00.123456789Z",
                "tngoLast": 100.000000500000000000000000001,
                "prevClose": 100.000000000000000000000000001,
                "prevDate": "2026-12-03",
                "liquidity": {"ignored": true}
            }]
            """.trimIndent(),
            "AAPL"
        )
        assertEquals(BigDecimal("100.000000500000000000000000001"), decoded.priceUsd)
        assertEquals(BigDecimal("0.000000"), decoded.dayChangePct)
        assertEquals(ChangeBasis.PREVIOUS_CLOSE, decoded.changeBasis)
    }

    @Test
    fun roundsPercentageHalfUp() {
        val rounded = quote.copy(
            tngoLast = JsonPrimitive(BigDecimal("100.0000005")),
            prevClose = JsonPrimitive(BigDecimal("100"))
        ).toMarketQuote("AAPL")
        assertEquals(BigDecimal("0.000001"), rounded.dayChangePct)
    }

    @Test
    fun rejectsMissingOrInvalidPrice() {
        for (price in listOf(null, JsonPrimitive(0), JsonPrimitive(-1), JsonPrimitive("347.23"))) {
            assertFailsWith<TiingoException> { quote.copy(tngoLast = price).toMarketQuote("AAPL") }
        }
    }

    @Test
    fun rejectsMissingOrInvalidTimestamp() {
        for (timestamp in listOf(null, "invalid", "2026-12-03T06:53:53")) {
            assertFailsWith<TiingoException> { quote.copy(timestamp = timestamp).toMarketQuote("AAPL") }
        }
    }

    @Test
    fun rejectsMissingOrMismatchedTicker() {
        assertFailsWith<TiingoException> { quote.copy(ticker = null).toMarketQuote("AAPL") }
        assertFailsWith<TiingoException> { quote.toMarketQuote("MSFT") }
    }

    @Test
    fun omitsChangeWhenPreviousCloseIsUnavailableOrInvalid() {
        val incompleteQuotes = listOf(
            quote.copy(prevClose = null),
            quote.copy(prevClose = JsonPrimitive(0)),
            quote.copy(prevClose = JsonPrimitive(-1)),
            quote.copy(prevClose = JsonPrimitive("invalid")),
            quote.copy(prevDate = null),
            quote.copy(prevDate = JsonPrimitive("2026-02-30")),
            quote.copy(prevDate = JsonPrimitive("2026-12-03")),
            quote.copy(prevDate = JsonPrimitive("2026-12-04"))
        )
        for (incompleteQuote in incompleteQuotes) {
            val mapped = incompleteQuote.toMarketQuote("AAPL")
            assertEquals(BigDecimal("347.23"), mapped.priceUsd)
            assertNull(mapped.dayChangePct)
            assertNull(mapped.changeBasis)
        }
    }

    @Test
    fun rejectsEmptyMalformedAndUnexpectedResponses() {
        for (body in listOf("", "[]", "[", "{}", "null", "[{}, {}]")) {
            assertFailsWith<TiingoException> { decodeTiingoQuote(body, "AAPL") }
        }
    }
}
