package com.am24.marketdata.runtime

import com.am24.marketdata.StockQuoteBootstrap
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import javax.sql.DataSource
import kotlin.time.Duration.Companion.minutes

private val marketDataLifecycle = AttributeKey<Unit>("MarketDataLifecycle")

internal fun Application.configureMarketData(dataSource: DataSource) {
    val configured = environment.config.propertyOrNull("marketData.refreshIntervalMinutes")?.getString()
    val minutes = configured?.toIntOrNull()?.takeIf { it > 0 } ?: 60
    if (configured != null && configured.toIntOrNull()?.let { it > 0 } != true) {
        log.warn("Invalid market data refresh interval. Using 60 minutes.")
    }

    installMarketDataSynchronization {
        try {
            TiingoClient().use { rest ->
                val repository = MarketDataRepository(dataSource)
                val bootstrap = StockQuoteBootstrap(repository, rest)
                coroutineScope {
                    launch {
                        StockLiquidityRefresh(
                            repository::listLiquidityStocks, rest::getDailyVolumes, stockLiquidityCache,
                        ).run()
                    }
                    MarketDataSynchronization(
                        bootstrap, marketQuoteCache, TiingoWebSocketClient()::streamPrices, minutes.minutes,
                    ).run()
                }
            }
        } catch (_: TiingoException) {
            log.warn("Market data synchronization could not start. Check TIINGO_API_TOKEN.")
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
