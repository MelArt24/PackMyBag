package com.am24.marketdata.cli

import com.am24.database.createDataSource
import com.am24.marketdata.StockQuoteBootstrap
import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.quotes.MarketQuoteCache
import com.am24.marketdata.tiingo.TiingoClient
import kotlinx.coroutines.runBlocking

fun main() {
    TiingoClient().use { client ->
        createDataSource(
            requiredEnvironmentVariable("DB_JDBC_URL"),
            requiredEnvironmentVariable("DB_USERNAME"),
            requiredEnvironmentVariable("DB_PASSWORD"),
        ).use { pool ->
            val cache = MarketQuoteCache()
            val result = runBlocking {
                StockQuoteBootstrap(MarketDataRepository(pool), client).bootstrap(cache)
            }
            println("Initialized: ${result.initialized.size}, retained: ${result.retained.size}, missing: ${result.missing.size}")
            for (assetId in result.initialized) {
                println("$assetId ${cache.get(assetId)} previousClose=${cache.previousClose(assetId)}")
            }
            if (result.missing.isNotEmpty()) println("Missing assets: ${result.missing.joinToString()}")
        }
    }
}
