package com.am24.marketdata

import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.CachedMarketQuote
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionStatus
import com.am24.marketdata.stream.QuoteStreamAsset
import com.am24.marketdata.stream.QuoteStreamState
import com.am24.marketdata.tiingo.InitialStockQuote
import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.normalizeTiingoTicker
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

private val supportedStockMarkets = setOf("NASDAQ", "NYSE")

internal data class MarketDataBootstrapResult(
    val initialized: Set<UUID>,
    val retained: Set<UUID>,
    val missing: Set<UUID>,
)

internal class MarketDataService(
    private val findActiveStock: (UUID) -> StockAsset?,
    private val getQuote: suspend (String) -> MarketQuote,
    private val upsertQuote: (UUID, MarketQuote) -> Boolean,
    private val listActiveStocks: () -> List<StockAsset>,
    private val getInitialQuotes: suspend (Collection<String>) -> List<InitialStockQuote>,
) {
    constructor(repository: MarketDataRepository, client: TiingoClient) :
        this(
            repository::findActiveStock,
            client::getQuote,
            repository::upsertQuote,
            repository::listActiveStocks,
            client::getInitialQuotes,
        )

    suspend fun loadSupportedStocks(): Map<String, List<UUID>> =
        withContext(Dispatchers.IO) { listActiveStocks() }
            .filter { it.isSupported() }
            .groupBy({ normalizeTiingoTicker(it.ticker) }, StockAsset::id)

    fun currentQuote(cache: MarketQuoteCache, assetId: UUID): CachedMarketQuote = cache.currentQuote(assetId)

    companion object {
        fun currentQuoteStates(
            cache: MarketQuoteCache,
            assets: List<QuoteStreamAsset>,
            tradingSession: TradingSessionPolicy,
        ): List<QuoteStreamState> {
            val session = tradingSession.currentStatus()
            return assets.map { asset ->
                val cached = cache.currentQuote(asset.id)
                val quote = cached.quote
                val status = if (asset.hasSupportedSession) session else TradingSessionStatus.CALENDAR_UNAVAILABLE
                QuoteStreamState(
                    assetId = asset.id.toString(),
                    ticker = asset.ticker,
                    priceUsd = quote?.priceUsd?.toPlainString(),
                    quotedAt = quote?.quotedAt?.toString(),
                    dayChangePct = quote?.dayChangePct?.toPlainString(),
                    changeBasis = quote?.changeBasis,
                    source = quote?.source,
                    quoteStatus = cached.status,
                    tradingSessionStatus = status,
                    isTradable = cached.isTradingEligible && status == TradingSessionStatus.OPEN,
                )
            }
        }
    }

    /** Provider and database failures propagate to the caller, which can retry. */
    suspend fun bootstrap(cache: MarketQuoteCache): MarketDataBootstrapResult =
        bootstrap(cache, loadSupportedStocks())

    suspend fun bootstrap(
        cache: MarketQuoteCache,
        assetsByTicker: Map<String, List<UUID>>,
    ): MarketDataBootstrapResult {
        if (assetsByTicker.isEmpty()) {
            return MarketDataBootstrapResult(emptySet(), emptySet(), emptySet())
        }

        val generation = cache.restGeneration()
        val quotes = getInitialQuotes(assetsByTicker.keys)
        val initialized = mutableSetOf<UUID>()
        val matched = mutableSetOf<UUID>()
        for (initial in quotes) {
            for (assetId in assetsByTicker[initial.quote.ticker].orEmpty()) {
                currentCoroutineContext().ensureActive()
                matched.add(assetId)
                if (cache.initialize(assetId, initial, generation)) initialized.add(assetId)
            }
        }
        val missing = assetsByTicker.values.flatten().toSet() - matched
        return MarketDataBootstrapResult(initialized, matched - initialized, missing)
    }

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

internal fun StockAsset.isSupported(): Boolean =
    marketCode in supportedStockMarkets && quoteCurrency == "USD"
