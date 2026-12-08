package com.am24.marketdata

import com.am24.marketdata.persistence.StockAsset

private val supportedStockMarkets = setOf("NASDAQ", "NYSE")

internal fun StockAsset.isSupported(): Boolean =
    isSupportedStockMarket(marketCode, quoteCurrency)

internal fun isSupportedStockMarket(marketCode: String, quoteCurrency: String): Boolean =
    marketCode in supportedStockMarkets && quoteCurrency == "USD"
