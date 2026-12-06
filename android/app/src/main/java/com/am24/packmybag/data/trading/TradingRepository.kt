package com.am24.packmybag.data.trading

import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.domain.Simulation
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface TradeStatus {
    data object Submitting : TradeStatus
    data object Uncertain : TradeStatus
    data class Rejected(val error: TradeError) : TradeStatus
    data class Executed(val trade: TradeExecution, val balance: BalanceRefresh) : TradeStatus
}

internal enum class BalanceRefresh { Refreshing, Updated, Failed }

internal data class TradeState(
    val sessionId: String,
    val ticker: String,
    val request: TradeRequest,
    val status: TradeStatus,
) {
    val blocksNewTrade: Boolean
        get() = status == TradeStatus.Submitting || status == TradeStatus.Uncertain ||
            (status is TradeStatus.Executed && status.balance == BalanceRefresh.Refreshing)
}

/** Called from the main thread. Keeps one unresolved request for the active session. */
internal class TradingRepository(
    private val session: StateFlow<String?>,
    private val api: TradingApi,
    private val activeSimulation: (String) -> Simulation?,
    private val refreshBalance: suspend (String) -> Boolean,
    private val scope: CoroutineScope,
    private val onExecuted: (String, String) -> Unit = { _, _ -> },
) {
    private val mutableState = MutableStateFlow<TradeState?>(null)
    val state = mutableState.asStateFlow()
    private var job: Job? = null

    init {
        scope.launch {
            session.collect { active ->
                if (mutableState.value?.sessionId != active) {
                    job?.cancel()
                    mutableState.value = null
                }
            }
        }
    }

    fun submit(sessionId: String, asset: CatalogAsset, side: TradeSide, quantity: BigDecimal): Boolean {
        if (quantity.signum() <= 0 || session.value != sessionId || current(sessionId)?.blocksNewTrade == true) return false
        val simulation = activeSimulation(sessionId) ?: return false
        val request = TradeRequest(
            UUID.randomUUID().toString(), simulation.id, asset.id.toString(), side, quantity.toPlainString(),
        )
        execute(TradeState(sessionId, asset.ticker, request, TradeStatus.Submitting))
        return true
    }

    fun retry(sessionId: String) {
        val pending = current(sessionId)?.takeIf { it.status == TradeStatus.Uncertain } ?: return
        execute(pending)
    }

    fun dismiss(sessionId: String, requestId: String) {
        val current = current(sessionId) ?: return
        if (!current.blocksNewTrade && current.request.clientRequestId == requestId) mutableState.value = null
    }

    private fun current(sessionId: String): TradeState? =
        mutableState.value?.takeIf { it.sessionId == sessionId && session.value == sessionId }

    private fun execute(attempt: TradeState) {
        val sessionId = attempt.sessionId
        val submitting = attempt.copy(status = TradeStatus.Submitting)
        mutableState.value = submitting
        job = scope.launch {
            val result = try {
                api.execute(sessionId, attempt.request)
            } catch (_: AuthException) {
                TradeResult.Uncertain
            }
            if (session.value != sessionId) return@launch
            when (result) {
                is TradeResult.Executed -> {
                    val trade = result.trade
                    mutableState.value = attempt.copy(status = TradeStatus.Executed(trade, BalanceRefresh.Refreshing))
                    onExecuted(sessionId, trade.simulationId)
                    val balance = if (refreshBalance(sessionId)) BalanceRefresh.Updated else BalanceRefresh.Failed
                    if (session.value == sessionId) {
                        mutableState.value = attempt.copy(status = TradeStatus.Executed(trade, balance))
                    }
                }
                is TradeResult.Rejected -> mutableState.value = attempt.copy(status = TradeStatus.Rejected(result.error))
                TradeResult.Uncertain -> mutableState.value = attempt.copy(status = TradeStatus.Uncertain)
            }
        }
    }
}
