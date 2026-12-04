package com.am24.marketdata.runtime

import com.am24.marketdata.MarketDataService
import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.marketQuoteCache
import com.am24.marketdata.stream.MarketQuoteBroadcaster
import com.am24.marketdata.stream.QuoteStreamAsset
import com.am24.marketdata.stream.QuoteStreamState
import com.am24.marketdata.stream.configureMarketQuoteWebSockets
import com.am24.marketdata.tiingo.TiingoClient
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.TiingoWebSocketClient
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopPreparing
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.log
import io.ktor.util.AttributeKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.sql.SQLException
import javax.sql.DataSource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val marketDataLifecycle = AttributeKey<Unit>("MarketDataLifecycle")
private val quoteStreamLifecycle = AttributeKey<MarketQuoteBroadcaster>("MarketQuoteStreamLifecycle")

internal fun Application.configureMarketQuoteStream(dataSource: DataSource): MarketQuoteBroadcaster {
    val repository = MarketDataRepository(dataSource)
    return installMarketQuoteStream {
        val assets = loadQuoteStreamAssets(repository)
        val cache = marketQuoteCache
        val tradingSession = TradingSessionPolicy()
        val readStates = { MarketDataService.currentQuoteStates(cache, assets, tradingSession) }
        readStates
    }
}

internal fun Application.installMarketQuoteStream(
    initialize: suspend () -> (() -> List<QuoteStreamState>),
): MarketQuoteBroadcaster = attributes.computeIfAbsent(quoteStreamLifecycle) {
    val interval = environment.config.propertyOrNull("marketData.broadcastIntervalMillis")
        ?.getString()?.toLongOrNull()?.takeIf { it > 0 } ?: 1_000L
    val broadcaster = MarketQuoteBroadcaster(interval.milliseconds)
    val lock = Any()
    var job: Job? = null
    var stopping = false
    fun stop() = synchronized(lock) {
        stopping = true
        broadcaster.stop()
        job?.cancel()
    }
    // Register before Ktor's WebSocket shutdown handler.
    monitor.subscribe(ApplicationStopPreparing) { stop() }
    monitor.subscribe(ApplicationStopping) { stop() }
    configureMarketQuoteWebSockets()
    monitor.subscribe(ApplicationStarted) {
        synchronized(lock) {
            if (!stopping && job == null) {
                job = launch(Dispatchers.IO) {
                    try {
                        broadcaster.run(initialize())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        log.error("Market quote broadcaster stopped ({})", failure.javaClass.simpleName)
                    } finally {
                        broadcaster.stop()
                    }
                }
            }
        }
    }
    broadcaster
}

private suspend fun Application.loadQuoteStreamAssets(repository: MarketDataRepository): List<QuoteStreamAsset> {
    var backoff = 1.seconds
    while (true) {
        try {
            return repository.listActiveQuoteAssets()
        } catch (_: SQLException) {
            log.warn("Could not load the quote stream catalog. Retrying in {}.", backoff)
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(60.seconds)
        }
    }
}

internal fun Application.configureMarketData(dataSource: DataSource) {
    val configured = environment.config.propertyOrNull("marketData.refreshIntervalMinutes")?.getString()
    val minutes = configured?.toIntOrNull()?.takeIf { it > 0 } ?: 60
    if (configured != null && configured.toIntOrNull()?.let { it > 0 } != true) {
        log.warn("Invalid market data refresh interval. Using 60 minutes.")
    }

    installMarketDataSynchronization {
        try {
            TiingoClient().use { rest ->
                val service = MarketDataService(MarketDataRepository(dataSource), rest)
                MarketDataSynchronization(
                    service, marketQuoteCache, TiingoWebSocketClient()::streamPrices, minutes.minutes,
                ).run()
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
