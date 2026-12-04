package com.am24.marketdata.quotes

import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketQuoteCacheTest {
    private val assetId = UUID.randomUUID()
    private val quote = MarketPriceUpdate(
        "AAPL",
        BigDecimal("347.230000000100"),
        Instant.parse("2026-12-03T11:53:53.562765269Z"),
        MarketDataSource.TIINGO,
    )
    private val newer = quote.copy(
        priceUsd = BigDecimal("348.230000000200"),
        quotedAt = quote.quotedAt.plusNanos(1),
    )
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = Clock.fixed(
        quote.quotedAt.plusSeconds(1), ZoneOffset.UTC,
    )))

    @Test
    fun acceptsInitialUpdate() {
        assertTrue(cache.update(assetId, quote))
    }

    @Test
    fun retrievesExistingQuoteWithExactPriceAndTimestamp() {
        cache.update(assetId, quote)

        assertEquals(quote, cache.get(assetId))
    }

    @Test
    fun returnsNullForMissingAsset() {
        assertNull(cache.get(assetId))
    }

    @Test
    fun replacesQuoteWithStrictlyNewerUpdate() {
        cache.update(assetId, quote)

        assertTrue(cache.update(assetId, newer))
        assertEquals(newer, cache.get(assetId))
    }

    @Test
    fun rejectsEqualAndOlderUpdates() {
        cache.update(assetId, quote)

        assertFalse(cache.update(assetId, quote))
        assertFalse(cache.update(assetId, quote.copy(priceUsd = newer.priceUsd)))
        assertFalse(cache.update(assetId, newer.copy(quotedAt = quote.quotedAt.minusNanos(1))))
        assertEquals(quote, cache.get(assetId))
    }

    @Test
    fun updatesAssetsIndependently() {
        val otherAssetId = UUID.randomUUID()
        cache.update(assetId, newer)

        assertTrue(cache.update(otherAssetId, quote))
        assertEquals(newer, cache.get(assetId))
        assertEquals(quote, cache.get(otherAssetId))
    }

    @Test
    fun snapshotIsIsolatedFromLaterUpdates() {
        val otherAssetId = UUID.randomUUID()
        cache.update(assetId, quote)
        val snapshot = cache.snapshot()

        cache.update(assetId, newer)
        cache.update(otherAssetId, quote)

        assertEquals(mapOf(assetId to quote), snapshot)
        assertEquals(mapOf(assetId to newer, otherAssetId to quote), cache.snapshot())
    }

    @Test
    fun concurrentUpdatesPreserveNewestTimestamp() {
        val workerCount = 4
        val ready = CountDownLatch(workerCount)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(workerCount)
        val updates = (0L until 256L).map { quote.copy(quotedAt = quote.quotedAt.plusNanos(it)) }
        val newest = updates.last()
        try {
            val workers = updates.reversed().chunked(updates.size / workerCount).map { batch ->
                executor.submit {
                    ready.countDown()
                    check(start.await(5, SECONDS))
                    batch.forEach { cache.update(assetId, it) }
                }
            }

            assertTrue(ready.await(5, SECONDS))
            start.countDown()
            workers.forEach { it.get(5, SECONDS) }

            assertEquals(newest, cache.get(assetId))
        } finally {
            executor.shutdownNow()
        }
    }
}
