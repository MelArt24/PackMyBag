package com.am24.packmybag.market

import com.am24.packmybag.R
import com.am24.packmybag.data.market.decodeAsset
import com.am24.packmybag.data.market.decodeAssetList
import com.am24.packmybag.domain.AssetCatalogException
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.domain.MarketQuote
import com.am24.packmybag.domain.MarketQuotesState
import com.am24.packmybag.domain.QuoteConnectionStatus
import com.am24.packmybag.domain.QuoteSource
import com.am24.packmybag.domain.QuoteStatus
import com.am24.packmybag.domain.QuoteSyncStatus
import com.am24.packmybag.domain.TradingSessionStatus
import com.am24.packmybag.presentation.AssetCatalogViewModel
import com.am24.packmybag.presentation.AssetDetailsViewModel
import com.am24.packmybag.presentation.AssetListState
import com.am24.packmybag.presentation.AssetLoad
import com.am24.packmybag.presentation.quoteLabel
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetCatalogIntegrationTest {
    private val id = UUID.fromString("b69b101c-c53c-459d-89a6-eea3ce97a7de")
    private val otherId = UUID.fromString("abbec01d-457a-4534-9cad-d08405dd5663")
    private val asset = CatalogAsset(
        id, "STOCK", "AAPL", "Apple Inc.", "NASDAQ", "USD", "share", BigDecimal("0.000000000001")
    )
    private val assetJson = """
        {"id":"$id","typeCode":"STOCK","ticker":"AAPL","name":"Apple Inc.",
         "marketCode":"NASDAQ","quoteCurrency":"USD","unit":"share","quantityStep":"0.000000000001"}
    """.trimIndent()

    @Test
    fun mapsMetadataAndPreservesExactDecimalStep() {
        assertEquals(asset, decodeAsset(assetJson))
        assertEquals(listOf(asset), decodeAssetList("[$assetJson]"))
        val precise = "1234567890123456.123456789012"
        assertEquals(BigDecimal(precise), decodeAsset(assetJson.replace("0.000000000001", precise)).quantityStep)
        assertThrows(AssetCatalogException::class.java) {
            decodeAsset(assetJson.replace("0.000000000001", "1e-12"))
        }
    }

    @Test
    fun combinesByUuidAndUpdatesPricesWithoutReloadingCatalog() = scenario {
        val secondListing = asset.copy(id = otherId, marketCode = "NYSE")
        val repository = FakeCatalog(list = { listOf(asset, secondListing) })
        val session = MutableStateFlow<String?>("session")
        val quotes = MutableStateFlow(market(quote()))
        val model = AssetCatalogViewModel("session", session, "STOCK", "", repository, quotes, this)

        val initial = (model.state.first { it.assets is AssetLoad.Ready }.assets as AssetLoad.Ready).value
        assertEquals(BigDecimal("123.45"), initial[0].quote?.priceUsd)
        assertNull(initial[1].quote)
        assertEquals(R.string.asset_quote_unavailable, initial[1].quoteLabel)

        quotes.value = market(quote().copy(priceUsd = BigDecimal("130.01")))
        val updated = model.state.first {
            (it.assets as? AssetLoad.Ready)?.value?.first()?.quote?.priceUsd == BigDecimal("130.01")
        }
        assertEquals(2, (updated.assets as AssetLoad.Ready).value.size)
        assertEquals(listOf("session" to "STOCK"), repository.listRequests)

        quotes.value = quotes.value.copy(
            connection = QuoteConnectionStatus.RETRYING,
            synchronization = QuoteSyncStatus.UNSYNCHRONIZED,
        )
        val offline = model.state.first { !it.synchronized && it.assets is AssetLoad.Ready }
        val offlineRows = (offline.assets as AssetLoad.Ready).value
        assertEquals(BigDecimal("130.01"), offlineRows.first().quote?.priceUsd)
        assertEquals(R.string.asset_quote_stale, offlineRows.first().quoteLabel)
        assertFalse(offlineRows.first().canTrade)
        assertEquals(1, repository.listRequests.size)
    }

    @Test
    fun loadsCategoryAndSearchesTickerOrNameLocally() = scenario {
        val second = asset.copy(id = otherId, ticker = "MSFT", name = "Microsoft Corp.")
        val repository = FakeCatalog(list = { listOf(asset, second) })
        val model = AssetCatalogViewModel(
            "session", MutableStateFlow("session"), "STOCK", " aAp ", repository, MutableStateFlow(market()), this
        )

        fun assetIds(state: AssetListState): List<UUID>? =
            (state.assets as? AssetLoad.Ready)?.value?.map { it.asset.id }

        model.state.first { assetIds(it) == listOf(id) }
        model.updateSearch("miCro")
        model.state.first { assetIds(it) == listOf(otherId) }
        model.updateSearch("no match")
        model.state.first { assetIds(it) == emptyList<UUID>() }
        model.updateSearch("   ")
        model.state.first { assetIds(it) == listOf(id, otherId) }
        assertEquals(listOf("session" to "STOCK"), repository.listRequests)
    }

    @Test
    fun exposesLoadingAndErrorAndCanRetryThenClearsOnLogout() = scenario {
        val responses = Channel<Result<List<CatalogAsset>>>()
        val repository = FakeCatalog(list = { responses.receive().getOrThrow() })
        val session = MutableStateFlow<String?>("session")
        val model = AssetCatalogViewModel("session", session, "ETF", "", repository, MutableStateFlow(market()), this)
        assertEquals(AssetLoad.Loading, model.state.value.assets)
        responses.send(Result.failure(AssetCatalogException(AssetCatalogProblem.Connection)))
        model.state.first { it.assets == AssetLoad.Failed(AssetCatalogProblem.Connection) }

        model.retry()
        model.state.first { it.assets == AssetLoad.Loading }
        responses.send(Result.success(listOf(asset)))
        model.state.first { it.assets is AssetLoad.Ready }
        assertEquals(listOf("session" to "ETF", "session" to "ETF"), repository.listRequests)

        session.value = null
        model.state.first { it.assets == AssetLoad.Failed(AssetCatalogProblem.SessionExpired) }
        assertEquals(2, repository.listRequests.size)
    }

    @Test
    fun detailsDisallowTradingWhenClosedStaleUnavailableOrDisconnected() = scenario {
        val repository = FakeCatalog(find = { asset.takeIf { value -> value.id == it } })
        val quotes = MutableStateFlow(market(quote()))
        val model = AssetDetailsViewModel("session", MutableStateFlow("session"), id, repository, quotes, this)

        val open = (model.state.first { it is AssetLoad.Ready } as AssetLoad.Ready).value!!
        assertTrue(open.canTrade)
        assertEquals(R.string.asset_quote_fresh, open.quoteLabel)

        val closed = quote().copy(tradingSessionStatus = TradingSessionStatus.CLOSED, isTradable = false)
        val stale = quote().copy(quoteStatus = QuoteStatus.STALE, isTradable = false)
        val unavailable = quote().copy(quoteStatus = QuoteStatus.UNAVAILABLE, priceUsd = null, source = null, isTradable = false)
        for (state in listOf(
            market(closed), market(stale), market(unavailable), market(),
            market(quote()).copy(synchronization = QuoteSyncStatus.AWAITING_SNAPSHOT),
        )) {
            quotes.value = state
            val row = (model.state.first {
                val value = (it as? AssetLoad.Ready)?.value
                value != null && value.quote == state.quotes[id.toString()] && !value.canTrade
            } as AssetLoad.Ready).value!!
            assertFalse(row.canTrade)
        }
        assertEquals(listOf(id), repository.detailRequests)
    }

    @Test
    fun distinguishesMissingAssetFromMissingQuote() = scenario {
        val model = AssetDetailsViewModel(
            "session", MutableStateFlow("session"), id, FakeCatalog(), MutableStateFlow(market(quote())), this
        )
        assertEquals(AssetLoad.Ready(null), model.state.first { it is AssetLoad.Ready })
    }

    private fun quote() = MarketQuote(
        id.toString(), "AAPL", BigDecimal("123.45"), "2026-12-04T16:00:00Z",
        null, null, QuoteSource.TIINGO, QuoteStatus.FRESH, TradingSessionStatus.OPEN, true,
    )

    private fun market(vararg quotes: MarketQuote) = MarketQuotesState(
        quotes.associateBy { it.assetId }, QuoteConnectionStatus.CONNECTED, QuoteSyncStatus.SYNCHRONIZED,
    )

    private fun scenario(test: suspend CoroutineScope.() -> Unit) {
        runBlocking {
            withTimeout(5_000) {
                val job = Job(coroutineContext[Job])
                try {
                    CoroutineScope(coroutineContext + job).test()
                } finally {
                    job.cancelAndJoin()
                }
            }
        }
    }

    private class FakeCatalog(
        private val list: suspend () -> List<CatalogAsset> = { emptyList() },
        private val find: (UUID) -> CatalogAsset? = { null },
    ) : AssetCatalogRepository {
        val listRequests = mutableListOf<Pair<String, String?>>()
        val detailRequests = mutableListOf<UUID>()

        override suspend fun list(sessionId: String, type: String?, search: String?): List<CatalogAsset> {
            assertNull(search)
            listRequests += sessionId to type
            return list()
        }

        override suspend fun find(sessionId: String, id: UUID): CatalogAsset? {
            assertEquals("session", sessionId)
            detailRequests += id
            return find(id)
        }
    }
}
