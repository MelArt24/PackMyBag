package com.am24.marketdata.quotes

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.MarketQuote
import java.math.RoundingMode

internal fun MarketPriceUpdate.toQuote(close: PreviousClose?): MarketQuote {
    val dayChangePct = close?.takeIf { it.isValidAt(quotedAt) }?.let {
        priceUsd.subtract(it.priceUsd).movePointRight(2).divide(it.priceUsd, 6, RoundingMode.HALF_UP)
    }
    return MarketQuote(ticker, priceUsd, quotedAt, dayChangePct,
        dayChangePct?.let { ChangeBasis.PREVIOUS_CLOSE }, source)
}
