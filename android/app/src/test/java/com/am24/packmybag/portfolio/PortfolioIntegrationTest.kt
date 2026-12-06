package com.am24.packmybag.portfolio

import com.am24.packmybag.data.network.HttpResponse
import com.am24.packmybag.data.portfolio.PortfolioApi
import com.am24.packmybag.data.trading.TradeExecution
import com.am24.packmybag.data.trading.TradeSide
import com.am24.packmybag.domain.HistoryEntry
import com.am24.packmybag.domain.Holding
import com.am24.packmybag.domain.HoldingQuoteStatus
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioException
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.PortfolioRepository
import com.am24.packmybag.domain.TransactionPage
import com.am24.packmybag.domain.ValuationStatus
import com.am24.packmybag.presentation.InvestmentState
import com.am24.packmybag.presentation.PortfolioScope
import java.math.BigDecimal
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class PortfolioIntegrationTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val owner = PortfolioScope("session", "simulation")
    private var active: PortfolioScope? = owner
    private val calls = mutableListOf<Int>()
    private var portfolioCalls = 0
    private var portfolioResponse: suspend () -> Portfolio? = { emptyPortfolio() }
    private var historyResponse: suspend (Int) -> TransactionPage? = { page(it, emptyList()) }
    private val repository = object : PortfolioRepository {
        override suspend fun getPortfolio(sessionId: String): Portfolio? {
            portfolioCalls++
            return portfolioResponse()
        }

        override suspend fun getTransactions(sessionId: String, limit: Int, offset: Int): TransactionPage? {
            assertEquals(20, limit)
            calls.add(offset)
            return historyResponse(offset)
        }
    }
    private val investments = InvestmentState(repository, scope, { active })
    private val state get() = investments.state.value

    @After
    fun close() = scope.cancel()

    @Test
    fun decodesAllValuationStatesAndExactDecimals() = runBlocking {
        for (status in ValuationStatus.entries) {
            val unavailable = status == ValuationStatus.UNAVAILABLE
            val quote = when (status) {
                ValuationStatus.COMPLETE -> "FRESH"
                ValuationStatus.STALE_QUOTES -> "STALE"
                ValuationStatus.UNAVAILABLE -> "UNAVAILABLE"
            }
            fun value(number: String) = if (unavailable) "null" else "\"$number\""
            val quotedAt = if (unavailable) "null" else "\"2026-12-04T15:00:00Z\""
            val api = PortfolioApi { sessionId, path ->
                assertEquals(owner.sessionId, sessionId)
                assertEquals("portfolio", path)
                HttpResponse(200, """
                    {"simulationId":"simulation","initialCashUsd":"1000.00","cashBalanceUsd":"800.00",
                     "holdingsValueUsd":${value("210.00")},"totalValueUsd":${value("1010.00")},
                     "totalPnlUsd":${value("10.00")},"totalPnlPct":${value("1.00")},
                     "valuationStatus":"$status","valuedAt":"2026-12-04T15:00:01Z","holdings":[
                     {"assetId":"asset","ticker":"AAPL","name":"Apple","quantity":"1234567890123456.123456789012",
                      "averageCostUsd":"0.0000000001","costBasisUsd":"200.00","currentPriceUsd":${value("210.0000000001")},
                      "marketValueUsd":${value("210.00")},"unrealizedPnlUsd":${value("10.00")},
                      "unrealizedPnlPct":${value("5.00")},"quotedAt":$quotedAt,"quoteStatus":"$quote"}]}
                """.trimIndent())
            }
            val portfolio = requireNotNull(api.getPortfolio(owner.sessionId))
            val holding = portfolio.holdings.single()
            assertEquals(status, portfolio.valuationStatus)
            assertEquals(owner.simulationId, portfolio.simulationId)
            assertEquals("2026-12-04T15:00:01Z", portfolio.valuedAt)
            assertEquals(BigDecimal("1000.00"), portfolio.initialCashUsd)
            assertEquals(BigDecimal("800.00"), portfolio.cashBalanceUsd)
            assertEquals(BigDecimal("1234567890123456.123456789012"), holding.quantity)
            assertEquals(BigDecimal("0.0000000001"), holding.averageCostUsd)
            assertEquals(BigDecimal("200.00"), holding.costBasisUsd)
            assertEquals("AAPL", holding.ticker)
            assertEquals("Apple", holding.name)
            assertEquals(HoldingQuoteStatus.valueOf(quote), holding.quoteStatus)
            assertEquals(
                if (unavailable) List(8) { null } else
                    listOf("210.00", "1010.00", "10.00", "1.00", "210.0000000001", "210.00", "10.00", "5.00")
                        .map { it.toBigDecimal() },
                listOf(portfolio.holdingsValueUsd, portfolio.totalValueUsd, portfolio.totalPnlUsd, portfolio.totalPnlPct,
                    holding.currentPriceUsd, holding.marketValueUsd, holding.unrealizedPnlUsd, holding.unrealizedPnlPct),
            )
            assertEquals(if (unavailable) null else "2026-12-04T15:00:00Z", holding.quotedAt)
        }
    }

    @Test
    fun decodesEmptyPortfolioAndHandlesMissingSimulation() = runBlocking {
        var status = 200
        val api = PortfolioApi { _, _ ->
            HttpResponse(status, """
                {"simulationId":"simulation","initialCashUsd":"1000.00","cashBalanceUsd":"1000.00",
                 "holdingsValueUsd":"0.00","totalValueUsd":"1000.00","totalPnlUsd":"0.00","totalPnlPct":"0.00",
                 "valuationStatus":"COMPLETE","valuedAt":"2026-12-04T15:00:01Z","holdings":[]}
            """.trimIndent())
        }
        assertEquals(emptyPortfolio(), api.getPortfolio(owner.sessionId))
        status = 404
        assertNull(api.getPortfolio(owner.sessionId))
        assertNull(api.getTransactions(owner.sessionId, 20, 0))
    }

    @Test
    fun decodesPersistedExecutionAndCatalogMetadata() = runBlocking {
        val api = PortfolioApi { _, path ->
            assertEquals("transactions?limit=20&offset=0", path)
            HttpResponse(200, """
                {"simulationId":"simulation","limit":20,"offset":0,"transactions":[
                 {"transactionId":"trade","clientRequestId":"request","simulationId":"simulation","assetId":"asset",
                  "ticker":"AAPL","name":"Apple","side":"SELL","quantity":"0.125000000000",
                  "unitPriceUsd":"123.4567890123","grossAmountUsd":"15.43","feeUsd":"0.01",
                  "executedAt":"2026-12-04T15:00:00.123456Z"}]}
            """.trimIndent())
        }
        val result = requireNotNull(api.getTransactions(owner.sessionId, 20, 0))
        assertEquals(20, result.limit)
        assertEquals(0, result.offset)
        assertEquals(owner.simulationId, result.simulationId)
        assertEquals(HistoryEntry(TradeExecution(
            "trade", "request", "simulation", "asset", TradeSide.SELL, BigDecimal("0.125000000000"),
            BigDecimal("123.4567890123"), BigDecimal("15.43"), BigDecimal("0.01"), "2026-12-04T15:00:00.123456Z",
        ), "AAPL", "Apple"), result.transactions.single())
    }

    @Test
    fun refreshCoalescesRequestsAndRetainsDataOnTemporaryFailure() {
        val gate = CompletableDeferred<Portfolio>()
        portfolioResponse = { gate.await() }
        investments.refreshPortfolio(owner)
        investments.refreshPortfolio(owner)
        assertTrue(state.portfolio.loading)
        assertEquals(1, portfolioCalls)
        val holding = Holding("asset", "AAPL", "Apple", BigDecimal("0.125"), BigDecimal("100.00"), BigDecimal("12.50"),
            null, null, null, null, null, HoldingQuoteStatus.UNAVAILABLE)
        val portfolio = emptyPortfolio().copy(holdings = listOf(holding))
        gate.complete(portfolio)
        assertEquals(holding.quantity, state.portfolio.availableQuantity("asset"))
        assertEquals(BigDecimal.ZERO, state.portfolio.availableQuantity("unowned"))
        assertEquals(holding.quantity, investments.sellLimit(owner.sessionId, "asset"))

        portfolioResponse = { throw PortfolioException(PortfolioProblem.Connection) }
        investments.refreshPortfolio(owner)
        assertEquals(portfolio, state.portfolio.portfolio)
        assertEquals(PortfolioProblem.Connection, state.portfolio.problem)
        assertNull(investments.sellLimit(owner.sessionId, "asset"))
        portfolioResponse = { emptyPortfolio() }
        investments.refreshPortfolio(owner)
        assertNull(state.portfolio.problem)
        assertTrue(state.portfolio.portfolio!!.holdings.isEmpty())
    }

    @Test
    fun advancesByRawPageSizeAndDeduplicatesInServerOrder() {
        val gate = CompletableDeferred<TransactionPage>()
        historyResponse = { offset ->
            if (offset == 0) gate.await() else page(offset, listOf(1, 0))
        }
        investments.loadNextPage(owner)
        investments.loadNextPage(owner)
        assertEquals(listOf(0), calls)
        gate.complete(page(0, (20 downTo 1).toList()))
        investments.loadNextPage(owner)
        investments.loadNextPage(owner)
        assertEquals(listOf(0, 20), calls)
        assertEquals((20 downTo 0).map { it.toString() }, state.history.entries.map { it.trade.transactionId })
        assertNull(state.history.nextOffset)

        historyResponse = { offset -> page(offset, listOf(21)) }
        investments.refreshHistory(owner)
        assertEquals(listOf(0, 20, 0), calls)
        assertEquals("21", state.history.entries.single().trade.transactionId)
    }

    @Test
    fun failedPageCanRetryAndEmptyPageEndsHistory() {
        historyResponse = { offset ->
            if (offset == 0) page(0, (20 downTo 1).toList())
            else throw PortfolioException(PortfolioProblem.Service)
        }
        investments.refreshHistory(owner)
        investments.loadNextPage(owner)
        assertEquals(20, state.history.entries.size)
        assertEquals(20, state.history.nextOffset)
        assertEquals(PortfolioProblem.Service, state.history.problem)
        historyResponse = { offset -> page(offset, emptyList()) }
        investments.loadNextPage(owner)
        assertEquals(listOf(0, 20, 20), calls)
        assertNull(state.history.nextOffset)
        assertEquals(20, state.history.entries.size)
    }

    @Test
    fun tradeInvalidatesBothCachesAndRejectsInFlightPortfolio() {
        investments.refreshPortfolio(owner)
        historyResponse = { page(it, (20 downTo 1).toList()) }
        investments.refreshHistory(owner)
        investments.loadNextPage(owner)
        lateinit var oldResponse: Continuation<Portfolio?>
        portfolioResponse = { suspendCoroutine { oldResponse = it } }
        investments.refreshPortfolio(owner)
        portfolioResponse = { throw PortfolioException(PortfolioProblem.Connection) }
        historyResponse = { page(it, listOf(21)) }

        investments.tradeExecuted(owner.sessionId, owner.simulationId)
        assertEquals(listOf(0, 20, 0), calls)
        assertEquals("21", state.history.entries.single().trade.transactionId)
        assertEquals(2, portfolioCalls)
        oldResponse.resume(emptyPortfolio().copy(cashBalanceUsd = BigDecimal("900.00")))
        assertEquals(3, portfolioCalls)
        assertEquals(emptyPortfolio(), state.portfolio.portfolio)
        assertEquals(PortfolioProblem.Connection, state.portfolio.problem)
        assertTrue(state.portfolio.needsRefresh)
    }

    @Test
    fun missingOrMismatchedSimulationClearsBothCaches() {
        investments.refreshPortfolio(owner)
        historyResponse = { page(it, listOf(1)) }
        investments.refreshHistory(owner)
        portfolioResponse = { null }
        investments.refreshPortfolio(owner)
        assertNull(state.portfolio.portfolio)
        assertTrue(state.portfolio.missing)
        assertTrue(state.history.missing)
        assertTrue(state.history.entries.isEmpty())

        historyResponse = { page(it, listOf(2)).copy(simulationId = "other") }
        investments.refreshHistory(owner)
        assertEquals(PortfolioProblem.SimulationChanged, state.history.problem)
        assertTrue(state.history.entries.isEmpty())
    }

    @Test
    fun clearsStateOnSimulationChangeAndLogoutAndRejectsLateHistory() {
        investments.refreshPortfolio(owner)
        lateinit var oldResponse: Continuation<TransactionPage?>
        historyResponse = { suspendCoroutine { oldResponse = it } }
        investments.refreshHistory(owner)
        val second = owner.copy(simulationId = "next")
        active = second
        investments.syncOwner()
        assertNull(state.portfolio.portfolio)
        assertNull(investments.sellLimit(owner.sessionId, "asset"))
        investments.loadNextPage(owner)
        historyResponse = { page(it, emptyList()).copy(simulationId = second.simulationId) }
        investments.refreshHistory(second)
        oldResponse.resume(page(0, listOf(1)))
        assertEquals(second, state.owner)
        assertTrue(state.history.entries.isEmpty())
        assertNull(state.history.nextOffset)
        active = null
        investments.syncOwner()
        assertNull(state.owner)
        assertEquals(0, state.history.nextOffset)
        investments.tradeExecuted(owner.sessionId, owner.simulationId)
        assertEquals(1, portfolioCalls)
    }

    private fun emptyPortfolio() = Portfolio(
        "simulation", BigDecimal("1000.00"), BigDecimal("1000.00"), BigDecimal("0.00"),
        BigDecimal("1000.00"), BigDecimal("0.00"), BigDecimal("0.00"),
        ValuationStatus.COMPLETE, "2026-12-04T15:00:01Z", emptyList(),
    )

    private fun page(offset: Int, ids: List<Int>) = TransactionPage("simulation", 20, offset, ids.map { id ->
        HistoryEntry(TradeExecution(
            id.toString(), "request-$id", "simulation", "asset", TradeSide.BUY,
            BigDecimal.ONE, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, "2026-12-04T15:00:00Z",
        ), "AAPL", "Apple")
    })
}
