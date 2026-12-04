package com.am24.marketdata.tiingo

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class TiingoQuoteDto(
    val ticker: String? = null,
    val timestamp: String? = null,
    val tngoLast: JsonElement? = null,
    val prevClose: JsonElement? = null,
    val prevDate: JsonElement? = null
)
