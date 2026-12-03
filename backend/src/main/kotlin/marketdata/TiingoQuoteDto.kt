package com.am24.marketdata

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

@Serializable
internal data class TiingoQuoteDto(
    val ticker: String? = null,
    val timestamp: String? = null,
    val tngoLast: JsonElement? = null,
    val prevClose: JsonElement? = null,
    val prevDate: JsonElement? = null
)

private val tiingoJson = Json { ignoreUnknownKeys = true }
private val easternTime = ZoneId.of("America/New_York")
private val overnightStart = LocalTime.of(20, 0)

internal fun decodeTiingoQuote(
    body: String,
    requestedTicker: String
): MarketQuote {
    if (body.isBlank()) throw TiingoException("Tiingo returned an empty response")
    val quotes = try {
        tiingoJson.decodeFromString<List<TiingoQuoteDto>>(body)
    } catch (_: SerializationException) {
        throw TiingoException("Tiingo returned malformed or unexpected quote JSON")
    }
    if (quotes.isEmpty()) throw TiingoException("Tiingo returned no quotes")
    val quote = quotes.singleOrNull()
        ?: throw TiingoException("Tiingo returned multiple quotes for a single ticker")
    return quote.toMarketQuote(requestedTicker)
}

internal fun TiingoQuoteDto.toMarketQuote(requestedTicker: String): MarketQuote {
    if (ticker == null || !ticker.equals(requestedTicker, ignoreCase = true)) {
        throw TiingoException("Tiingo returned a missing or mismatched ticker")
    }
    val price = tngoLast.positiveDecimalOrNull()
        ?: throw TiingoException("Tiingo returned a missing or invalid reference price")
    val timestamp = timestamp ?: throw TiingoException("Tiingo returned no quote timestamp")
    val quotedAt = try {
        OffsetDateTime.parse(timestamp).toInstant()
    } catch (_: DateTimeParseException) {
        throw TiingoException("Tiingo returned an invalid quote timestamp")
    }

    val previousClose = prevClose.positiveDecimalOrNull()
    val closeDate = prevDate.closeDateOrNull()
    val quotedInEasternTime = quotedAt.atZone(easternTime)
    val quoteDate = quotedInEasternTime.toLocalDate()
    // Tiingo switches to the current day's official close at 8 p.m. Eastern.
    val latestCloseDate = if (quotedInEasternTime.toLocalTime() < overnightStart) {
        quoteDate.minusDays(1)
    } else {
        quoteDate
    }
    val dayChangePct = if (previousClose != null && closeDate != null && closeDate <= latestCloseDate) {
        price.subtract(previousClose)
            .movePointRight(2)
            .divide(previousClose, 6, RoundingMode.HALF_UP)
    } else {
        null
    }

    return MarketQuote(
        ticker = ticker,
        priceUsd = price,
        quotedAt = quotedAt,
        dayChangePct = dayChangePct,
        changeBasis = dayChangePct?.let { ChangeBasis.PREVIOUS_CLOSE },
        source = MarketDataSource.TIINGO
    )
}

internal fun JsonElement?.positiveDecimalOrNull(): BigDecimal? {
    val number = this as? JsonPrimitive ?: return null
    return number.takeUnless { it.isString }
        ?.content?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
}

private fun JsonElement?.closeDateOrNull(): LocalDate? {
    val date = this as? JsonPrimitive ?: return null
    if (!date.isString || date.content.length != 10) return null
    return try {
        LocalDate.parse(date.content)
    } catch (_: DateTimeParseException) {
        null
    }
}
