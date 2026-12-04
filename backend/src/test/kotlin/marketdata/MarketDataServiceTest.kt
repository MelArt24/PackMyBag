package com.am24.marketdata

import com.am24.marketdata.persistence.StockAsset
import com.am24.marketdata.tiingo.TiingoException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.math.BigDecimal
import java.sql.SQLException
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MarketDataServiceTest {
    private val asset = StockAsset(UUID.randomUUID(), "AAPL", "NASDAQ", "USD")
    private val quote = MarketQuote(
        "aapl", BigDecimal("347.2300000001"), Instant.parse("2026-12-03T11:53:53.562765269Z"),
        null, null, MarketDataSource.TIINGO,
    )

    @Test
    fun storesQuoteUnderTheRequestedAssetId() = runBlocking {
        val service = MarketDataService(
            findActiveStock = { id ->
                assertEquals(asset.id, id)
                asset
            },
            getQuote = { ticker ->
                assertEquals(asset.ticker, ticker)
                quote
            },
            upsertQuote = { id, received ->
                assertEquals(asset.id, id)
                assertEquals(quote, received)
                true
            },
            listActiveStocks = { error("Unexpected catalog read") },
            getInitialQuotes = { error("Unexpected batch request") },
        )
        assertEquals(QuoteRefreshResult.STORED, service.refreshQuote(asset.id))
    }

    @Test
    fun rejectsMissingInactiveAndNonStockAssetsFilteredByTheRepository() = runBlocking {
        val service = service(findAsset = { null })
        assertEquals(QuoteRefreshResult.ASSET_UNAVAILABLE, service.refreshQuote(asset.id))
    }

    @Test
    fun rejectsStocksOutsideTheSupportedCatalog() = runBlocking {
        val service = service(findAsset = { asset.copy(marketCode = "LSE", quoteCurrency = "GBP") })
        assertEquals(QuoteRefreshResult.ASSET_UNAVAILABLE, service.refreshQuote(asset.id))
    }

    @Test
    fun rejectsInvalidAndMismatchedQuotes() = runBlocking {
        val invalidQuotes = listOf(
            quote.copy(ticker = "MSFT"),
            quote.copy(priceUsd = BigDecimal.ZERO),
            quote.copy(dayChangePct = BigDecimal.ONE),
        )
        for (invalidQuote in invalidQuotes) {
            val service = service(fetch = { invalidQuote })
            assertEquals(QuoteRefreshResult.INVALID_QUOTE, service.refreshQuote(asset.id))
        }
    }

    @Test
    fun reportsProviderFailuresWithoutWriting() = runBlocking {
        for (message in listOf("HTTP 429", "Request timed out", "Invalid quote response")) {
            val service = service(fetch = { throw TiingoException(message) })
            assertEquals(QuoteRefreshResult.PROVIDER_FAILURE, service.refreshQuote(asset.id))
        }
    }

    @Test
    fun reportsDatabaseReadAndWriteFailures() = runBlocking {
        val failedRead = service(findAsset = { throw SQLException("Lookup failed") })
        val failedWrite = service(fetch = { quote }, save = { _, _ -> throw SQLException("Write failed") })
        assertEquals(QuoteRefreshResult.DATABASE_FAILURE, failedRead.refreshQuote(asset.id))
        assertEquals(QuoteRefreshResult.DATABASE_FAILURE, failedWrite.refreshQuote(asset.id))
    }

    @Test
    fun reportsSkippedQuoteUpdate() = runBlocking {
        val service = service(fetch = { quote }, save = { _, _ -> false })
        assertEquals(QuoteRefreshResult.NOT_NEWER, service.refreshQuote(asset.id))
    }

    @Test
    fun propagatesCancellationWithoutWriting() {
        val service = service(fetch = { throw CancellationException() })
        assertFailsWith<CancellationException> { runBlocking { service.refreshQuote(asset.id) } }
    }

    private fun service(
        findAsset: (UUID) -> StockAsset? = { asset },
        fetch: suspend (String) -> MarketQuote = { error("Unexpected provider call") },
        save: (UUID, MarketQuote) -> Boolean = { _, _ -> error("Unexpected quote write") },
    ) = MarketDataService(
        findAsset, fetch, save,
        { error("Unexpected catalog read") },
        { error("Unexpected batch request") },
    )
}
