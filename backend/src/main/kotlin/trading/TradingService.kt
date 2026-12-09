package com.am24.trading

import com.am24.marketdata.isSupported
import com.am24.marketdata.liquidity.StockLiquidityCache
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionStatus
import com.am24.progression.evaluateProgressionSafely
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

internal class TradingService(
    private val repository: TradingRepository,
    private val quotes: MarketQuoteCache,
    private val liquidity: StockLiquidityCache,
    private val clock: Clock = Clock.systemUTC(),
    private val sessions: TradingSessionPolicy = TradingSessionPolicy(),
    private val onCommitted: suspend (UUID) -> Unit = {},
) {
    suspend fun execute(userId: UUID, command: TradeCommand): TradeExecution {
        val execution = withContext(Dispatchers.IO) { executeTransaction(userId, command) }
        if (!execution.replayed) evaluateProgressionSafely("trade commit") { onCommitted(userId) }
        return execution
    }

    private suspend fun executeTransaction(userId: UUID, command: TradeCommand): TradeExecution =
        repository.inTransaction {
            val simulation = lockSimulation(command.simulationId)
            if (simulation == null || simulation.userId != userId) fail(TradeFailure.SIMULATION_NOT_FOUND)

            findExecution(command.simulationId, command.clientRequestId)?.let { original ->
                if (original.assetId != command.assetId || original.side != command.side ||
                    original.quantity.compareTo(command.quantity) != 0
                ) fail(TradeFailure.IDEMPOTENCY_CONFLICT)
                return@inTransaction TradeExecution(original, replayed = true)
            }

            if (!simulation.active) fail(TradeFailure.SIMULATION_INACTIVE)
            val asset = findTradeAsset(command.assetId) ?: fail(TradeFailure.ASSET_NOT_FOUND)
            if (asset.typeCode != "STOCK" ||
                !StockAsset(asset.id, asset.ticker, asset.marketCode, asset.quoteCurrency).isSupported()
            ) fail(TradeFailure.UNSUPPORTED_ASSET)

            val quantity = validateQuantity(command.quantity, asset.quantityStep)
            val holding = findHolding(command.simulationId, command.assetId)

            // PostgreSQL timestamps have microsecond precision. Truncation keeps
            // the persisted instant inside the same half-open session interval.
            val executedAt = clock.instant().truncatedTo(ChronoUnit.MICROS)
            when (sessions.currentStatus(executedAt)) {
                TradingSessionStatus.CLOSED -> fail(TradeFailure.MARKET_CLOSED)
                TradingSessionStatus.CALENDAR_UNAVAILABLE -> fail(TradeFailure.CALENDAR_UNAVAILABLE)
                TradingSessionStatus.OPEN -> Unit
            }
            val cachedQuote = quotes.currentQuote(command.assetId, executedAt)
            val quote = cachedQuote.quote
            if (!cachedQuote.isTradingEligible || quote == null) fail(TradeFailure.QUOTE_UNAVAILABLE)
            if (command.side == TradeSide.BUY) {
                val sessionDate = executedAt.atZone(TradingSessionPolicy.exchangeZone).toLocalDate()
                val session = checkNotNull(sessions.sessionOn(sessionDate))
                val limit = liquidity.purchaseLimit(command.assetId, executedAt)
                    ?: fail(TradeFailure.LIQUIDITY_UNAVAILABLE)

                // The one-active-run constraint and the reset lock protocol serialize
                // this aggregate with every other successful BUY for the user.
                val purchased = sessionPurchases(userId, command.assetId, session.open.toInstant(), session.close.toInstant())
                if (quantity > remainingPurchaseAllowance(limit.adtv, purchased, asset.quantityStep)) {
                    fail(TradeFailure.PURCHASE_ALLOWANCE_EXCEEDED)
                }
            }

            val calculation = calculateTrade(
                command.side, quantity, asset.quantityStep, quote.priceUsd, simulation.cashBalanceUsd,
                holding?.quantity ?: BigDecimal.ZERO, holding?.averageCostUsd ?: BigDecimal.ZERO,
            )
            updateCash(command.simulationId, calculation.cashBalanceUsd)
            if (calculation.remainingQuantity.signum() == 0) {
                deleteHolding(command.simulationId, command.assetId)
            } else {
                saveHolding(command, calculation, executedAt)
            }
            TradeExecution(insertExecution(command, calculation.amounts, executedAt), replayed = false)
        }
    private fun fail(failure: TradeFailure): Nothing = throw TradeValidationException(failure)
}
