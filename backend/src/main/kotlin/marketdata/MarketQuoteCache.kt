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
    private val quotes = ConcurrentHashMap<UUID, Entry>()

    private data class ObservedClose(val close: PreviousClose, val quotedAt: Instant)
    private data class Entry(val price: MarketPriceUpdate, val observedClose: ObservedClose?)

    fun initialize(assetId: UUID, initial: InitialStockQuote): Boolean {
        val quote = initial.quote
        val price = MarketPriceUpdate(quote.ticker, quote.priceUsd, quote.quotedAt, quote.source)
        val close = initial.previousClose?.takeIf { it.isValidAt(quote.quotedAt) }
            ?.let { ObservedClose(it, quote.quotedAt) }
        return merge(assetId, price, close)
    }

    fun previousClose(assetId: UUID): PreviousClose? = quotes[assetId]?.observedClose?.close

    /** Returns true when the update is inserted or replaces a strictly older quote. */
    fun update(assetId: UUID, update: MarketPriceUpdate): Boolean = merge(assetId, update, null)

    private fun merge(assetId: UUID, price: MarketPriceUpdate, close: ObservedClose?): Boolean {
        if (price.priceUsd.signum() <= 0) return false
        var accepted = false
        quotes.compute(assetId) { _, current ->
            accepted = current == null || price.quotedAt > current.price.quotedAt
            val existingClose = current?.observedClose
            val newestClose = if (close != null && (existingClose == null ||
                    close.close.date > existingClose.close.date ||
                    (close.close.date == existingClose.close.date && close.quotedAt > existingClose.quotedAt))
            ) close else existingClose
            Entry(if (accepted) price else checkNotNull(current).price, newestClose)
        }
        return accepted
    }

    fun get(assetId: UUID): MarketPriceUpdate? = quotes[assetId]?.price

    fun getQuote(assetId: UUID): MarketQuote? = quotes[assetId]?.let { entry ->
        entry.price.toQuote(entry.observedClose?.close)
    }

    /** Returns a detached copy. Concurrent writes may appear at different times across assets. */
    fun snapshot(): Map<UUID, MarketPriceUpdate> = quotes.mapValues { it.value.price }
}
