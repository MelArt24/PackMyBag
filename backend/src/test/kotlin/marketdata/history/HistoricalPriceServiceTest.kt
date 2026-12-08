package com.am24.marketdata.history

import com.am24.assets.CatalogAsset
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.TiingoRequestGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

class HistoricalPriceServiceTest {
    private val asset = CatalogAsset(UUID.randomUUID(), "STOCK", "AAPL", "Apple", "NASDAQ", "USD", "share", BigDecimal.ONE)
    private val clock = MutableClock("2026-12-04T16:00:00Z")

    @Test
    fun calculatesAllFourPeriodsFromExchangeDatesAndDailyCompletion() = runBlocking {
        val requests = mutableListOf<Pair<HistoryInterval, HistoryWindow>>()
        val service = service { interval, window ->
            requests += interval to window
            emptyList()
        }
        for (period in listOf("1D", "1W", "1M", "1Y")) {
            assertEquals(emptyList(), service.getHistory(asset.id, period).points)
        }
        assertEquals(listOf(
            HistoryInterval.FIVE_MINUTES to window("2026-12-04", "2026-12-04"),
            HistoryInterval.SIXTY_MINUTES to window("2026-11-28", "2026-12-04"),
            HistoryInterval.DAILY to window("2026-11-05", "2026-12-03"),
            HistoryInterval.DAILY to window("2025-12-05", "2026-12-03"),
        ), requests)
        clock.set("2026-12-04T21:00:00Z")
        service.getHistory(asset.id, "1M")
        assertEquals(HistoryInterval.DAILY to window("2026-11-05", "2026-12-04"), requests.last())
    }

    @Test
    fun usesPreviousSessionOnHolidaysAndWeekendsAndRefetchesAtSessionRollover() = runBlocking {
        var calls = 0
        val service = service { _, _ -> calls++; emptyList() }
        clock.set("2026-11-27T14:29:59Z")
        val prior = service.getHistory(asset.id, "1D")
        assertEquals(Instant.parse("2026-11-27T14:29:59Z"), prior.fetchedAt)
        assertEquals(prior, service.getHistory(asset.id, "1D"))
        clock.set("2026-11-27T14:30:00Z")
        service.getHistory(asset.id, "1D")
        assertEquals(2, calls)

        val selection = service { _, selected -> listOf(bar("${selected.start}T15:00:00Z")) }
        val cases = mapOf(
            "2026-11-26T16:00:00Z" to "2026-11-25T15:00:00Z",
            "2026-11-27T14:29:59Z" to "2026-11-25T15:00:00Z",
            "2026-11-28T16:00:00Z" to "2026-11-27T15:00:00Z",
            "2026-11-30T14:29:59Z" to "2026-11-27T15:00:00Z",
            "2026-11-30T15:00:00Z" to "2026-11-30T15:00:00Z",
        )
        for ((at, expected) in cases) {
            clock.set(at)
            assertEquals(listOf(normalizedBar(expected)), selection.getHistory(asset.id, "1D").points)
        }
    }

    @Test
    fun filtersOutOfSessionFutureAndConflictingBarsAcrossDstAndEarlyCloses() = runBlocking {
        clock.set("2026-03-09T15:30:00Z")
        val service = service { _, _ ->
            listOf(
                bar("2026-03-09T15:00:00Z"),
                bar("2026-03-09T18:00:00Z"),
                bar("2026-03-09T13:29:00Z"),
                bar("2026-03-09T14:00:00Z", "-1"),
                bar("2026-03-08T15:00:00Z"),
                bar("2026-03-06T14:00:00Z"),
                bar("2026-03-06T15:00:00Z"),
                bar("2026-03-06T15:00:00Z", "12.00"),
                bar("2026-03-06T16:00:00Z", "12.00000000001"),
                bar("2026-03-06T16:00:00Z", "12"),
                bar("2026-03-02T15:00:00Z"),
            )
        }
        assertEquals(listOf(normalizedBar("2026-03-06T15:00:00Z"), normalizedBar("2026-03-09T15:00:00Z")),
            service.getHistory(asset.id, "1W").points)

        clock.set("2026-11-27T19:00:00Z")
        val shortened = service { _, _ ->
            listOf(
                bar("2026-11-27T17:55:00Z"),
                bar("2026-11-27T18:00:00Z"),
                bar("2026-11-27T18:05:00Z"),
                bar("2026-11-26T15:00:00Z"),
            )
        }
        assertEquals(listOf(normalizedBar("2026-11-27T17:55:00Z")), shortened.getHistory(asset.id, "1D").points)
    }

