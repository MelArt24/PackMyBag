package com.am24.marketdata.quotes

import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.MarketQuote
import io.ktor.server.application.Application
import io.ktor.util.AttributeKey
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

private val marketQuoteCacheKey = AttributeKey<MarketQuoteCache>("MarketQuoteCache")

/** The shared cache for this application instance. */
internal val Application.marketQuoteCache: MarketQuoteCache
    get() = attributes.computeIfAbsent(marketQuoteCacheKey) {
        val seconds = environment.config.propertyOrNull("marketData.maxQuoteAgeSeconds")
            ?.getString()?.toLongOrNull()?.takeIf { it > 0 } ?: 120L
        MarketQuoteCache(QuoteFreshnessPolicy(Duration.ofSeconds(seconds)))
    }

internal class MarketQuoteCache(private val freshness: QuoteFreshnessPolicy = QuoteFreshnessPolicy()) {
    private val quotes = mutableMapOf<UUID, Entry>()
    private var connected = false
    private var generation = 0L

    private data class ObservedClose(val close: PreviousClose, val quotedAt: Instant)
    private data class Entry(
        val price: MarketPriceUpdate,
        val observedClose: ObservedClose?,
        val confirmedGeneration: Long?,
    )

    /** Returns true when a confirmed subscription follows a disconnection. */
    @Synchronized
    fun setConnected(connected: Boolean): Boolean {
        val recovered = connected && !this.connected && generation != 0L
        if (this.connected && !connected) generation++
        this.connected = connected
        return recovered
    }

    // Startup REST can run alongside the first subscription. Later requests
    // must start on a confirmed connection to restore freshness.
    @Synchronized
    fun restGeneration(): Long? = generation.takeIf { connected || it == 0L }

    @Synchronized
    fun initialize(assetId: UUID, initial: InitialStockQuote, restGeneration: Long? = null): Boolean {
        val quote = initial.quote
        val price = MarketPriceUpdate(quote.ticker, quote.priceUsd, quote.quotedAt, quote.source)
        val close = initial.previousClose?.takeIf { it.isValidAt(quote.quotedAt) }
            ?.let { ObservedClose(it, quote.quotedAt) }
        return merge(assetId, price, close, restGeneration?.takeIf { it == generation })
    }

    @Synchronized
    fun previousClose(assetId: UUID): PreviousClose? = quotes[assetId]?.observedClose?.close

    /** Returns true when the update is inserted or replaces a strictly older quote. */
    @Synchronized
    fun update(assetId: UUID, update: MarketPriceUpdate): Boolean =
        merge(assetId, update, null, generation.takeIf { connected })

    private fun merge(assetId: UUID, price: MarketPriceUpdate, close: ObservedClose?, confirmation: Long?): Boolean {
        if (!freshness.isValid(price)) return false
        val current = quotes[assetId]
        val accepted = current == null || price.quotedAt > current.price.quotedAt
        val existingClose = current?.observedClose
        val newestClose = if (close != null && (existingClose == null ||
                close.close.date > existingClose.close.date ||
                (close.close.date == existingClose.close.date && close.quotedAt > existingClose.quotedAt))
        ) close else existingClose
        if (current == null || accepted) {
            quotes[assetId] = Entry(price, newestClose, confirmation)
        } else {
            val confirmsCurrent = confirmation != null && price.quotedAt == current.price.quotedAt &&
                price.priceUsd.compareTo(current.price.priceUsd) == 0
            quotes[assetId] = Entry(
                current.price,
                newestClose,
                if (confirmsCurrent) confirmation else current.confirmedGeneration,
            )
        }
        return accepted
    }

    @Synchronized
    fun get(assetId: UUID): MarketPriceUpdate? = quotes[assetId]?.price

    @Synchronized
    fun getQuote(assetId: UUID): MarketQuote? = quotes[assetId]?.let { entry ->
        entry.price.toQuote(entry.observedClose?.close)
    }

    @Synchronized
    fun currentQuote(assetId: UUID): CachedMarketQuote =
        freshness.evaluate(getQuote(assetId), connected && quotes[assetId]?.confirmedGeneration == generation)

    @Synchronized
    fun currentQuote(assetId: UUID, at: Instant): CachedMarketQuote =
        freshness.evaluate(getQuote(assetId), connected && quotes[assetId]?.confirmedGeneration == generation, at)

    /** Captures the evaluation time and requested quote states under one lock. */
    @Synchronized
    fun currentQuotes(assetIds: Collection<UUID>, clock: Clock): Pair<Instant, Map<UUID, CachedMarketQuote>> {
        val at = clock.instant()
        return at to assetIds.associateWith { currentQuote(it, at) }
    }

    /** Returns a detached copy. */
    @Synchronized
    fun snapshot(): Map<UUID, MarketPriceUpdate> = quotes.mapValues { it.value.price }
}
