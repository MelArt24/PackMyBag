package com.am24.marketdata

import io.ktor.server.application.Application
import io.ktor.util.AttributeKey
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val marketQuoteCacheKey = AttributeKey<MarketQuoteCache>("MarketQuoteCache")

/** The shared cache for this application instance. */
internal val Application.marketQuoteCache: MarketQuoteCache
    get() = attributes.computeIfAbsent(marketQuoteCacheKey) { MarketQuoteCache() }

internal class MarketQuoteCache {
    private val quotes = ConcurrentHashMap<UUID, MarketPriceUpdate>()
    private val previousCloses = ConcurrentHashMap<UUID, ObservedClose>()

    private data class ObservedClose(val close: PreviousClose, val quotedAt: Instant)

    fun initialize(assetId: UUID, initial: InitialStockQuote): Boolean {
        val quote = initial.quote
        initial.previousClose?.let { close ->
            previousCloses.compute(assetId) { _, current ->
                if (current == null || close.date > current.close.date ||
                    (close.date == current.close.date && quote.quotedAt > current.quotedAt)
                ) ObservedClose(close, quote.quotedAt) else current
            }
        }
        return update(assetId, MarketPriceUpdate(quote.ticker, quote.priceUsd, quote.quotedAt, quote.source))
    }

    fun previousClose(assetId: UUID): PreviousClose? = previousCloses[assetId]?.close

    /** Returns true when the update is inserted or replaces a strictly older quote. */
    fun update(assetId: UUID, update: MarketPriceUpdate): Boolean {
        var accepted = false
        quotes.compute(assetId) { _, current ->
            if (current == null || update.quotedAt.isAfter(current.quotedAt)) {
                accepted = true
                update
            } else {
                current
            }
        }
        return accepted
    }

    fun get(assetId: UUID): MarketPriceUpdate? = quotes[assetId]

    /** Returns a detached copy. Concurrent writes may appear at different times across assets. */
    fun snapshot(): Map<UUID, MarketPriceUpdate> = HashMap(quotes)
}
