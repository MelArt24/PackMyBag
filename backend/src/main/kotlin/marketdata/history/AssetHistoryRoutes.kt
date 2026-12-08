package com.am24.marketdata.history

import com.am24.assets.parseAssetId
import com.am24.history.historyPeriod
import com.am24.history.invalidHistoryPeriod
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@Serializable
private data class AssetHistoryResponse(
    val assetId: String,
    val ticker: String,
    val period: String,
    val interval: String,
    val priceBasis: String,
    val source: String,
    val fetchedAt: String,
    val points: List<JsonObject>,
)

internal fun Route.assetHistoryRoutes(getHistory: suspend (UUID, String) -> HistoricalPrices) {
    authenticate {
        get("/assets/{assetId}/history") {
            val id = call.parameters["assetId"]?.let(::parseAssetId)
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, mapOf("code" to "INVALID_ASSET_ID", "error" to "Invalid asset ID"))
                return@get
            }
            val period = call.historyPeriod()
            if (period == null || HistoricalPeriod.entries.none { it.wireValue == period }) {
                call.respond(HttpStatusCode.BadRequest, invalidHistoryPeriod)
                return@get
            }

            val response = try {
                getHistory(id, period).toResponse()
            } catch (failure: HistoricalPriceException) {
                val (status, message) = when (failure.reason) {
                    HistoryFailure.INVALID_PERIOD -> HttpStatusCode.BadRequest to "Invalid period"
                    HistoryFailure.ASSET_NOT_FOUND -> HttpStatusCode.NotFound to "Asset not found"
                    HistoryFailure.UNSUPPORTED_ASSET -> HttpStatusCode.UnprocessableEntity to "Unsupported asset"
                    HistoryFailure.CALENDAR_UNAVAILABLE -> HttpStatusCode.ServiceUnavailable to "Trading calendar unavailable"
                    HistoryFailure.HISTORY_PROVIDER_UNAVAILABLE -> HttpStatusCode.ServiceUnavailable to "Historical price provider unavailable"
                    HistoryFailure.HISTORY_RATE_LIMITED -> HttpStatusCode.ServiceUnavailable to "Historical price provider rate limited"
                    HistoryFailure.HISTORY_TIMEOUT -> HttpStatusCode.ServiceUnavailable to "Historical price request timed out"
                    HistoryFailure.HISTORY_BUSY -> HttpStatusCode.ServiceUnavailable to "Historical price service busy"
                }
                if (failure.reason == HistoryFailure.HISTORY_RATE_LIMITED) {
                    failure.retryAfter?.let { delay ->
                        val wholeSeconds = delay.inWholeSeconds
                        val seconds = wholeSeconds + if (delay > wholeSeconds.seconds) 1 else 0
                        call.response.header(HttpHeaders.RetryAfter, seconds.toString())
                    }
                }
                call.respond(status, mapOf("code" to failure.reason.name, "error" to message))
                return@get
            }
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respond(HttpStatusCode.OK, response)
        }
    }
}

private fun HistoricalPrices.toResponse() = AssetHistoryResponse(
    assetId.toString(), ticker, period.wireValue, interval.wireValue, priceBasis, source.name, fetchedAt.toString(),
    points.map { point ->
        buildJsonObject {
            when (point) {
                is HistoricalPricePoint.Intraday -> put("timestamp", point.timestamp.toString())
                is HistoricalPricePoint.Daily -> put("sessionDate", point.sessionDate.toString())
            }
            put("priceUsd", point.priceUsd.toPlainString())
        }
    },
)
