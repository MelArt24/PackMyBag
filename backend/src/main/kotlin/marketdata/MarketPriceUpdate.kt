package com.am24.marketdata

import java.math.BigDecimal
import java.time.Instant

data class MarketPriceUpdate(
    val ticker: String,
    val priceUsd: BigDecimal,
    val quotedAt: Instant,
    val source: MarketDataSource
)
