package com.am24.packmybag.domain

import java.math.BigDecimal

internal enum class QuoteStatus { FRESH, STALE, UNAVAILABLE }
internal enum class TradingSessionStatus { OPEN, CLOSED, CALENDAR_UNAVAILABLE }
internal enum class QuoteChangeBasis { PREVIOUS_CLOSE, ROLLING_24H }
internal enum class QuoteSource { TIINGO }

internal data class MarketQuote(
    val assetId: String,
    val ticker: String,
    val priceUsd: BigDecimal?,
    val quotedAt: String?,
    val dayChangePct: BigDecimal?,
    val changeBasis: QuoteChangeBasis?,
    val source: QuoteSource?,
    val quoteStatus: QuoteStatus,
    val tradingSessionStatus: TradingSessionStatus,
    val isTradable: Boolean,
)

internal enum class QuoteConnectionStatus { STOPPED, CONNECTING, CONNECTED, RETRYING, AUTH_REQUIRED, FAILED }
internal enum class QuoteSyncStatus { UNSYNCHRONIZED, AWAITING_SNAPSHOT, SYNCHRONIZED }

internal data class MarketQuotesState(
    val quotes: Map<String, MarketQuote> = emptyMap(),
    val connection: QuoteConnectionStatus = QuoteConnectionStatus.STOPPED,
    val synchronization: QuoteSyncStatus = QuoteSyncStatus.UNSYNCHRONIZED,
)