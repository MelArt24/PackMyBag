package com.am24.marketdata

import com.am24.marketdata.persistence.StockAsset

private val supportedStockMarkets = setOf("NASDAQ", "NYSE")

internal fun StockAsset.isSupported(): Boolean =
    marketCode in supportedStockMarkets && quoteCurrency == "USD"
