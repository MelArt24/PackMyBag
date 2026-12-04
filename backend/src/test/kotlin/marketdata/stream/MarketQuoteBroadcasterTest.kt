package com.am24.marketdata.stream

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataService
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import com.am24.marketdata.quotes.QuoteStatus
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionStatus
import com.am24.marketdata.runtime.installMarketQuoteStream
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class MarketQuoteBroadcasterTest {
    private val first = QuoteStreamAsset(UUID.randomUUID(), "AAPL", true)
    private val second = QuoteStreamAsset(UUID.randomUUID(), "MSFT", true)
    private val unsupported = QuoteStreamAsset(UUID.randomUUID(), "BTC", false)
    private val clock = MutableClock(Instant.parse("2026-12-04T14:29:59Z"))
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(Duration.ofSeconds(2), clock))
    private val policy = TradingSessionPolicy(clock)

    @Test
    fun snapshotPreservesDecimalsAndIncludesMissingQuotes() {
        val price = "12345678901234567890.1234567890123456789"
        val change = "-0.123456789012345678901"
        // Exercise the DTO's decimal serialization independently of the cache's derived change scale.
        cache.update(first.id, MarketPriceUpdate(first.ticker, BigDecimal(price), clock.instant(), MarketDataSource.TIINGO))
        val states = states()
        val priced = states.first().copy(dayChangePct = change, changeBasis = ChangeBasis.PREVIOUS_CLOSE)
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        broadcaster.publish(listOf(priced) + states.drop(1))
        val snapshot = checkNotNull(broadcaster.subscribe()).tryReceive().getOrThrow()
        val json = Json.parseToJsonElement(Json.encodeToString(snapshot)).jsonObject
        assertEquals("SNAPSHOT", json.getValue("type").jsonPrimitive.content)
        val quotes = json.getValue("quotes").jsonArray
        assertEquals(3, quotes.size)
        val actual = quotes.first().jsonObject
        assertEquals(price, actual.getValue("priceUsd").jsonPrimitive.content)
        assertEquals(change, actual.getValue("dayChangePct").jsonPrimitive.content)
        assertTrue(actual.getValue("priceUsd").jsonPrimitive.isString)
        assertTrue(actual.getValue("dayChangePct").jsonPrimitive.isString)
        val missing = quotes[1].jsonObject
        for (field in listOf("priceUsd", "quotedAt", "dayChangePct", "changeBasis", "source")) {
            assertEquals("null", missing.getValue(field).toString())
        }
        assertEquals("UNAVAILABLE", missing.getValue("quoteStatus").jsonPrimitive.content)
        assertEquals(TradingSessionStatus.CALENDAR_UNAVAILABLE, states.last().tradingSessionStatus)
        assertFalse(states.last().isTradable)
        broadcaster.stop()
    }

    @Test
    fun cancellingSamplingClosesExistingSubscriptions() = runBlocking {
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        val sampled = CompletableDeferred<Unit>()
        val job = launch {
            broadcaster.run {
                sampled.complete(Unit)
                states()
            }
        }
        withTimeout(5.seconds) { sampled.await() }
        val client = checkNotNull(broadcaster.subscribe())
        try {
            assertEquals(QuoteMessageType.SNAPSHOT, client.tryReceive().getOrThrow().type)
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(client.tryReceive().isClosed)
        assertNull(broadcaster.subscribe())
    }

    @Test
    fun batchesChangesAndKeepsSnapshotAndUpdatesConsistentAcrossClients() {
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        val initial = states()
        broadcaster.publish(initial)
        val early = checkNotNull(broadcaster.subscribe())
        val firstBatch = listOf(
            initial[0].copy(priceUsd = "1", quotedAt = clock.instant().toString()),
            initial[1].copy(dayChangePct = "0.125", changeBasis = ChangeBasis.PREVIOUS_CLOSE),
        )
        broadcaster.publish(firstBatch + initial.last())
        val late = checkNotNull(broadcaster.subscribe())

        assertEquals(QuoteStreamMessage(QuoteMessageType.SNAPSHOT, initial), early.tryReceive().getOrThrow())
        assertEquals(QuoteStreamMessage(QuoteMessageType.UPDATE, firstBatch), early.tryReceive().getOrThrow())
        assertEquals(
            QuoteStreamMessage(QuoteMessageType.SNAPSHOT, firstBatch + initial.last()),
            late.tryReceive().getOrThrow(),
        )
        broadcaster.publish(firstBatch + initial.last())
        assertTrue(early.tryReceive().isFailure)
        assertTrue(late.tryReceive().isFailure)

        val timestampOnly = firstBatch[0].copy(quotedAt = clock.instant().plusSeconds(1).toString())
        broadcaster.publish(listOf(timestampOnly, firstBatch[1], initial.last()))
        for (client in listOf(early, late)) {
            assertEquals(QuoteStreamMessage(QuoteMessageType.UPDATE, listOf(timestampOnly)), client.tryReceive().getOrThrow())
        }
        broadcaster.stop()
    }

    @Test
    fun broadcastsSessionAndFreshnessTransitionsWithoutPriceUpdates() {
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        cache.setConnected(true)
        cache.update(first.id, MarketPriceUpdate(first.ticker, BigDecimal.ONE, clock.instant(), MarketDataSource.TIINGO))
        broadcaster.publish(states())
        val client = checkNotNull(broadcaster.subscribe())
        val closed = client.tryReceive().getOrThrow().quotes.first()
        assertEquals(TradingSessionStatus.CLOSED, closed.tradingSessionStatus)
        assertEquals(QuoteStatus.FRESH, closed.quoteStatus)
        assertFalse(closed.isTradable)

        clock.now = clock.now.plusSeconds(1)
        broadcaster.publish(states())
        val opened = client.tryReceive().getOrThrow().quotes
        assertEquals(listOf(first.id.toString(), second.id.toString()), opened.map { it.assetId })
        assertEquals(closed.copy(tradingSessionStatus = TradingSessionStatus.OPEN, isTradable = true), opened[0])
        assertFalse(opened[1].isTradable)

        clock.now = clock.now.plusSeconds(2)
        broadcaster.publish(states())
        assertEquals(
            opened[0].copy(quoteStatus = QuoteStatus.STALE, isTradable = false),
            client.tryReceive().getOrThrow().quotes.single(),
        )
        broadcaster.stop()
    }

    @Test
    fun disconnectsSlowClientsAndContinuesPublishingToOtherClients() {
        val broadcaster = MarketQuoteBroadcaster(1.seconds)
        val initial = states().first()
        broadcaster.publish(listOf(initial))
        val slow = checkNotNull(broadcaster.subscribe())
        val fast = checkNotNull(broadcaster.subscribe())
        assertEquals(QuoteMessageType.SNAPSHOT, fast.tryReceive().getOrThrow().type)
        repeat(20) { index ->
            val state = initial.copy(priceUsd = index.toString())
            broadcaster.publish(listOf(state))
            assertEquals(QuoteStreamMessage(QuoteMessageType.UPDATE, listOf(state)), fast.tryReceive().getOrThrow())
        }
        assertIs<SlowQuoteSubscriber>(slow.tryReceive().exceptionOrNull())
        val reconnected = checkNotNull(broadcaster.subscribe())
        assertEquals("19", reconnected.tryReceive().getOrThrow().quotes.single().priceUsd)
        broadcaster.stop()
        assertTrue(fast.tryReceive().isClosed)
        assertTrue(reconnected.tryReceive().isClosed)
        assertNull(broadcaster.subscribe())
    }

    @Test
    fun lifecycleStartsOnceAndCancelsInitializationAtShutdown() {
        val starts = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val initialize: suspend () -> (() -> List<QuoteStreamState>) = {
            starts.incrementAndGet()
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                stopped.complete(Unit)
            }
        }
        testApplication {
            environment { config = MapApplicationConfig() }
            application {
                assertSame(installMarketQuoteStream(initialize), installMarketQuoteStream(initialize))
            }
            startApplication()
            withTimeout(5.seconds) { started.await() }
        }
        runBlocking { withTimeout(5.seconds) { stopped.await() } }
        assertEquals(1, starts.get())
    }

    @Test
    fun expiryRejectsAlreadyExpiredTokensAndCancelsAnActiveSession() = runBlocking {
        assertNull(runUntilQuoteTokenExpires(clock.instant(), clock) { error("Expired token started a session") })
        val cancelled = CompletableDeferred<Unit>()
        assertNull(runUntilQuoteTokenExpires(clock.instant().plusMillis(100), clock) {
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        })
        assertTrue(cancelled.isCompleted)
        assertEquals("finished", runUntilQuoteTokenExpires(clock.instant().plusSeconds(1), clock) { "finished" })
    }

    private fun states() = MarketDataService.currentQuoteStates(cache, listOf(first, second, unsupported), policy)

    private class MutableClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }
}
