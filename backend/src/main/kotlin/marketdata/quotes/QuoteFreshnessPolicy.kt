package com.am24.marketdata.quotes

import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.MarketQuote
import java.time.Clock
import java.time.Duration
import java.time.Instant

internal enum class QuoteStatus { FRESH, STALE, UNAVAILABLE }

internal data class CachedMarketQuote(
    val quote: MarketQuote?,
    val status: QuoteStatus
) {
    val isTradingEligible: Boolean get() = status == QuoteStatus.FRESH
}

internal class QuoteFreshnessPolicy(
    private val maxAge: Duration = Duration.ofSeconds(120),
    private val clock: Clock = Clock.systemUTC(),
) {
    init {
        require(maxAge > Duration.ZERO) { "Maximum quote age must be positive" }
    }

    fun isValid(price: MarketPriceUpdate): Boolean =
        price.priceUsd.signum() > 0 && price.quotedAt <= clock.instant()

    fun evaluate(
        quote: MarketQuote?,
        confirmedOnHealthyConnection: Boolean,
        now: Instant = clock.instant(),
    ): CachedMarketQuote {
        if (quote == null || quote.priceUsd.signum() <= 0 || quote.quotedAt > now) {
            return CachedMarketQuote(null, QuoteStatus.UNAVAILABLE)
        }
        val status = if (confirmedOnHealthyConnection && Duration.between(quote.quotedAt, now) <= maxAge) {
            QuoteStatus.FRESH
        } else {
            QuoteStatus.STALE
        }
        return CachedMarketQuote(quote, status)
    }
}
