package com.am24.marketdata.tiingo

import com.am24.marketdata.history.HistoricalPricePoint
import com.am24.marketdata.history.HistoryInterval
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal fun decodeHistoricalPrices(body: String, interval: HistoryInterval): List<HistoricalPricePoint> {
    val rows = try {
        Json.parseToJsonElement(body) as? JsonArray
    } catch (_: SerializationException) {
        null
    } ?: throw TiingoException("Tiingo returned malformed historical price data")
    if (rows.size > 2_048) throw TiingoException("Tiingo returned too many historical price observations")

    return rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val date = (row["date"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        val price = row["close"].positiveDecimalOrNull()
            ?.takeIf { it.precision() <= 32 && it.scale() in -16..32 } ?: return@mapNotNull null
        try {
            if (interval == HistoryInterval.DAILY) {
                val sessionDate = if (date.length == 10) LocalDate.parse(date) else OffsetDateTime.parse(date).toLocalDate()
                HistoricalPricePoint.Daily(sessionDate, price)
            } else {
                HistoricalPricePoint.Intraday(OffsetDateTime.parse(date).toInstant(), price)
            }
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
