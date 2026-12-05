package com.am24.marketdata.tiingo

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal data class DailyStockVolume(
    val date: LocalDate,
    val volume: Long,
    val adjustedVolume: Long,
    val splitFactor: BigDecimal,
)

internal fun decodeDailyStockVolumes(body: String): List<DailyStockVolume> =
    decodeRows(body).map { row ->
        DailyStockVolume(
            row.tradingDate("date"),
            row.volume("volume"),
            row.volume("adjVolume"),
            row.factor(),
        )
    }

private fun decodeRows(body: String): List<JsonObject> {
    val rows = try {
        Json.parseToJsonElement(body) as? JsonArray
    } catch (_: SerializationException) {
        null
    } ?: invalidHistory()
    return rows.map { it as? JsonObject ?: invalidHistory() }
}

private fun JsonObject.string(field: String): String? =
    (get(field) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.tradingDate(field: String): LocalDate {
    val value = string(field) ?: invalidHistory()
    return try {
        if (value.length == 10) LocalDate.parse(value) else OffsetDateTime.parse(value).toLocalDate()
    } catch (_: DateTimeParseException) {
        invalidHistory()
    }
}

private fun JsonObject.volume(field: String): Long =
    (get(field) as? JsonPrimitive)?.takeUnless { it.isString }?.content
        ?.toLongOrNull()?.takeIf { it >= 0 } ?: invalidHistory()

private fun JsonObject.factor(): BigDecimal =
    get("splitFactor").positiveDecimalOrNull()
        ?.takeIf { it.precision() <= 32 && it.scale() in -16..32 }?.stripTrailingZeros() ?: invalidHistory()

private fun invalidHistory(): Nothing = throw TiingoException("Tiingo returned malformed historical volume data")
