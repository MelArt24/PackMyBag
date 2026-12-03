package com.am24.marketdata

import kotlinx.coroutines.runBlocking

fun main() {
    runBlocking {
        TiingoClient().use { client ->
            println(client.getQuote("AAPL"))
        }
    }
}
