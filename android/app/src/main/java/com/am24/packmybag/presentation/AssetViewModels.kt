package com.am24.packmybag.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.am24.packmybag.domain.AssetCatalogException
import com.am24.packmybag.domain.AssetCatalogProblem
import com.am24.packmybag.domain.AssetCatalogRepository
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.domain.MarketQuote
import com.am24.packmybag.domain.MarketQuotesState
import com.am24.packmybag.domain.QuoteConnectionStatus
import com.am24.packmybag.domain.QuoteStatus
import com.am24.packmybag.domain.QuoteSyncStatus
import com.am24.packmybag.domain.TradingSessionStatus
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal sealed interface AssetLoad<out T> {
    data object Loading : AssetLoad<Nothing>
    data class Ready<T>(val value: T) : AssetLoad<T>
    data class Failed(val problem: AssetCatalogProblem) : AssetLoad<Nothing>
}

internal data class QuotedAsset(
    val asset: CatalogAsset,
    val quote: MarketQuote?,
    val synchronized: Boolean,
) {
    val canTrade: Boolean
        get() = synchronized && quote?.isTradable == true && quote.priceUsd?.signum() == 1 &&
            quote.quoteStatus == QuoteStatus.FRESH && quote.tradingSessionStatus == TradingSessionStatus.OPEN
}

internal data class AssetListState(
    val assets: AssetLoad<List<QuotedAsset>> = AssetLoad.Loading,
    val synchronized: Boolean = false,
)

internal class AssetCatalogViewModel(
    sessionId: String,
    session: StateFlow<String?>,
    type: String,
    initialSearch: String,
    repository: AssetCatalogRepository,
    quotes: StateFlow<MarketQuotesState>,
    scope: CoroutineScope? = null,
) : ViewModel() {
    private val retries = MutableStateFlow(0)
    private val query = MutableStateFlow(initialSearch)
    val search = query.asStateFlow()

    val state = combine(loadAssetData(retries, session, sessionId) { repository.list(sessionId, type) }, query, quotes) { loaded, search, market ->
        val rows = loaded.mapReady { assets ->
            val term = search.trim()
            assets.filter { it.ticker.contains(term, ignoreCase = true) || it.name.contains(term, ignoreCase = true) }
                .map { market.withAsset(it) }
        }
        AssetListState(rows, market.isSynchronized)
    }.stateIn(scope ?: viewModelScope, SharingStarted.Eagerly, AssetListState())

    fun updateSearch(value: String) {
        query.value = value
    }

    fun retry() = retries.update { it + 1 }
}

internal class AssetDetailsViewModel(
    sessionId: String,
    session: StateFlow<String?>,
    id: UUID,
    repository: AssetCatalogRepository,
    quotes: StateFlow<MarketQuotesState>,
    scope: CoroutineScope? = null,
) : ViewModel() {
    private val retries = MutableStateFlow(0)

    val state: StateFlow<AssetLoad<QuotedAsset?>> =
        combine(loadAssetData(retries, session, sessionId) { repository.find(sessionId, id) }, quotes) { loaded, market ->
            loaded.mapReady { asset -> asset?.let { market.withAsset(it) } }
        }.stateIn(scope ?: viewModelScope, SharingStarted.Eagerly, AssetLoad.Loading)

    fun retry() = retries.update { it + 1 }
}

private val MarketQuotesState.isSynchronized: Boolean
    get() = connection == QuoteConnectionStatus.CONNECTED && synchronization == QuoteSyncStatus.SYNCHRONIZED

internal fun MarketQuotesState.withAsset(asset: CatalogAsset) =
    QuotedAsset(asset, quotes[asset.id.toString()], isSynchronized)

private inline fun <T, R> AssetLoad<T>.mapReady(transform: (T) -> R): AssetLoad<R> = when (this) {
    AssetLoad.Loading -> AssetLoad.Loading
    is AssetLoad.Failed -> this
    is AssetLoad.Ready -> AssetLoad.Ready(transform(value))
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> loadAssetData(
    retries: StateFlow<Int>,
    session: StateFlow<String?>,
    sessionId: String,
    load: suspend () -> T,
) =
    combine(retries, session) { _, active -> active == sessionId }.flatMapLatest { authenticated ->
        flow<AssetLoad<T>> {
            if (!authenticated) {
                emit(AssetLoad.Failed(AssetCatalogProblem.SessionExpired))
                return@flow
            }
            emit(AssetLoad.Loading)
            val value = try {
                load()
            } catch (failure: AssetCatalogException) {
                emit(AssetLoad.Failed(failure.problem))
                return@flow
            }
            emit(AssetLoad.Ready(value))
        }
    }
