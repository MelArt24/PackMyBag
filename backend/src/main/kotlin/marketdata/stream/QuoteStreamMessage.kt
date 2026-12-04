package com.am24.marketdata.stream

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.quotes.QuoteStatus
import com.am24.marketdata.quotes.TradingSessionStatus
import kotlinx.serialization.Serializable

@Serializable
internal data class QuoteStreamState(
    val assetId: String,
    val ticker: String,
    val priceUsd: String?,
    val quotedAt: String?,
    val dayChangePct: String?,
    val changeBasis: ChangeBasis?,
    val source: MarketDataSource?,
    val quoteStatus: QuoteStatus,
    val tradingSessionStatus: TradingSessionStatus,
    val isTradable: Boolean,
)

internal enum class QuoteMessageType { SNAPSHOT, UPDATE }

@Serializable
internal data class QuoteStreamMessage(val type: QuoteMessageType, val quotes: List<QuoteStreamState>)
