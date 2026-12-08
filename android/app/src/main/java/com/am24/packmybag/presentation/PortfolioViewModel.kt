package com.am24.packmybag.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.HistoryEntry
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioException
import com.am24.packmybag.domain.PortfolioProblem
import com.am24.packmybag.domain.PortfolioRepository
import com.am24.packmybag.presentation.simulation.SimulationViewModel
import com.am24.packmybag.domain.AssetHistory
import com.am24.packmybag.domain.HistoricalDataRepository
import com.am24.packmybag.domain.HistoryException
import com.am24.packmybag.domain.HistoryProblem
import com.am24.packmybag.domain.PortfolioHistory
import com.am24.packmybag.presentation.history.AssetHistoryKey
import com.am24.packmybag.presentation.history.ChartHistoryLoader
import com.am24.packmybag.presentation.history.PortfolioHistoryKey
import com.am24.packmybag.presentation.history.withLivePortfolio
import java.math.BigDecimal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class PortfolioScope(
    val sessionId: String,
    val simulationId: String
)

internal data class PortfolioUiState(
    val portfolio: Portfolio? = null,
    val loading: Boolean = false,
    val missing: Boolean = false,
    val problem: PortfolioProblem? = null,
    val needsRefresh: Boolean = false,
) {
    fun availableQuantity(assetId: String): BigDecimal? = portfolio?.quantityOf(assetId)

    // An outdated snapshot is useful for display but must not block a valid sell.
    fun sellLimit(assetId: String): BigDecimal? =
        if (needsRefresh || problem != null) null else availableQuantity(assetId)
}

internal data class HistoryUiState(
    val entries: List<HistoryEntry> = emptyList(),
    val loading: Boolean = false,
    val missing: Boolean = false,
    val problem: PortfolioProblem? = null,
    val nextOffset: Int? = 0,
)

internal data class InvestmentUiState(
    val owner: PortfolioScope? = null,
    val portfolio: PortfolioUiState = PortfolioUiState(),
    val history: HistoryUiState = HistoryUiState(),
)

internal class PortfolioViewModel(
    simulation: SimulationViewModel,
    repository: PortfolioRepository,
    historicalData: HistoricalDataRepository,
) : ViewModel() {
    val investments = InvestmentState(
        repository, viewModelScope,
        currentOwner = {
            simulation.session.value?.let { sessionId ->
                simulation.activeSimulation(sessionId)?.let { PortfolioScope(sessionId, it.id) }
            }
        },
        historicalData = historicalData,
        onSimulationChanged = { simulation.refreshActive(it.sessionId) },
    )

    init {
        viewModelScope.launch {
            combine(simulation.session, simulation.state) { _, _ -> Unit }
                .collect { investments.syncOwner() }
        }
    }
}

