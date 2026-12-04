package com.am24.marketdata.runtime

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataService
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import com.am24.marketdata.quotes.QuoteStatus
import com.am24.marketdata.tiingo.InitialStockQuote
import com.am24.marketdata.tiingo.PreviousClose
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.toQuote
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class MarketDataSynchronizationTest {
    private val asset = StockAsset(UUID.randomUUID(), "aapl", "NASDAQ", "USD")
    private val otherListing = StockAsset(UUID.randomUUID(), "AAPL", "NYSE", "USD")
    private val unsupported = StockAsset(UUID.randomUUID(), "SHOP", "TSX", "CAD")
    private val time = Instant.parse("2026-12-03T15:00:00Z")
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = Clock.fixed(time.plusSeconds(20), ZoneOffset.UTC)))
    private val close = PreviousClose(BigDecimal("100"), LocalDate.parse("2026-12-02"))

    @Test
    fun streamsDuringBootstrapAndCoalescesReconnectRefreshes() = runBlocking {
        withTimeout(5.seconds) {
            val requests = Channel<CompletableDeferred<List<InitialStockQuote>>>()
            val reconnect = CompletableDeferred<() -> Unit>()
            val streamed = CompletableDeferred<Unit>()
            val stopped = CompletableDeferred<Unit>()
            val sync = MarketDataSynchronization(
                service {
                    assertEquals(setOf("AAPL"), it.toSet())
                    val reply = CompletableDeferred<List<InitialStockQuote>>()
                    requests.send(reply)
                    reply.await()
                },
                cache,
                { tickers, onConnectionChanged, onPrice ->
                    assertEquals(setOf("AAPL"), tickers.toSet())
                    try {
                        onConnectionChanged(true)
                        onPrice(update("SHOP", "200", 10))
                        onPrice(update("aApL", "103", 10))
                        onPrice(update("AAPL", "999", 9))
                        reconnect.complete {
                            onConnectionChanged(false)
                            onConnectionChanged(true)
                        }
                        streamed.complete(Unit)
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                    }
                },
                requestSpacing = 10.milliseconds,
            )
            val job = launch { sync.run() }
            try {
                val initial = requests.receive()
                streamed.await()
                assertEquals(BigDecimal("103"), cache.getQuote(asset.id)?.priceUsd)
                assertEquals("AAPL", cache.getQuote(otherListing.id)?.ticker)
                assertNull(cache.getQuote(unsupported.id))
                assertNull(cache.getQuote(asset.id)?.dayChangePct)
                assertEquals(QuoteStatus.FRESH, cache.currentQuote(asset.id).status)

                repeat(20) { reconnect.await().invoke() }
                assertEquals(QuoteStatus.STALE, cache.currentQuote(asset.id).status)
                initial.complete(listOf(initial("101", 0, close)))
                val resync = requests.receive()
                assertEquals(BigDecimal("3.000000"), cache.getQuote(asset.id)?.dayChangePct)
                resync.complete(listOf(initial("102", 1, close.copy(priceUsd = BigDecimal("102")))))

                // This signal queues a partial response after the previous one has merged.
                reconnect.await().invoke()
                val partial = requests.receive()
                val quote = checkNotNull(cache.getQuote(asset.id))
                assertEquals(BigDecimal("103"), quote.priceUsd)
                assertEquals(BigDecimal("0.980392"), quote.dayChangePct)
                assertEquals(ChangeBasis.PREVIOUS_CLOSE, quote.changeBasis)
                assertEquals(time.plusSeconds(10), quote.quotedAt)
                assertEquals(MarketDataSource.TIINGO, quote.source)
                partial.complete(emptyList())
                reconnect.await().invoke()
                requests.receive()
                assertEquals(quote, cache.getQuote(asset.id))
            } finally {
                job.cancelAndJoin()
            }
            stopped.await()
        }
    }

    @Test
    fun retriesTransientRestFailureAndContinuesPeriodicRefresh() = runBlocking {
        withTimeout(10.seconds) {
            val attempts = Channel<Int>(Channel.UNLIMITED)
            var count = 0
            val sync = MarketDataSynchronization(
                service {
                    attempts.send(++count)
                    if (count == 1) throw TiingoException("Unavailable", retryable = true)
                    listOf(initial("101", count.toLong(), close))
                },
                cache,
                { _, _, _ -> awaitCancellation() },
                refreshInterval = 25.milliseconds,
                requestSpacing = 10.milliseconds,
            )
            val job = launch { sync.run() }
            try {
                repeat(3) { assertEquals(it + 1, attempts.receive()) }
                assertEquals(BigDecimal("1.000000"), cache.getQuote(asset.id)?.dayChangePct)
            } finally {
                job.cancelAndJoin()
            }
        }
    }

    @Test
    fun retainsNewestValidCloseAndOmitsInvalidComparison() {
        cache.update(asset.id, update("AAPL", "103", 10))
        cache.initialize(asset.id, initial("101", 0, close.copy(priceUsd = BigDecimal.ZERO)))
        assertNull(cache.getQuote(asset.id)?.dayChangePct)
        assertNull(cache.getQuote(asset.id)?.changeBasis)

        cache.initialize(asset.id, initial("101", 3, close))
        cache.initialize(asset.id, initial("101", 2, close.copy(priceUsd = BigDecimal.ONE)))
        cache.initialize(asset.id, initial("101", 4, close.copy(date = close.date.minusDays(1))))
        cache.initialize(asset.id, initial("101", 5, close.copy(date = close.date.plusDays(1))))
        assertEquals(close, cache.previousClose(asset.id))
        assertEquals(BigDecimal("3.000000"), cache.getQuote(asset.id)?.dayChangePct)
    }

    @Test
    fun startsOnceAndCancelsOnApplicationShutdown() {
        val starts = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val synchronize: suspend () -> Unit = {
            starts.incrementAndGet()
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        testApplication {
            application {
                installMarketDataSynchronization(synchronize)
                installMarketDataSynchronization(synchronize)
            }
            startApplication()
            withTimeout(5.seconds) { started.await() }
        }
        runBlocking { withTimeout(5.seconds) { stopped.await() } }
        assertEquals(1, starts.get())
    }

    private fun service(fetch: suspend (Collection<String>) -> List<InitialStockQuote>) =
        MarketDataService(
            findActiveStock = { error("Unexpected single asset lookup") },
            getQuote = { error("Unexpected single quote request") },
            upsertQuote = { _, _ -> error("Unexpected persistence") },
            listActiveStocks = { listOf(asset, otherListing, unsupported) },
            getInitialQuotes = fetch,
        )

    private fun update(ticker: String, price: String, seconds: Long) =
        MarketPriceUpdate(ticker, BigDecimal(price), time.plusSeconds(seconds), MarketDataSource.TIINGO)

    private fun initial(price: String, seconds: Long, previousClose: PreviousClose) =
        InitialStockQuote(update("AAPL", price, seconds).toQuote(previousClose), previousClose)
}
