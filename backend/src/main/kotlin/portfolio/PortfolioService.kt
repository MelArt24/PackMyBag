package com.am24.portfolio

import com.am24.marketdata.quotes.MarketQuoteCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.UUID

internal class PortfolioService(
    private val findActive: (UUID) -> PortfolioState?,
    private val quoteCache: MarketQuoteCache,
    private val clock: Clock = Clock.systemUTC(),
) {
    constructor(repository: PortfolioRepository, quoteCache: MarketQuoteCache) :
        this(repository::findActive, quoteCache)

    suspend fun findActivePortfolio(userId: UUID): Portfolio? {
        val state = withContext(Dispatchers.IO) { findActive(userId) } ?: return null
        return value(state)
    }

    fun value(state: PortfolioState): Portfolio {
        val (valuedAt, quotes) = quoteCache.currentQuotes(state.positions.map { it.assetId }, clock)
        return calculatePortfolio(state, quotes, valuedAt)
    }
}
