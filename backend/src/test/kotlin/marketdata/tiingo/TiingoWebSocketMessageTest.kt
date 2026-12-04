package com.am24.marketdata.tiingo

import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TiingoWebSocketMessageTest {
    @Test
    fun parsesReferencePriceWithNormalizedTickerAndUtcTimestamp() {
        val update = assertIs<TiingoWebSocketMessage.Price>(decode(priceMessage())).update

        assertEquals(
            MarketPriceUpdate(
                "NVDA",
                BigDecimal("148.235"),
                Instant.parse("2026-12-03T15:18:01.663443105Z"),
                MarketDataSource.TIINGO
            ),
            update
        )
        assertEquals("IEX", normalizeTiingoTicker(" iex "))
    }

    @Test
    fun preservesExactDecimalAndScale() {
        val price = "148.2350000000000000000000010"
        val update = assertIs<TiingoWebSocketMessage.Price>(decode(priceMessage(price = price))).update
        assertEquals(BigDecimal(price), update.priceUsd)
    }

    @Test
    fun rejectsInvalidPricesAndTimestamps() {
        for (price in listOf("0", "-1", "null", "true", "\"148.235\"", "[]")) {
            assertEquals(TiingoWebSocketMessage.Ignored, decode(priceMessage(price = price)), price)
        }
        for (timestamp in listOf("invalid", "2026-12-03T10:18:01", "2026-02-30T10:18:01Z")) {
            assertEquals(TiingoWebSocketMessage.Ignored, decode(priceMessage(timestamp = timestamp)), timestamp)
        }
    }

    @Test
    fun recognizesControlMessagesAndProviderErrors() {
        assertEquals(
            TiingoWebSocketMessage.Heartbeat,
            decode("""{"response":{"message":"HeartBeat","code":200},"messageType":"H"}""")
        )
        assertEquals(
            TiingoWebSocketMessage.Subscribed,
            decode("""{"data":{"subscriptionId":61},"response":{"code":200},"messageType":"I"}""")
        )
        assertEquals(
            TiingoWebSocketMessage.Error(401),
            decode("""{"response":{"code":401},"messageType":"E"}""")
        )
    }

    @Test
    fun ignoresMalformedUnexpectedAndUnsubscribedMessages() {
        val ignored = listOf(
            "{", "[]", "{}", """{"messageType":[]}""",
            """{"messageType":"U"}""",
            """{"messageType":"I","response":{"code":200}}""",
            """{"service":"cons","messageType":"A","data":[1,2]}""",
            priceMessage().replace("cons", "iex"),
            priceMessage(ticker = "TSLA")
        )
        for (message in ignored) {
            assertEquals(TiingoWebSocketMessage.Ignored, decode(message), message)
        }
    }

    private fun decode(message: String) = decodeTiingoWebSocketMessage(message, setOf("NVDA"))

    private fun priceMessage(
        price: String = "148.235",
        timestamp: String = "2026-12-03T10:18:01.663443105-05:00",
        ticker: String = "nvda"
    ): String = """{"service":"cons","messageType":"A","data":["$timestamp","$ticker",$price]}"""
}
