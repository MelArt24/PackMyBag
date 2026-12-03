package com.am24.marketdata

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    TiingoWebSocketClient().priceUpdates(listOf("AAPL", "MSFT", "NVDA")).collect { update ->
        println("${update.quotedAt} ${update.ticker} USD ${update.priceUsd}")
    }
}
