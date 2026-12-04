package com.am24.marketdata

import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import com.am24.marketdata.tiingo.InitialStockQuote
import com.am24.marketdata.tiingo.PreviousClose
import com.am24.marketdata.tiingo.TiingoException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketDataBootstrapTest {
    private val apple = StockAsset(UUID.randomUUID(), "aapl", "NASDAQ", "USD")
    private val microsoft = StockAsset(UUID.randomUUID(), "MSFT", "NASDAQ", "USD")
    private val unsupported = StockAsset(UUID.randomUUID(), "SHOP", "TSX", "CAD")
    private val close = PreviousClose(BigDecimal("100.001"), LocalDate.parse("2026-12-02"))
    private val quote = MarketQuote(
        "AAPL", BigDecimal("101.01"), Instant.parse("2026-12-03T15:00:00Z"),
        null, null, MarketDataSource.TIINGO,
    )
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = Clock.fixed(
        quote.quotedAt.plusSeconds(10), ZoneOffset.UTC,
    )))

    @Test
    fun resolvesAssetIdsAndInitializesOnlyReturnedSupportedQuotes() = runBlocking {
        val service = service {
            assertEquals(setOf("AAPL", "MSFT"), it.toSet())
            listOf(InitialStockQuote(quote, close))
        }
        val result = service.bootstrap(cache)
        assertEquals(MarketDataBootstrapResult(setOf(apple.id), emptySet(), setOf(microsoft.id)), result)
        assertEquals(quote.priceUsd, cache.get(apple.id)?.priceUsd)
        assertEquals(quote.quotedAt, cache.get(apple.id)?.quotedAt)
        assertEquals(close, cache.previousClose(apple.id))
        assertNull(cache.get(microsoft.id))
        assertNull(cache.get(unsupported.id))
    }

    @Test
    fun preservesNewerPriceWhileRetainingPreviousClose() = runBlocking {
        val newer = MarketPriceUpdate("AAPL", BigDecimal("102"), quote.quotedAt.plusSeconds(1), quote.source)
        cache.update(apple.id, newer)
        val result = service { listOf(InitialStockQuote(quote, close)) }.bootstrap(cache)
        assertEquals(MarketDataBootstrapResult(emptySet(), setOf(apple.id), setOf(microsoft.id)), result)
        assertEquals(newer, cache.get(apple.id))
        assertEquals(close, cache.previousClose(apple.id))
    }

    @Test
    fun propagatesProviderFailureAndAllowsRetry() = runBlocking {
        var failed = false
        val service = service {
            if (!failed) {
                failed = true
                throw TiingoException("Tiingo rate limit exceeded")
            }
            listOf(InitialStockQuote(quote, close))
        }
        assertFailsWith<TiingoException> { service.bootstrap(cache) }
        assertTrue(cache.snapshot().isEmpty())
        assertEquals(setOf(apple.id), service.bootstrap(cache).initialized)
    }

    @Test
    fun propagatesCancellationWithoutInitializingCache() = runBlocking {
        val service = service { throw CancellationException() }
        assertFailsWith<CancellationException> { service.bootstrap(cache) }
        assertTrue(cache.snapshot().isEmpty())
    }

    private fun service(fetch: suspend (Collection<String>) -> List<InitialStockQuote>) =
        MarketDataService(
            findActiveStock = { error("Unexpected asset lookup") },
            getQuote = { error("Unexpected single quote request") },
            upsertQuote = { _, _ -> error("Unexpected quote write") },
            listActiveStocks = { listOf(apple, microsoft, unsupported) },
            getInitialQuotes = fetch,
        )
}
