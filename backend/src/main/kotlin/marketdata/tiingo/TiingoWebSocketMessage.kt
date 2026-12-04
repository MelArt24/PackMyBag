package com.am24.marketdata.tiingo

import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.Locale

internal sealed interface TiingoWebSocketMessage {
    data class Price(val update: MarketPriceUpdate) : TiingoWebSocketMessage
    data object Heartbeat : TiingoWebSocketMessage
    data object Subscribed : TiingoWebSocketMessage
    data class Error(val code: Int?) : TiingoWebSocketMessage
    data object Ignored : TiingoWebSocketMessage
}

internal fun normalizeTiingoTicker(ticker: String): String = ticker.trim().uppercase(Locale.ROOT)

internal fun decodeTiingoWebSocketMessage(
    text: String,
    subscribedTickers: Set<String>
): TiingoWebSocketMessage {
    val message = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return TiingoWebSocketMessage.Ignored
    val code = ((message["response"] as? JsonObject)?.get("code") as? JsonPrimitive)?.intOrNull
    return when (message["messageType"].stringOrNull()) {
        "H" -> TiingoWebSocketMessage.Heartbeat
        "I" -> when {
            code != null && code >= 400 -> TiingoWebSocketMessage.Error(code)
            code == 200 && (message["data"] as? JsonObject)?.get("subscriptionId") is JsonPrimitive ->
                TiingoWebSocketMessage.Subscribed
            else -> TiingoWebSocketMessage.Ignored
        }
        "E" -> TiingoWebSocketMessage.Error(code)
        "A" -> message.toPriceUpdate(subscribedTickers)?.let(TiingoWebSocketMessage::Price)
            ?: TiingoWebSocketMessage.Ignored
        else -> TiingoWebSocketMessage.Ignored
    }
}

private fun JsonObject.toPriceUpdate(subscribedTickers: Set<String>): MarketPriceUpdate? {
    if (get("service").stringOrNull() != "cons") return null
    val data = get("data") as? JsonArray ?: return null
    if (data.size != 3) return null
    val ticker = data[1].stringOrNull()?.let(::normalizeTiingoTicker) ?: return null
    if (ticker !in subscribedTickers) return null
    val price = data[2].positiveDecimalOrNull() ?: return null
    val timestamp = data[0].stringOrNull() ?: return null
    val quotedAt = try {
        OffsetDateTime.parse(timestamp).toInstant()
    } catch (_: DateTimeParseException) {
        return null
    }
    return MarketPriceUpdate(ticker, price, quotedAt, MarketDataSource.TIINGO)
}

private fun JsonElement?.stringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content
