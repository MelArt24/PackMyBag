package com.am24.marketdata

import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.quotes.InitialStockQuote
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.normalizeTiingoTicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID

internal data class MarketDataBootstrapResult(
    val initialized: Set<UUID>,
    val retained: Set<UUID>,
    val missing: Set<UUID>,
)

internal class StockQuoteBootstrap(
    private val listActiveStocks: () -> List<StockAsset>,
    private val getInitialQuotes: suspend (Collection<String>) -> List<InitialStockQuote>,
) {
    constructor(repository: MarketDataRepository, client: TiingoClient) :
        this(repository::listActiveStocks, client::getInitialQuotes)

    suspend fun loadSupportedStocks(): Map<String, List<UUID>> =
        withContext(Dispatchers.IO) { listActiveStocks() }
            .filter { it.isSupported() }
            .groupBy({ normalizeTiingoTicker(it.ticker) }, StockAsset::id)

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
}
