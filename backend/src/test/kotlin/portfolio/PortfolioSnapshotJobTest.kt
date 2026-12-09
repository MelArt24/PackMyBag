package com.am24.portfolio

import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioSnapshotJobTest {
    private val date = LocalDate.parse("2026-12-05") // Saturday
    private val start = Instant.parse("2026-12-05T21:59:00Z")
    private val midnight = start.plusSeconds(60)

    @Test
    fun schedulesUsingKyivDateAndLocalTime() {
        assertEquals(start, nextSnapshotExecution(start.minusSeconds(1)))
        assertEquals(start, nextSnapshotExecution(start))
        assertEquals(start.plusSeconds(86400), nextSnapshotExecution(start.plusSeconds(1)))
        assertEquals(date, snapshotDate(midnight.minusSeconds(1)))
        assertEquals(date.plusDays(1), snapshotDate(midnight))
        val christmas = Instant.parse("2026-12-25T21:58:59Z")
        assertEquals(christmas.plusSeconds(1), nextSnapshotExecution(christmas))
    }

    @Test
    fun daylightSavingChangesElapsedTimeBetweenRuns() {
        val spring = Instant.parse("2026-03-28T21:59:00Z")
        val autumn = Instant.parse("2026-10-24T20:59:00Z")
        assertEquals(spring.plus(Duration.ofHours(23)), nextSnapshotExecution(spring.plusSeconds(1)))
        assertEquals(autumn.plus(Duration.ofHours(25)), nextSnapshotExecution(autumn.plusSeconds(1)))
    }

    @Test
    fun startupWaitsAndMissedExecutionIsSkipped() = runBlocking {
        val clock = MutableClock(start.minusSeconds(10))
        val executions = mutableListOf<LocalDate>()
        var waits = 0
        val job = launch {
            runSnapshotSchedule(clock, wait = {
                waits++
                clock.now = when {
                    waits == 1 -> midnight
                    clock.now < start.plusSeconds(86400) -> start.plusSeconds(86400)
                    else -> awaitCancellation()
                }
            }) { executions += it }
        }
        job.joinAfterCancellationCheck { assertEquals(listOf(date.plusDays(1)), executions) }
    }

    @Test
    fun startupDuringWindowRunsOnceAndCancelsWhileWaiting() = runBlocking {
        val executions = mutableListOf<LocalDate>()
        val job = launch {
            runSnapshotSchedule(MutableClock(start.plusSeconds(15)), wait = { awaitCancellation() }) {
                executions += it
            }
        }
        job.joinAfterCancellationCheck { assertEquals(listOf(date), executions) }
    }

    @Test
    fun valuesEmptyAndMultipleHoldingsAndPreservesExistingSnapshots() = runBlocking {
        val clock = MutableClock(start)
        val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = clock))
        cache.setConnected(true)
        val first = position("AAA")
        val second = position("BBB")
        cache.update(first.assetId, quote(first, "10.005", start))
        cache.update(second.assetId, quote(second, "5.00", start))
        val empty = state()
        val invested = state(first, second)
        val archived = state(first)
        val store = FakeStore(listOf(empty, invested, archived)).apply { this.archived += archived.simulationId }
        val service = service(store, cache, clock)

        assertEquals(SnapshotSummary(2, 2, 0, 0), service.record(date))
        assertEquals("0.00".toBigDecimal(), store.saved.getValue(date to empty.simulationId).holdingsValueUsd)
        val snapshot = store.saved.getValue(date to invested.simulationId)
        assertEquals(ValuationStatus.COMPLETE, snapshot.valuationStatus)
        assertEquals("115.01".toBigDecimal(), snapshot.totalValueUsd)
        cache.setConnected(false)
        assertEquals(SnapshotSummary(2, 0, 2, 0), service.record(date))
        assertEquals(snapshot, store.saved.getValue(date to invested.simulationId))
    }

    @Test
    fun staleAndMissingQuotesFailuresAndConcurrentArchivalAreIndependent() = runBlocking {
        val clock = MutableClock(start)
        val cache = MarketQuoteCache(QuoteFreshnessPolicy(clock = clock))
        val priced = position("AAA")
        val missing = position("BBB")
        cache.update(priced.assetId, quote(priced, "10.00", start.minusSeconds(121)))
        val stale = state(priced)
        val unavailable = state(priced, missing)
        val failure = state()
        val archivedDuringCapture = state()
        val store = FakeStore(listOf(failure, stale, unavailable, archivedDuringCapture)).apply {
            failing += failure.simulationId
        }
        store.afterRead = { store.archived += archivedDuringCapture.simulationId }

        assertEquals(SnapshotSummary(4, 2, 1, 1), service(store, cache, clock).record(date))
        assertEquals(ValuationStatus.STALE_QUOTES, store.saved.getValue(date to stale.simulationId).valuationStatus)
        val snapshot = store.saved.getValue(date to unavailable.simulationId)
        assertEquals(ValuationStatus.UNAVAILABLE, snapshot.valuationStatus)
        assertEquals("100.00".toBigDecimal(), snapshot.cashBalanceUsd)
        assertNull(snapshot.holdingsValueUsd)
        assertNull(snapshot.totalValueUsd)
    }

    @Test
    fun discardsLateCaptureButAllowsPreviouslyCapturedStateToBeWrittenAfterMidnight() = runBlocking {
        val clock = MutableClock(midnight.minusSeconds(1))
        val portfolio = state()
        val store = FakeStore(listOf(portfolio))
        val service = service(store, MarketQuoteCache(), clock)
        store.afterRead = { clock.now = midnight }
        assertEquals(SnapshotSummary(1, 0, 1, 0), service.record(date))
        assertTrue(store.saved.isEmpty())

        clock.now = midnight.minusSeconds(1)
        store.afterRead = {}
        store.beforeInsert = { clock.now = midnight }
        assertEquals(SnapshotSummary(1, 1, 0, 0), service.record(date))
        assertTrue(store.saved.containsKey(date to portfolio.simulationId))
        assertEquals(SnapshotSummary(), service.record(date))
    }

    private suspend fun kotlinx.coroutines.Job.joinAfterCancellationCheck(check: () -> Unit) {
        kotlinx.coroutines.yield()
        try {
            check()
        } finally {
            cancelAndJoin()
        }
        assertTrue(isCancelled)
    }

    private fun service(store: FakeStore, cache: MarketQuoteCache, clock: Clock) =
        PortfolioSnapshotService(store, cache, clock, LoggerFactory.getLogger(javaClass))

    private fun quote(position: PortfolioPosition, price: String, at: Instant) =
        MarketPriceUpdate(position.ticker, price.toBigDecimal(), at, MarketDataSource.TIINGO)

    private fun position(ticker: String) =
        PortfolioPosition(UUID.randomUUID(), ticker, ticker, "1".toBigDecimal(), "1".toBigDecimal())

    private fun state(vararg positions: PortfolioPosition) =
        PortfolioState(UUID.randomUUID(), "100.00".toBigDecimal(), "100.00".toBigDecimal(), positions.toList())

    private class MutableClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    private class FakeStore(private val states: List<PortfolioState>) : PortfolioSnapshotStore {
        val saved = mutableMapOf<Pair<LocalDate, UUID>, Portfolio>()
        val archived = mutableSetOf<UUID>()
        val failing = mutableSetOf<UUID>()
        var afterRead: () -> Unit = {}
        var beforeInsert: () -> Unit = {}

        override fun readActivePortfolios() =
            states.filterNot { it.simulationId in archived }
                .map { SnapshotPortfolio(it, it.simulationId, Instant.EPOCH) }
                .also { afterRead() }

        override fun insertIfActive(date: LocalDate, portfolio: Portfolio): Boolean {
            beforeInsert()
            check(portfolio.simulationId !in failing)
            if (portfolio.simulationId in archived) return false
            return saved.putIfAbsent(date to portfolio.simulationId, portfolio) == null
        }
    }
}
