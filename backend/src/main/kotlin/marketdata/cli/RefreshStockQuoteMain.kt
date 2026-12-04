package com.am24.marketdata.cli

import com.am24.database.createDataSource
import com.am24.marketdata.QuoteRefreshResult
import com.am24.marketdata.StockQuoteRefresh
import com.am24.marketdata.persistence.MarketDataRepository
import com.am24.marketdata.tiingo.TiingoClient
import com.zaxxer.hikari.pool.HikariPool
import java.util.UUID
import kotlinx.coroutines.runBlocking

fun main(args: Array<String>) {
    require(args.size == 1) { "Pass one stock asset UUID" }
    val assetId = UUID.fromString(args.single())
    val jdbcUrl = requiredEnvironmentVariable("DB_JDBC_URL")
    val username = requiredEnvironmentVariable("DB_USERNAME")
    val password = requiredEnvironmentVariable("DB_PASSWORD")

    TiingoClient().use { client ->
        val pool = try {
            createDataSource(jdbcUrl, username, password)
        } catch (_: HikariPool.PoolInitializationException) {
            error("Could not initialize the database pool")
        }
        pool.use {
            val service = StockQuoteRefresh(MarketDataRepository(it), client)
            val result = runBlocking { service.refreshQuote(assetId) }
            when (result) {
                QuoteRefreshResult.STORED, QuoteRefreshResult.NOT_NEWER -> println(result)
                else -> error("Quote refresh failed: $result")
            }
        }
    }
}

internal fun requiredEnvironmentVariable(name: String): String =
    System.getenv(name)?.takeIf { it.isNotBlank() } ?: error("$name is missing")
