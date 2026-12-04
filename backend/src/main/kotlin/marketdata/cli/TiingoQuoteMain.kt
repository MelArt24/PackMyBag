package com.am24.marketdata.cli

import com.am24.marketdata.tiingo.TiingoClient
import kotlinx.coroutines.runBlocking

fun main() {
    runBlocking {
        TiingoClient().use { client ->
            println(client.getQuote("AAPL"))
        }
    }
}
