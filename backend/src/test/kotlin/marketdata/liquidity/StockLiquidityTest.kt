package com.am24.marketdata.liquidity

import com.am24.marketdata.persistence.LiquidityStock
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.tiingo.DailyStockVolume
import com.am24.marketdata.tiingo.TiingoException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

class StockLiquidityTest {
    private val date = LocalDate.parse("2026-11-30")
    private val now = Instant.parse("2026-11-30T15:00:00Z")
    private val calendar = TradingSessionPolicy()
    private val previous = calendar.previousSessions(date, 20)
    private val history = previous.map { DailyStockVolume(it.date, 105, 105, BigDecimal.ONE) }
    private val stock = LiquidityStock(StockAsset(UUID.randomUUID(), "AAPL", "NASDAQ", "USD"), BigDecimal("0.1"))

    @Test
    fun selectsTwentyCompletedSessionsAndRoundsOnlyTheLimit() {
        assertEquals(20, previous.size)
        assertEquals(LocalDate.parse("2026-10-30"), previous.first().date)
        assertEquals(LocalDate.parse("2026-11-27"), previous.last().date)
        assertEquals(LocalTime.of(13, 0), previous.last().close.toLocalTime())
        assertFalse(previous.any { it.date == LocalDate.parse("2026-11-26") })
        assertNull(calendar.sessionOn(LocalDate.parse("2026-11-29")))
        assertEquals(20, calendar.previousSessions(LocalDate.parse("2026-01-02"), 20).size)

        val rows = (history.dropLast(1) + history.last().copy(volume = 106, adjustedVolume = 106)).reversed() +
            DailyStockVolume(date, 99_999, 99_999, BigDecimal.ONE)
        val limit = calculate(rows)
        assertEquals(BigDecimal("105.05"), limit.adtv)
        assertEquals(BigDecimal.ONE, limit.maximumPurchaseQuantity.stripTrailingZeros())
        assertEquals(BigDecimal("1.0505"), calculate(rows, step = BigDecimal("0.0001"))
            .maximumPurchaseQuantity.stripTrailingZeros())
    }

    @Test
    fun rejectsIncompleteConflictingInvalidOrUnfinishedHistory() {
        assertFailsWith<IllegalArgumentException> { calculate(history.dropLast(1)) }
        assertFailsWith<IllegalArgumentException> { calculate(history + history.first().copy(adjustedVolume = 100)) }
        assertFailsWith<IllegalArgumentException> { calculate(history.drop(1) + history.first().copy(volume = -1)) }
        assertFailsWith<IllegalArgumentException> { calculate(history.map { it.copy(volume = 0, adjustedVolume = 0) }) }
        assertFailsWith<IllegalArgumentException> {
            calculate(history + history.last().copy(date = LocalDate.parse("2026-11-26")))
        }
        assertEquals(calculate(history), calculate(history + history.first()))
        assertFailsWith<IllegalArgumentException> {
            calculateStockLiquidity(history, previous, date, stock.quantityStep,
                previous.last().close.toInstant().minusSeconds(1))
        }
    }

    @Test
    fun verifiesHistoricalSplits() {
        val two = BigDecimal("2")
        val splitRows = history.dropLast(1).map { it.copy(adjustedVolume = 210) } +
            history.last().copy(splitFactor = two)
        assertEquals(BigDecimal("204.75"), calculate(splitRows).adtv)
        assertFailsWith<IllegalArgumentException> {
            calculate(history.dropLast(1) + history.last().copy(splitFactor = two))
        }
        val reverse = history.dropLast(1).map { it.copy(adjustedVolume = 52) } +
            history.last().copy(splitFactor = BigDecimal("0.5"))
        assertEquals(BigDecimal("54.65"), calculate(reverse).adtv)
    }

    @Test
    fun derivesLimitFromCompletedHistoryEvenWithASplitOnTheTargetDate() {
        val targetRow = DailyStockVolume(date, 11, 11, BigDecimal("0.1"))
        assertEquals(calculate(history), calculate(history + targetRow))
        assertFailsWith<IllegalArgumentException> {
            calculate(history.map { it.copy(adjustedVolume = 11) } + targetRow)
        }
    }

    @Test
    fun initializesSuccessfulStocksAndRejectsStaleLimitsAfterFailure() = runBlocking {
        val clock = MutableClock(now)
        val cache = StockLiquidityCache(clock)
        val other = stock.copy(asset = stock.asset.copy(id = UUID.randomUUID(), ticker = "MSFT"))
        val unsupported = stock.copy(asset = stock.asset.copy(marketCode = "TSX"))
        var fail = false
        val refresh = StockLiquidityRefresh({ listOf(other, stock, unsupported) }, { ticker, start, end ->
            if (fail || ticker == "MSFT") throw TiingoException("No data")
            assertEquals("AAPL", ticker)
            assertEquals(date.minusDays(45), start)
            assertEquals(date.minusDays(1), end)
            history
        }, cache, clock)
        assertNull(cache.purchaseLimit(stock.asset.id))
        assertFalse(refresh.refresh(calendar.sessionOn(date)!!))
        assertEquals(date, cache.purchaseLimit(stock.asset.id)?.sessionDate)
        assertNull(cache.purchaseLimit(other.asset.id))
        clock.now = Instant.parse("2026-11-30T21:00:00Z")
        assertNull(cache.purchaseLimit(stock.asset.id))
        clock.now = Instant.parse("2026-12-01T15:00:00Z")
        fail = true
        assertFalse(refresh.refresh(calendar.sessionOn(date.plusDays(1))!!))
        assertNull(cache.purchaseLimit(stock.asset.id))
    }

    @Test
    fun startupPreparesOnWeekendAndSchedulesNextRegularSession() = runBlocking {
        val clock = MutableClock(Instant.parse("2026-11-29T15:00:00Z"))
        val cache = StockLiquidityCache(clock)
        val scheduled = CompletableDeferred<Duration>()
        val refresh = StockLiquidityRefresh({ listOf(stock) }, { _, _, end ->
            assertEquals(date.minusDays(1), end)
            history
        }, cache, clock, wait = {
            scheduled.complete(it)
            awaitCancellation()
        })
        val worker = launch { refresh.run() }
        assertEquals(21.hours, scheduled.await())
        assertNull(cache.purchaseLimit(stock.asset.id))
        worker.cancelAndJoin()
        assertTrue(worker.isCancelled)
    }

    @Test
    fun honorsRetryDelayAndCancelsWithoutPublishing() = runBlocking {
        val clock = MutableClock(now)
        val cache = StockLiquidityCache(clock)
        val waiting = CompletableDeferred<Duration>()
        val refresh = StockLiquidityRefresh({ listOf(stock) }, { _, _, _ ->
            throw TiingoException("Rate limited", retryable = true, retryAfter = 12.seconds, rateLimited = true)
        }, cache, clock, wait = {
            waiting.complete(it)
            awaitCancellation()
        })
        val worker = launch { refresh.refresh(calendar.sessionOn(date)!!) }
        assertEquals(12.seconds, waiting.await())
        worker.cancelAndJoin()
        assertTrue(worker.isCancelled)
        assertNull(cache.purchaseLimit(stock.asset.id))
    }

    private fun calculate(
        rows: List<DailyStockVolume>,
        step: BigDecimal = stock.quantityStep,
    ) = calculateStockLiquidity(rows, previous, date, step, now)

    private class MutableClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }
}
