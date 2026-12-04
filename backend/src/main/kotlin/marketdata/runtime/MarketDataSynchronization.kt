package com.am24.marketdata.runtime

import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.StockQuoteBootstrap
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.normalizeTiingoTicker
import java.sql.SQLException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

internal class MarketDataSynchronization(
    private val bootstrap: StockQuoteBootstrap,
    private val cache: MarketQuoteCache,
    private val streamPrices: suspend (
        Collection<String>,
        (Boolean) -> Unit,
        suspend (MarketPriceUpdate) -> Unit,
    ) -> Unit,
    private val refreshInterval: Duration = 60.minutes,
    private val requestSpacing: Duration = 30.seconds,
) {
    suspend fun run() = coroutineScope {
        val assetsByTicker = loadAssets()
        if (assetsByTicker.isEmpty()) {
            logger.info("No supported active stocks found for market data synchronization")
            return@coroutineScope
        }

        // Startup, reconnect and periodic requests share a single REST worker.
        val refreshRequests = Channel<Unit>(Channel.CONFLATED)
        refreshRequests.trySend(Unit)
        launch {
            while (true) {
                delay(refreshInterval)
                refreshRequests.trySend(Unit)
            }
        }
        launch {
            try {
                streamPrices(assetsByTicker.keys, { connected ->
                    if (cache.setConnected(connected)) refreshRequests.trySend(Unit)
                }) { update ->
                    val ticker = normalizeTiingoTicker(update.ticker)
                    for (assetId in assetsByTicker[ticker].orEmpty()) {
                        cache.update(assetId, update.copy(ticker = ticker))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: TiingoException) {
                logger.warn(
                    "Tiingo WebSocket stopped. {}. Periodic REST synchronization remains active.",
                    failure.message,
                )
            } catch (failure: Exception) {
                logger.error("Market data stream failed ({})", failure.javaClass.simpleName)
            } finally {
                cache.setConnected(false)
            }
        }

        for (request in refreshRequests) {
            delay(synchronizeQuotes(assetsByTicker))
        }
    }

    private suspend fun synchronizeQuotes(assetsByTicker: Map<String, List<UUID>>): Duration {
        for (attempt in 1..3) {
            try {
                val result = bootstrap.bootstrap(cache, assetsByTicker)
                logger.info(
                    "Market data REST synchronization finished (updated={}, retained={}, absent from response={})",
                    result.initialized.size, result.retained.size, result.missing.size,
                )
                return requestSpacing
            } catch (failure: TiingoException) {
                // TiingoException messages are generated locally and omit provider payloads.
                logger.warn(
                    "Market data REST synchronization failed (attempt {}, retryable={}). {}.",
                    attempt, failure.retryable, failure.message,
                )
                val retryAfter = failure.retryAfter ?: Duration.ZERO
                if (!failure.retryable || attempt == 3) return maxOf(requestSpacing, retryAfter)
                delay(maxOf(2.seconds * attempt, retryAfter))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                logger.error("Market data REST synchronization failed ({})", failure.javaClass.simpleName)
                return requestSpacing
            }
        }
        return requestSpacing
    }

    private suspend fun loadAssets(): Map<String, List<UUID>> {
        var backoff = 1.seconds
        while (true) {
            try {
                return bootstrap.loadSupportedStocks()
            } catch (_: SQLException) {
                logger.warn("Could not load active stocks. Retrying in {}.", backoff)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(60.seconds)
            }
        }
    }

    private companion object {
        val logger = LoggerFactory.getLogger(MarketDataSynchronization::class.java)
    }
}
