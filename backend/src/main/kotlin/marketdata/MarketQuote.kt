package com.am24.marketdata

import java.math.BigDecimal
import java.time.Instant

data class MarketQuote(
    val ticker: String,
    val priceUsd: BigDecimal,
    val quotedAt: Instant,
    val dayChangePct: BigDecimal?,
    val changeBasis: ChangeBasis?,
    val source: MarketDataSource
)

enum class ChangeBasis {
    PREVIOUS_CLOSE,
    ROLLING_24H
}

enum class MarketDataSource {
    TIINGO
}
