package com.am24.marketdata.stream

import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionStatus
import java.util.UUID

internal data class QuoteStreamAsset(val id: UUID, val ticker: String, val hasSupportedSession: Boolean)

internal fun readQuoteStreamStates(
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