    @Test
    fun usesOnlyCompletedCalendarSessionsForDailyHistoryAndLeavesGaps() = runBlocking {
        val service = service { _, _ ->
            listOf("2026-12-04", "2026-12-03", "2026-11-29", "2026-11-27", "2026-11-26",
                "2025-12-25", "2025-12-24", "2025-12-03").map {
                HistoricalPricePoint.Daily(LocalDate.parse(it), BigDecimal.TEN)
            }
        }
        assertEquals(listOf("2025-12-24", "2026-11-27", "2026-12-03"),
            service.getHistory(asset.id, "1Y").points.map { (it as HistoricalPricePoint.Daily).sessionDate.toString() })
    }

    @Test
    fun rejectsInvalidPeriodUnsupportedMissingAndUnavailableCalendarWithoutFetching() = runBlocking<Unit> {
        val service = HistoricalPriceService(
            { id -> if (id == asset.id) asset.copy(typeCode = "CRYPTO") else null },
            { _, _, _ -> error("unexpected Tiingo request") }, clock,
        )
        assertFailure(HistoryFailure.INVALID_PERIOD) { service.getHistory(asset.id, "1d") }
        assertFailure(HistoryFailure.UNSUPPORTED_ASSET) { service.getHistory(asset.id, "1D") }
        assertFailure(HistoryFailure.ASSET_NOT_FOUND) { service.getHistory(UUID.randomUUID(), "1D") }
        val eligible = service { _, _ -> error("unexpected Tiingo request") }
        clock.set("2026-04-01T16:00:00Z")
        assertFailure(HistoryFailure.CALENDAR_UNAVAILABLE) { eligible.getHistory(asset.id, "1Y") }
        clock.set("2028-01-01T16:00:00Z")
        assertFailure(HistoryFailure.CALENDAR_UNAVAILABLE) { eligible.getHistory(asset.id, "1D") }
    }

    @Test
    fun cachesEmptyResultsExpiresAtTtlAndDoesNotCacheProviderFailures() = runBlocking {
        var calls = 0
        val service = service { _, _ ->
            if (++calls == 2) throw TiingoException("failed")
            emptyList()
        }
        val first = service.getHistory(asset.id, "1D")
        clock.set("2026-12-04T16:04:59Z")
        assertEquals(first, service.getHistory(asset.id, "1D"))
        clock.set("2026-12-04T16:05:00Z")
        assertFailure(HistoryFailure.HISTORY_PROVIDER_UNAVAILABLE) { service.getHistory(asset.id, "1D") }
        assertEquals(clock.instant(), service.getHistory(asset.id, "1D").fetchedAt)
        assertEquals(3, calls)
    }

    @Test
    fun expiresEachPeriodAtItsTtlAndEvictsLeastRecentlyUsedEntries() = runBlocking {
        val cache = HistoricalPriceCache(clock, capacity = 2)
        val start = clock.instant()
        val sameDate = window("2026-12-04", "2026-12-04")
        suspend fun load(key: HistoricalCacheKey): HistoricalPrices = cache.getOrLoad(key) {
            HistoricalPrices(key.assetId, key.ticker, key.period, clock.instant(), emptyList())
        }
        for (period in HistoricalPeriod.entries) {
            clock.set(start.toString())
            val key = HistoricalCacheKey(asset.id, asset.ticker, period, sameDate)
            val first = load(key)
            val expiry = start.plus(period.ttl.toJavaDuration())
            clock.set(expiry.minusNanos(1).toString())
            assertEquals(first, load(key))
            clock.set(expiry.toString())
            assertEquals(expiry, load(key).fetchedAt)
        }

        clock.set(start.toString())
        val first = HistoricalCacheKey(asset.id, "AAPL", HistoricalPeriod.DAY, sameDate)
        val second = first.copy(assetId = UUID.randomUUID(), ticker = "MSFT")
        val third = first.copy(assetId = UUID.randomUUID(), ticker = "NVDA")
        load(first)
        load(second)
        load(first)
        load(third)
        clock.set(start.plusSeconds(1).toString())
        assertEquals(start, load(first).fetchedAt)
        assertEquals(clock.instant(), load(second).fetchedAt)
    }

