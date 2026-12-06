package com.am24.portfolio

import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.QuoteFreshnessPolicy
import com.am24.marketdata.quotes.QuoteStatus
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortfolioServiceTest {
    // Saturday, outside regular trading hours.
    private val now = Instant.parse("2026-12-05T15:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val cache = MarketQuoteCache(QuoteFreshnessPolicy(Duration.ofMinutes(2), clock))
    private val owner = UUID.randomUUID()
    private val simulation = UUID.randomUUID()

    @Test
    fun `empty portfolio is complete and valued at available cash`() {
        val result = value("510.25")
        assertEquals(ValuationStatus.COMPLETE, result.valuationStatus)
        assertEquals(now, result.valuedAt)
        assertTrue(result.holdings.isEmpty())
        assertEquals(BigDecimal("0.00"), result.holdingsValueUsd)
        assertEquals(BigDecimal("510.25"), result.totalValueUsd)
        assertEquals(BigDecimal("10.25"), result.totalPnlUsd)
        assertEquals(BigDecimal("2.05"), result.totalPnlPct)
    }

    @Test
    fun `fresh quote values fractional remaining position after sale outside trading hours`() {
        val position = position("0.250000000000", "200.0000000000")
        cache.setConnected(true)
        quote(position, "300")
        val result = value("475.00", position)
        val holding = result.holdings.single()
        assertEquals(simulation, result.simulationId)
        assertEquals(position, holding.position)
        assertEquals(QuoteStatus.FRESH, holding.quoteStatus)
        assertEquals(now, holding.quotedAt)
        assertEquals(ValuationStatus.COMPLETE, result.valuationStatus)
        assertEquals(BigDecimal("300.0000000000"), holding.currentPriceUsd)
        assertEquals(BigDecimal("50.00"), holding.costBasisUsd)
        assertEquals(BigDecimal("75.00"), holding.marketValueUsd)
        assertEquals(BigDecimal("25.00"), holding.unrealizedPnlUsd)
        assertEquals(BigDecimal("50.00"), holding.unrealizedPnlPct)
        assertEquals(BigDecimal("550.00"), result.totalValueUsd)
        assertEquals(BigDecimal("50.00"), result.totalPnlUsd)
        assertEquals(BigDecimal("10.00"), result.totalPnlPct)
    }

    @Test
    fun `round each holding before aggregation and divide only after scaling to percent`() {
        val first = position("1.000000000000", "1.5050000000")
        val second = position("1.000000000000", "1.5050000000")
        cache.setConnected(true)
        quote(first, "1.00499999996")
        quote(second, "1.005")
        val result = value("494.00", first, second)
        for (holding in result.holdings) {
            assertEquals(BigDecimal("1.51"), holding.costBasisUsd)
            assertEquals(BigDecimal("1.01"), holding.marketValueUsd)
            assertEquals(BigDecimal("-0.50"), holding.unrealizedPnlUsd)
            assertEquals(BigDecimal("-33.11"), holding.unrealizedPnlPct)
        }
        assertEquals(BigDecimal("2.02"), result.holdingsValueUsd)
        assertEquals(BigDecimal("-3.98"), result.totalPnlUsd)
        assertEquals(BigDecimal("-0.80"), result.totalPnlPct)
    }

    @Test
    fun `zero cost basis leaves holding percentage null`() {
        val position = position("1.000000000000", "0.0000000000")
        quote(position, "10")
        val holding = value("500.00", position).holdings.single()
        assertEquals(BigDecimal("0.00"), holding.costBasisUsd)
        assertEquals(BigDecimal("10.00"), holding.unrealizedPnlUsd)
        assertNull(holding.unrealizedPnlPct)
    }

    @Test
    fun `aged quotes and disconnect retain last known price`() {
        val fresh = position("1.000000000000", "10.0000000000")
        val aged = position("1.000000000000", "20.0000000000")
        cache.setConnected(true)
        quote(fresh, "11")
        quote(aged, "22", now.minusSeconds(121))
        val mixed = value("470.00", fresh, aged)
        assertEquals(ValuationStatus.STALE_QUOTES, mixed.valuationStatus)
        assertEquals(listOf(QuoteStatus.FRESH, QuoteStatus.STALE), mixed.holdings.map { it.quoteStatus })
        assertEquals(BigDecimal("33.00"), mixed.holdingsValueUsd)

        cache.setConnected(false)
        val disconnected = value("470.00", fresh, aged)
        assertEquals(ValuationStatus.STALE_QUOTES, disconnected.valuationStatus)
        assertEquals(List(2) { QuoteStatus.STALE }, disconnected.holdings.map { it.quoteStatus })
        assertEquals(BigDecimal("503.00"), disconnected.totalValueUsd)
        assertEquals(now.minusSeconds(121), disconnected.holdings.last().quotedAt)
    }

    @Test
    fun `missing quote suppresses totals and preserves independently known values`() {
        val fresh = position("1.000000000000", "10.0000000000")
        val stale = position("0.500000000000", "20.0000000000")
        val missing = position("0.125000000000", "80.0000000000")
        cache.setConnected(true)
        quote(fresh, "12")
        quote(stale, "24", now.minusSeconds(121))
        val result = value("470.00", fresh, stale, missing)
        assertEquals(ValuationStatus.UNAVAILABLE, result.valuationStatus)
        assertEquals(BigDecimal("470.00"), result.cashBalanceUsd)
        assertNull(result.holdingsValueUsd)
        assertNull(result.totalValueUsd)
        assertNull(result.totalPnlUsd)
        assertNull(result.totalPnlPct)
        assertEquals(listOf(QuoteStatus.FRESH, QuoteStatus.STALE, QuoteStatus.UNAVAILABLE),
            result.holdings.map { it.quoteStatus })
        assertEquals(listOf(BigDecimal("12.00"), BigDecimal("12.00"), null),
            result.holdings.map { it.marketValueUsd })
        val unpriced = result.holdings.last()
        assertEquals(missing, unpriced.position)
        assertEquals(BigDecimal("10.00"), unpriced.costBasisUsd)
        assertNull(unpriced.currentPriceUsd)
        assertNull(unpriced.unrealizedPnlUsd)
        assertNull(unpriced.unrealizedPnlPct)
        assertNull(unpriced.quotedAt)
    }

    @Test
    fun `missing active simulation yields no portfolio for the supplied user`() = runBlocking {
        val caller = UUID.randomUUID()
        val service = PortfolioService({ userId ->
            assertEquals(caller, userId)
            null
        }, cache, clock)
        assertNull(service.findActivePortfolio(caller))
    }

    private fun value(cash: String, vararg positions: PortfolioPosition): Portfolio = runBlocking {
        val service = PortfolioService({ userId ->
            assertEquals(owner, userId)
            PortfolioState(simulation, BigDecimal("500.00"), BigDecimal(cash), positions.toList())
        }, cache, clock)
        assertNotNull(service.findActivePortfolio(owner))
    }

    private fun position(quantity: String, average: String) =
        PortfolioPosition(UUID.randomUUID(), "TEST", "Test Asset", BigDecimal(quantity), BigDecimal(average))

    private fun quote(position: PortfolioPosition, price: String, quotedAt: Instant = now) {
        assertTrue(cache.update(position.assetId, MarketPriceUpdate(
            position.ticker, BigDecimal(price), quotedAt, MarketDataSource.TIINGO,
        )))
    }
}
