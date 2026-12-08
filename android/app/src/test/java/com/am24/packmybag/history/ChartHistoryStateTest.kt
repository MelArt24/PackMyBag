package com.am24.packmybag.history

import com.am24.packmybag.domain.*
import com.am24.packmybag.presentation.InvestmentState
import com.am24.packmybag.presentation.PortfolioScope
import com.am24.packmybag.presentation.history.AssetHistoryKey
import com.am24.packmybag.presentation.history.ChartHistoryLoader
import com.am24.packmybag.presentation.history.PortfolioHistoryKey
import java.time.Instant
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ChartHistoryStateTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val owner = PortfolioScope("session", "simulation")
    private val initialTime = Instant.parse("2026-12-04T12:00:00Z")

    @After
    fun close() = scope.cancel()

    @Test
    fun changingPeriodAndAssetCancelsObsoleteResponsesAndDeduplicatesRequests() {
        val started = mutableListOf<AssetHistoryKey>()
        val pending = mutableListOf<Continuation<String>>()
        val loader = ChartHistoryLoader<AssetHistoryKey, String>(scope, { true }) { key ->
            started.add(key)
            suspendCoroutine { pending.add(it) }
        }
        val day = AssetHistoryKey(owner, "apple", AssetPeriod.DAY)
        val week = day.copy(period = AssetPeriod.WEEK)
        val other = week.copy(assetId = "other")

        loader.refresh(day)
        loader.refresh(day)
        assertEquals(listOf(day), started)
        loader.refresh(week)
        assertEquals(week, loader.state.value.key)
        assertEquals(listOf(day), started)
        assertNull(loader.state.value.data)
        pending[0].resume("obsolete day")
        assertEquals(listOf(day, week), started)
        assertNull(loader.state.value.data)
        loader.refresh(other)
        pending[1].resume("obsolete apple")
        assertEquals(listOf(day, week, other), started)
        assertNull(loader.state.value.data)
        pending[2].resume("selected asset")
        assertEquals("selected asset", loader.state.value.data)
        assertNull(loader.state.value.forKey(day).data)
    }

    @Test
    fun rateLimitBlocksManualAndAutomaticRefreshAndTemporaryErrorsRetainOnlyMatchingData() {
        var now = initialTime
        var calls = 0
        var problem: HistoryException? = null
        val loader = ChartHistoryLoader<String, String>(scope, { true }, { now }) {
            calls++
            problem?.let { throw it }
            "stored $it"
        }

        loader.refresh("1W")
        problem = HistoryException(HistoryProblem.RateLimited, 60)
        loader.refresh("1W")
        assertEquals("stored 1W", loader.state.value.data)
        assertEquals(initialTime.plusSeconds(60), loader.state.value.retryAt)
        loader.refresh("1M", invalidate = true)
        assertEquals(2, calls)
        assertEquals(HistoryProblem.RateLimited, loader.state.value.problem)
        assertNull(loader.state.value.data)

        now = now.plusSeconds(60)
        problem = null
        loader.refresh("1M")
        problem = HistoryException(HistoryProblem.ProviderUnavailable)
        loader.refresh("1M")
        assertEquals(4, calls)
        assertEquals("stored 1M", loader.state.value.data)
        assertEquals(HistoryProblem.ProviderUnavailable, loader.state.value.problem)
        assertNull(loader.state.value.retryAt)

        problem = HistoryException(HistoryProblem.SessionExpired)
        loader.refresh("1M")
        assertNull(loader.state.value.data)
    }

    @Test
    fun successfulTradeInvalidatesSelectedHistoryAndSimulationChangesAndLogoutClearBothCharts() {
        var active: PortfolioScope? = owner
        var historyCalls = 0
        var valuedAt = initialTime
        var portfolioFailure = false
        val pending = mutableListOf<Continuation<PortfolioHistory>>()
        val portfolioRepository = object : PortfolioRepository {
            override suspend fun getPortfolio(sessionId: String): Portfolio? {
                if (portfolioFailure) throw PortfolioException(PortfolioProblem.Connection)
                val zero = java.math.BigDecimal.ZERO
                return active?.let {
                    Portfolio(it.simulationId, zero, zero, zero, zero, zero, zero,
                        ValuationStatus.COMPLETE, valuedAt.toString(), emptyList())
                }
            }

            override suspend fun getTransactions(sessionId: String, limit: Int, offset: Int): TransactionPage? = null
        }
        val historicalData = object : HistoricalDataRepository {
            override suspend fun assetHistory(sessionId: String, assetId: String, period: AssetPeriod): AssetHistory =
                AssetHistory(assetId, "AAPL", period, "5min", "RAW_CLOSE", "TIINGO", initialTime, emptyList())

            override suspend fun portfolioHistory(sessionId: String, period: PortfolioPeriod): PortfolioHistory {
                historyCalls++
                return suspendCoroutine { pending.add(it) }
            }
        }
        val investments = InvestmentState(portfolioRepository, scope, { active }, historicalData)
        val request = PortfolioHistoryKey(owner, PortfolioPeriod.MONTH)
        investments.syncOwner()
        investments.assetChart.refresh(AssetHistoryKey(owner, "apple", AssetPeriod.DAY))
        investments.portfolioChart.refresh(request)

        investments.tradeExecuted(owner.sessionId, "old-simulation")
        assertEquals(1, historyCalls)
        investments.tradeExecuted(owner.sessionId, owner.simulationId)
        assertEquals(1, historyCalls)
        val live = PortfolioObservation(
            ObservationType.LIVE, HistoryTime.Timestamp(initialTime), java.math.BigDecimal.ZERO, ValuationStatus.COMPLETE,
        )
        val result = PortfolioHistory(owner.simulationId, request.period, listOf(live))
        pending[0].resume(result)
        assertEquals(2, historyCalls)
        assertNull(investments.portfolioChart.state.value.data)
        pending[1].resume(result)
        assertEquals(result, investments.portfolioChart.state.value.data)
        valuedAt = initialTime.plusSeconds(30)
        investments.refreshPortfolio(owner)
        val liveUpdate = investments.portfolioChart.state.value.data?.points?.single()
        assertEquals(HistoryTime.Timestamp(valuedAt), liveUpdate?.time)
        assertEquals(2, historyCalls)
        portfolioFailure = true
        investments.refreshPortfolio(owner)
        assertEquals(liveUpdate, investments.portfolioChart.state.value.data?.points?.single())

        val replacement = owner.copy(simulationId = "replacement")
        active = replacement
        investments.syncOwner()
        assertNull(investments.portfolioChart.state.value.data)
        assertNull(investments.assetChart.state.value.data)
        val replacementKey = request.copy(owner = replacement)
        investments.portfolioChart.refresh(replacementKey)
        pending[2].resume(result)
        assertEquals(HistoryProblem.SimulationChanged, investments.portfolioChart.state.value.problem)
        assertNull(investments.portfolioChart.state.value.data)
        investments.portfolioChart.refresh(replacementKey)
        investments.assetChart.refresh(AssetHistoryKey(replacement, "apple", AssetPeriod.DAY))
        active = null
        investments.syncOwner()
        pending[3].resume(result.copy(simulationId = replacement.simulationId))
        assertNull(investments.portfolioChart.state.value.key)
        assertNull(investments.assetChart.state.value.key)
        assertNull(investments.assetChart.state.value.data)
    }
}
