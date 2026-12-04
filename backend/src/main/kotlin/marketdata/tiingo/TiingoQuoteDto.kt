package com.am24.marketdata.tiingo

import com.am24.marketdata.ChangeBasis
import com.am24.marketdata.MarketDataSource
import com.am24.marketdata.MarketPriceUpdate
import com.am24.marketdata.MarketQuote
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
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

internal data class PreviousClose(
    val priceUsd: BigDecimal,
    val date: LocalDate
)

internal data class InitialStockQuote(
    val quote: MarketQuote,
    val previousClose: PreviousClose?
)

internal fun decodeTiingoQuotes(
    body: String,
    requestedTickers: Set<String>
): List<InitialStockQuote> {
    val rows = try {
        tiingoJson.parseToJsonElement(body) as? JsonArray
    } catch (_: SerializationException) {
        null
    } ?: throw TiingoException("Tiingo returned malformed or unexpected quote JSON")

    return rows.mapNotNull { row ->
        try {
            val dto = tiingoJson.decodeFromJsonElement<TiingoQuoteDto>(row)
            val ticker = dto.ticker?.let(::normalizeTiingoTicker)
            if (ticker !in requestedTickers || ticker == null) return@mapNotNull null
            dto.copy(ticker = ticker).toInitialStockQuote(ticker)
        } catch (_: SerializationException) {
            null
        } catch (_: TiingoException) {
            null
        } catch (_: ArithmeticException) {
            null
        }
    }
}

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

internal fun TiingoQuoteDto.toMarketQuote(requestedTicker: String): MarketQuote =
    toInitialStockQuote(requestedTicker).quote

private fun TiingoQuoteDto.toInitialStockQuote(requestedTicker: String): InitialStockQuote {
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
    val close = if (previousClose != null && closeDate != null) {
        PreviousClose(previousClose, closeDate).takeIf { it.isValidAt(quotedAt) }
    } else {
        null
    }
    val update = MarketPriceUpdate(ticker, price, quotedAt, MarketDataSource.TIINGO)
    return InitialStockQuote(update.toQuote(close), close)
}

internal fun PreviousClose.isValidAt(quotedAt: Instant): Boolean {
    val eastern = quotedAt.atZone(easternTime)
    // Tiingo switches to the current day's official close at 8 p.m. Eastern.
    val date = eastern.toLocalDate()
    val latestCloseDate = if (eastern.toLocalTime() < overnightStart) date.minusDays(1) else date
    return priceUsd.signum() > 0 && this.date <= latestCloseDate
}

internal fun MarketPriceUpdate.toQuote(close: PreviousClose?): MarketQuote {
    val dayChangePct = close?.takeIf { it.isValidAt(quotedAt) }?.let {
        priceUsd.subtract(it.priceUsd).movePointRight(2).divide(it.priceUsd, 6, RoundingMode.HALF_UP)
    }
    return MarketQuote(ticker, priceUsd, quotedAt, dayChangePct,
        dayChangePct?.let { ChangeBasis.PREVIOUS_CLOSE }, source)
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
