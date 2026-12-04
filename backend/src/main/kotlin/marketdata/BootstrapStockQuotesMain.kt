package com.am24.marketdata

import com.am24.database.createDataSource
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
                MarketDataService(MarketDataRepository(pool), client).bootstrap(cache)
            }
            println("Initialized: ${result.initialized.size}, retained: ${result.retained.size}, missing: ${result.missing.size}")
            for (assetId in result.initialized) {
                println("$assetId ${cache.get(assetId)} previousClose=${cache.previousClose(assetId)}")
            }
            if (result.missing.isNotEmpty()) println("Missing assets: ${result.missing.joinToString()}")
        }
    }
}
