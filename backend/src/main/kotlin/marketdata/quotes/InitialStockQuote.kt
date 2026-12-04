package com.am24.marketdata.quotes

import com.am24.marketdata.MarketQuote

internal data class InitialStockQuote(
    val quote: MarketQuote,
    val previousClose: PreviousClose?
)
