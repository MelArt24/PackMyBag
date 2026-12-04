package com.am24.marketdata.quotes

import com.am24.marketdata.MarketDataService
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.tiingo.InitialStockQuote
import com.am24.marketdata.tiingo.toQuote
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuoteFreshnessPolicyTest {
    private val now = Instant.parse("2026-12-03T22:00:00Z")
    private val clock = MutableClock(now)
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = clock))
    private val asset = UUID.randomUUID()
    private val other = UUID.randomUUID()
    private val price = MarketPriceUpdate("AAPL", BigDecimal("100"), now, MarketDataSource.TIINGO)
    private val service = MarketDataService(
        findActiveStock = { error("Unexpected asset lookup") },
        getQuote = { error("Unexpected single quote request") },
        upsertQuote = { _, _ -> error("Unexpected quote persistence") },
        listActiveStocks = { error("Unexpected catalog lookup") },
        getInitialQuotes = { listOf(InitialStockQuote(price.toQuote(null), null)) },
    )

    @Test
    fun missingAndInvalidQuotesAreUnavailable() {
        cache.setConnected(true)
        assertStatus(QuoteStatus.UNAVAILABLE)
        assertFalse(cache.update(asset, price.copy(quotedAt = now.plusNanos(1))))
        assertFalse(cache.update(asset, price.copy(priceUsd = BigDecimal.ZERO)))
        assertStatus(QuoteStatus.UNAVAILABLE)
    }

    @Test
    fun agesDynamicallyAndIncludesMaximumAgeBoundary() {
        cache.setConnected(true)
        cache.update(asset, price)
        assertStatus(QuoteStatus.FRESH)
        clock.now = now.plusSeconds(120)
        assertStatus(QuoteStatus.FRESH)
        clock.now = clock.now.plusNanos(1)
        assertStatus(QuoteStatus.STALE)
    }

    @Test
    fun appliesCustomMaximumAge() {
        val policy = QuoteFreshnessPolicy(Duration.ofSeconds(10), clock)
        val quote = price.toQuote(null)
        clock.now = now.plusSeconds(11)
        assertEquals(QuoteStatus.STALE, policy.evaluate(quote, true).status)
    }

    @Test
    fun disconnectAndReconnectKeepPricesButRequireConfirmation() {
        cache.setConnected(true)
        cache.update(asset, price)
        assertStatus(QuoteStatus.FRESH)
        cache.setConnected(false)
        assertStatus(QuoteStatus.STALE)
        cache.setConnected(true)
        assertStatus(QuoteStatus.STALE)
    }

    @Test
    fun recoversThroughRestOrWebSocketIndependentlyForEachAsset() = runBlocking {
        cache.setConnected(true)
        cache.update(asset, price)
        cache.update(other, price.copy(ticker = "MSFT"))
        val oldRestGeneration = cache.restGeneration()
        cache.setConnected(false)
        assertNull(cache.restGeneration())
        cache.setConnected(true)

        cache.initialize(asset, InitialStockQuote(price.toQuote(null), null), oldRestGeneration)
        assertStatus(QuoteStatus.STALE)
        cache.update(asset, price.copy(quotedAt = now.minusSeconds(1)))
        assertStatus(QuoteStatus.STALE)

        service.bootstrap(cache, mapOf("AAPL" to listOf(asset), "MSFT" to listOf(other)))
        assertStatus(QuoteStatus.FRESH)
        assertEquals(QuoteStatus.STALE, service.currentQuote(cache, other).status)
        clock.now = now.plusSeconds(1)
        assertTrue(cache.update(other, price.copy(ticker = "MSFT", quotedAt = clock.now)))
        assertEquals(QuoteStatus.FRESH, service.currentQuote(cache, other).status)
    }

    @Test
    fun freshQuoteRemainsAvailableOutsideRegularSession() {
        cache.setConnected(true)
        cache.update(asset, price)
        assertStatus(QuoteStatus.FRESH)
        assertEquals(TradingSessionStatus.CLOSED, TradingSessionPolicy(clock).currentStatus())
    }

    private fun assertStatus(expected: QuoteStatus) {
        val result = service.currentQuote(cache, asset)
        assertEquals(expected, result.status)
        assertEquals(expected == QuoteStatus.FRESH, result.isTradingEligible)
        assertEquals(if (expected == QuoteStatus.UNAVAILABLE) null else price.toQuote(null), result.quote)
    }

    private class MutableClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    }
}
