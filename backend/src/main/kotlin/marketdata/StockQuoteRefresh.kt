package com.am24.marketdata

import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.TiingoException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.sql.SQLException
import java.util.UUID

internal enum class QuoteRefreshResult {
    STORED,
    NOT_NEWER,
    ASSET_UNAVAILABLE,
    INVALID_QUOTE,
    PROVIDER_FAILURE,
    DATABASE_FAILURE,
}

internal class StockQuoteRefresh(
    private val findActiveStock: (UUID) -> StockAsset?,
    private val getQuote: suspend (String) -> MarketQuote,
    private val upsertQuote: (UUID, MarketQuote) -> Boolean,
) {
    constructor(repository: MarketDataRepository, client: TiingoClient) :
        this(repository::findActiveStock, client::getQuote, repository::upsertQuote)

    suspend fun refreshQuote(assetId: UUID): QuoteRefreshResult {
        return try {
            val asset = withContext(Dispatchers.IO) { findActiveStock(assetId) }
                ?: return QuoteRefreshResult.ASSET_UNAVAILABLE
            if (!asset.isSupported()) {
                return QuoteRefreshResult.ASSET_UNAVAILABLE
            }

            val quote = try {
                getQuote(asset.ticker)
            } catch (_: TiingoException) {
                currentCoroutineContext().ensureActive()
                return QuoteRefreshResult.PROVIDER_FAILURE
            }
            if (!quote.ticker.equals(asset.ticker, ignoreCase = true) ||
                quote.priceUsd.signum() <= 0 ||
                (quote.dayChangePct == null) != (quote.changeBasis == null)
            ) {
                return QuoteRefreshResult.INVALID_QUOTE
            }

            val stored = withContext(Dispatchers.IO) { upsertQuote(asset.id, quote) }
            if (stored) QuoteRefreshResult.STORED else QuoteRefreshResult.NOT_NEWER
        } catch (_: SQLException) {
            currentCoroutineContext().ensureActive()
            QuoteRefreshResult.DATABASE_FAILURE
        }
    }
}
