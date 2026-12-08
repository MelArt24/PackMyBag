package com.am24.marketdata.runtime

import com.am24.assets.AssetCatalogRepository
import com.am24.marketdata.StockQuoteBootstrap
import com.am24.marketdata.history.HistoricalPriceService
import com.am24.marketdata.liquidity.StockLiquidityRefresh
import com.am24.marketdata.liquidity.stockLiquidityCache
import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.quotes.marketQuoteCache
import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.TiingoWebSocketClient
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.log
import io.ktor.util.AttributeKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.sql.DataSource
import kotlin.time.Duration.Companion.minutes

private val marketDataLifecycle = AttributeKey<Unit>("MarketDataLifecycle")
internal val historicalPriceServiceKey = AttributeKey<HistoricalPriceService>("HistoricalPriceService")

internal fun Application.configureMarketData(dataSource: DataSource) {
    val configured = environment.config.propertyOrNull("marketData.refreshIntervalMinutes")?.getString()
    val minutes = configured?.toIntOrNull()?.takeIf { it > 0 } ?: 60
    if (configured != null && configured.toIntOrNull()?.let { it > 0 } != true) {
        log.warn("Invalid market data refresh interval. Using 60 minutes.")
    }

    installMarketDataSynchronization {
        val client = try {
            TiingoClient()
        } catch (_: TiingoException) {
            log.warn("Market data synchronization could not start. Check TIINGO_API_TOKEN.")
            null
        }
        client.use { rest ->
            val repository = MarketDataRepository(dataSource)
            val catalog = AssetCatalogRepository(dataSource)
            val lookupJob = SupervisorJob(currentCoroutineContext()[Job])
            val lookupScope = CoroutineScope(lookupJob + Dispatchers.IO)
            val lookupPermits = Semaphore(10)
            val history = HistoricalPriceService(
                findActiveAsset = { id ->
                    // JDBC may finish after a request deadline. Keep that work bounded and lifecycle-owned.
                    val lookup = lookupScope.async { lookupPermits.withPermit { catalog.findActive(id) } }
                    try {
                        lookup.await()
                    } finally {
                        lookup.cancel()
                    }
                },
                fetchPrices = { ticker, interval, window ->
                    if (rest == null) throw TiingoException("Tiingo is not configured")
                    rest.getHistoricalPrices(ticker, interval, window)
                },
            )
            attributes.put(historicalPriceServiceKey, history)
            try {
                if (rest == null) awaitCancellation()
                coroutineScope {
                    launch {
                        StockLiquidityRefresh(
                            repository::listLiquidityStocks, rest::getDailyVolumes, stockLiquidityCache,
                        ).run()
                    }
                    MarketDataSynchronization(
                        StockQuoteBootstrap(repository, rest), marketQuoteCache, TiingoWebSocketClient()::streamPrices, minutes.minutes,
                    ).run()
                }
            } finally {
                attributes.remove(historicalPriceServiceKey)
                lookupJob.cancel()
            }
        }
    }
}

internal fun Application.installMarketDataSynchronization(synchronize: suspend () -> Unit) {
    attributes.computeIfAbsent(marketDataLifecycle) {
        val lock = Any()
        var job: Job? = null
        var stopping = false
        monitor.subscribe(ApplicationStarted) {
            synchronized(lock) {
                if (!stopping && job == null) {
                    job = launch(Dispatchers.IO) {
                        try {
                            synchronize()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            log.error("Market data synchronization stopped ({})", failure.javaClass.simpleName)
                        }
                    }
                }
            }
        }
        monitor.subscribe(ApplicationStopping) {
            synchronized(lock) {
                stopping = true
                job?.cancel()
            }
        }
    }
}