    @Test
    fun rejectsPreviousSessionResponseWhenTheFetchCrossesTheOpen() = runBlocking {
        clock.set("2026-12-04T14:29:59Z")
        val service = service { _, selected ->
            clock.set("2026-12-04T15:00:00Z")
            listOf(bar("${selected.start}T15:00:00Z"))
        }
        assertFailure(HistoryFailure.HISTORY_TIMEOUT) { service.getHistory(asset.id, "1D") }
        assertEquals(listOf(normalizedBar("2026-12-04T15:00:00Z")), service.getHistory(asset.id, "1D").points)
    }

    @Test
    fun coalescesConcurrentLoadsAndPreservesCancellationOfWaitersAndLeader() = runBlocking {
        var calls = 0
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val service = service { _, _ ->
            if (++calls == 1) {
                started.complete(Unit)
                awaitCancellation()
            }
            release.await()
            emptyList()
        }
        val leader = async { service.getHistory(asset.id, "1D") }
        started.await()
        val cancelledWaiter = async { service.getHistory(asset.id, "1D") }
        val follower = async { service.getHistory(asset.id, "1D") }
        yield()
        assertEquals(1, calls)
        cancelledWaiter.cancelAndJoin()
        leader.cancelAndJoin()
        val otherFollower = async { service.getHistory(asset.id, "1D") }
        release.complete(Unit)
        assertEquals(follower.await(), otherFollower.await())
        assertEquals(2, calls)
    }

    @Test
    fun timesOutInSharedGateAndReleasesItForSubsequentWork() = runBlocking {
        var elapsed = Duration.ZERO
        val waiting = CompletableDeferred<Unit>()
        val gate = TiingoRequestGate({ elapsed }) {
            waiting.complete(Unit)
            awaitCancellation()
        }
        val rateLimit = TiingoException("rate limited", true, 17.seconds, true)
        val service = service(timeout = 100.milliseconds) { _, _ ->
            gate.run { throw rateLimit }
        }
        val error = assertFailure(HistoryFailure.HISTORY_RATE_LIMITED) { service.getHistory(asset.id, "1D") }
        assertEquals(17.seconds, error.retryAfter)
        var sent = false
        val second = service(timeout = 100.milliseconds) { _, _ ->
            gate.run { sent = true; emptyList() }
        }
        assertFailure(HistoryFailure.HISTORY_TIMEOUT) { second.getHistory(asset.id, "1D") }
        assertEquals(Unit, waiting.await())
        assertFalse(sent)
        elapsed = 17.seconds
        second.getHistory(asset.id, "1D")
        assertEquals(true, sent)
    }

    private suspend fun assertFailure(reason: HistoryFailure, action: suspend () -> Unit): HistoricalPriceException =
        assertFailsWith<HistoricalPriceException> { action() }.also { assertEquals(reason, it.reason) }

    private fun service(
        timeout: Duration = 12.seconds,
        fetch: suspend (HistoryInterval, HistoryWindow) -> List<HistoricalPricePoint>,
    ) = HistoricalPriceService({ asset }, { _, interval, window -> fetch(interval, window) }, clock, timeout = timeout)

    private fun window(start: String, end: String) = HistoryWindow(LocalDate.parse(start), LocalDate.parse(end))
    private fun bar(at: String, price: String = "12") = HistoricalPricePoint.Intraday(Instant.parse(at), BigDecimal(price))
    private fun normalizedBar(at: String) = bar(at, "12.0000000000")

    private class MutableClock(at: String) : Clock() {
        private var now = Instant.parse(at)
        fun set(at: String) { now = Instant.parse(at) }
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)
    }
}
