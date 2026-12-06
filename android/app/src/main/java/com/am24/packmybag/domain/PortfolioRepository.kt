package com.am24.packmybag.domain

import com.am24.packmybag.data.trading.TradeExecution
import java.math.BigDecimal

internal enum class ValuationStatus { COMPLETE, STALE_QUOTES, UNAVAILABLE }
internal enum class HoldingQuoteStatus { FRESH, STALE, UNAVAILABLE }

internal data class Portfolio(
    val simulationId: String,
    val initialCashUsd: BigDecimal,
    val cashBalanceUsd: BigDecimal,
    val holdingsValueUsd: BigDecimal?,
    val totalValueUsd: BigDecimal?,
    val totalPnlUsd: BigDecimal?,
    val totalPnlPct: BigDecimal?,
    val valuationStatus: ValuationStatus,
    val valuedAt: String,
    val holdings: List<Holding>,
) {
    fun quantityOf(assetId: String): BigDecimal =
        holdings.firstOrNull { it.assetId == assetId }?.quantity ?: BigDecimal.ZERO
}

internal data class Holding(
    val assetId: String,
    val ticker: String,
    val name: String,
    val quantity: BigDecimal,
    val averageCostUsd: BigDecimal,
    val costBasisUsd: BigDecimal,
    val currentPriceUsd: BigDecimal?,
    val marketValueUsd: BigDecimal?,
    val unrealizedPnlUsd: BigDecimal?,
    val unrealizedPnlPct: BigDecimal?,
    val quotedAt: String?,
    val quoteStatus: HoldingQuoteStatus,
)

internal data class HistoryEntry(val trade: TradeExecution, val ticker: String, val name: String)

internal data class TransactionPage(
    val simulationId: String,
    val limit: Int,
    val offset: Int,
    val transactions: List<HistoryEntry>,
)

internal interface PortfolioRepository {
    suspend fun getPortfolio(sessionId: String): Portfolio?
    suspend fun getTransactions(sessionId: String, limit: Int, offset: Int): TransactionPage?
}

internal enum class PortfolioProblem { Connection, SessionExpired, Service, SimulationChanged }
internal class PortfolioException(val problem: PortfolioProblem) : Exception()