/** Main-thread state shared by Home, Portfolio, Asset Details and History. */
internal class InvestmentState(
    private val repository: PortfolioRepository,
    private val scope: CoroutineScope,
    private val currentOwner: () -> PortfolioScope?,
    historicalData: HistoricalDataRepository? = null,
    private val onSimulationChanged: suspend (PortfolioScope) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(InvestmentUiState())
    val state = mutableState.asStateFlow()
    val assetChart = ChartHistoryLoader<AssetHistoryKey, AssetHistory>(scope, { currentOwner() == it.owner }) { key ->
        val api = historicalData ?: throw HistoryException(HistoryProblem.Service)
        api.assetHistory(key.owner.sessionId, key.assetId, key.period)
    }
    val portfolioChart = ChartHistoryLoader<PortfolioHistoryKey, PortfolioHistory>(scope, { currentOwner() == it.owner }) { key ->
        val api = historicalData ?: throw HistoryException(HistoryProblem.Service)
        val result = api.portfolioHistory(key.owner.sessionId, key.period)
        currentCoroutineContext().ensureActive()
        if (result.simulationId != key.owner.simulationId && currentOwner() == key.owner) {
            scope.launch { onSimulationChanged(key.owner) }
            throw HistoryException(HistoryProblem.SimulationChanged)
        }
        val currentPortfolio = state.value.takeIf { it.owner == key.owner }
            ?.portfolio?.takeUnless { it.needsRefresh }?.portfolio
        result.withLivePortfolio(currentPortfolio)
    }
    private val portfolioLock = Mutex()
    private val historyLock = Mutex()
    private var portfolioJob: Job? = null
    private var historyJob: Job? = null
    private var historyRequested = false

    fun syncOwner() {
        val owner = currentOwner()
        if (state.value.owner == owner) return
        assetChart.clear()
        clearRequests()
        historyRequested = false
        mutableState.value = InvestmentUiState(owner)
    }

    fun refreshPortfolio(owner: PortfolioScope) {
        if (!accept(owner) || state.value.portfolio.loading) return
        updatePortfolio(state.value.portfolio.copy(loading = true, problem = null))
        portfolioJob = scope.launch {
            portfolioLock.withLock {
                if (currentOwner() != owner) return@withLock
                try {
                    val portfolio = repository.getPortfolio(owner.sessionId)
                    currentCoroutineContext().ensureActive()
                    if (currentOwner() != owner) return@withLock
                    when {
                        portfolio == null -> invalidateSimulation(owner, missing = true)
                        portfolio.simulationId != owner.simulationId -> invalidateSimulation(owner, missing = false)
                        else -> {
                            updatePortfolio(PortfolioUiState(portfolio))
                            portfolioChart.state.value.key?.takeIf { it.owner == owner }?.let { key ->
                                portfolioChart.updateData(key) { it.withLivePortfolio(portfolio) }
                            }
                        }
                    }
                } catch (failure: PortfolioException) {
                    currentCoroutineContext().ensureActive()
                    if (currentOwner() != owner) return@withLock
                    updatePortfolio(state.value.portfolio.copy(
                        loading = false, problem = failure.problem, needsRefresh = true,
                    ))
                }
            }
        }
    }

    fun refreshHistory(owner: PortfolioScope) {
        if (!accept(owner)) return
        historyJob?.cancel()
        updateHistory(HistoryUiState())
        loadNextPage(owner)
    }

    fun loadNextPage(owner: PortfolioScope) {
        if (!accept(owner)) return
        val history = state.value.history
        val offset = history.nextOffset ?: return
        if (history.loading) return
        historyRequested = true
        updateHistory(history.copy(loading = true, problem = null))
        historyJob = scope.launch {
            historyLock.withLock {
                if (currentOwner() != owner) return@withLock
                try {
                    val page = repository.getTransactions(owner.sessionId, PAGE_SIZE, offset)
                    currentCoroutineContext().ensureActive()
                    if (currentOwner() != owner) return@withLock
                    when {
                        page == null -> invalidateSimulation(owner, missing = true)
                        page.simulationId != owner.simulationId ||
                            page.transactions.any { it.trade.simulationId != owner.simulationId } ->
                            invalidateSimulation(owner, missing = false)
                        else -> {
                            val entries = (history.entries + page.transactions).distinctBy { it.trade.transactionId }
                            val nextOffset = if (page.transactions.size < PAGE_SIZE || offset > Int.MAX_VALUE - PAGE_SIZE) {
                                null
                            } else offset + page.transactions.size
                            updateHistory(HistoryUiState(entries = entries, nextOffset = nextOffset))
                        }
                    }
                } catch (failure: PortfolioException) {
                    currentCoroutineContext().ensureActive()
                    if (currentOwner() != owner) return@withLock
                    updateHistory(history.copy(loading = false, problem = failure.problem))
                }
            }
        }
    }

    fun tradeExecuted(sessionId: String, simulationId: String) {
        val owner = PortfolioScope(sessionId, simulationId)
        if (!accept(owner)) return
        portfolioJob?.cancel()
        updatePortfolio(state.value.portfolio.copy(loading = false, needsRefresh = true))
        refreshPortfolio(owner)
        if (historyRequested) refreshHistory(owner)
        portfolioChart.state.value.key?.takeIf { it.owner == owner }?.let {
            portfolioChart.refresh(it, invalidate = true)
        }
    }

    fun sellLimit(sessionId: String, assetId: String): BigDecimal? {
        val owner = currentOwner() ?: return null
        return state.value.takeIf { it.owner == owner && owner.sessionId == sessionId }
            ?.portfolio?.sellLimit(assetId)
    }

    private fun invalidateSimulation(owner: PortfolioScope, missing: Boolean) {
        clearRequests()
        val problem = if (missing) null else PortfolioProblem.SimulationChanged
        mutableState.value = InvestmentUiState(
            owner,
            PortfolioUiState(missing = missing, problem = problem),
            HistoryUiState(missing = missing, problem = problem),
        )
        if (!missing) scope.launch { onSimulationChanged(owner) }
    }

    private fun accept(owner: PortfolioScope): Boolean {
        syncOwner()
        return state.value.owner == owner
    }

    private fun clearRequests() {
        portfolioChart.clear()
        portfolioJob?.cancel()
        historyJob?.cancel()
    }

    private fun updatePortfolio(portfolio: PortfolioUiState) {
        mutableState.value = state.value.copy(portfolio = portfolio)
    }

    private fun updateHistory(history: HistoryUiState) {
        mutableState.value = state.value.copy(history = history)
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
