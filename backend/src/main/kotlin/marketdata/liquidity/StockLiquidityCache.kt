package com.am24.marketdata.liquidity

import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionStatus
import io.ktor.server.application.Application
import io.ktor.util.AttributeKey
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class StockLiquidityLimit(
    val adtv: BigDecimal,
    val maximumPurchaseQuantity: BigDecimal,
    val sessionDate: LocalDate,
    val firstVolumeDate: LocalDate,
    val lastVolumeDate: LocalDate,
    val calculatedAt: Instant,
)

internal class StockLiquidityCache(private val clock: Clock = Clock.systemUTC()) {
    private val limits = ConcurrentHashMap<UUID, StockLiquidityLimit>()
    private val sessionPolicy = TradingSessionPolicy(clock)

    /** A null limit blocks a BUY. A SELL does not depend on this lookup. */
    fun purchaseLimit(assetId: UUID, now: Instant = clock.instant()): StockLiquidityLimit? {
        val date = now.atZone(TradingSessionPolicy.exchangeZone).toLocalDate()
        if (sessionPolicy.currentStatus(now) != TradingSessionStatus.OPEN) return null
        return limits[assetId]?.takeIf { it.sessionDate == date }
    }

    fun clear() = limits.clear()

    fun store(assetId: UUID, limit: StockLiquidityLimit) {
        limits[assetId] = limit
    }
}

private val liquidityCacheKey = AttributeKey<StockLiquidityCache>("StockLiquidityCache")

internal val Application.stockLiquidityCache: StockLiquidityCache
    get() = attributes.computeIfAbsent(liquidityCacheKey) { StockLiquidityCache() }
