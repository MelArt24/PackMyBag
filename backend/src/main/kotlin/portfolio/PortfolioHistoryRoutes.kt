package com.am24.portfolio

import com.am24.history.historyPeriod
import com.am24.history.invalidHistoryPeriod
import com.am24.trading.MONEY_SCALE
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

@Serializable
private data class PortfolioHistoryResponse(
    val simulationId: String,
    val period: String,
    val points: List<JsonObject>,
)

internal fun Route.portfolioHistoryRoutes(findHistory: suspend (UUID, PortfolioHistoryPeriod) -> PortfolioHistory?) {
    authenticate {
        get("/portfolio/history") {
            val periodValue = call.historyPeriod()
            val period = PortfolioHistoryPeriod.entries.firstOrNull { it.wireValue == periodValue }
            if (period == null) {
                call.respond(HttpStatusCode.BadRequest, invalidHistoryPeriod)
                return@get
            }

            val userId = UUID.fromString(requireNotNull(call.principal<JWTPrincipal>()).payload.subject)
            val response = findHistory(userId, period)?.toResponse()
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (response == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Active simulation not found"))
            } else {
                call.respond(HttpStatusCode.OK, response)
            }
        }
    }
}

private fun PortfolioHistory.toResponse() = PortfolioHistoryResponse(
    simulationId.toString(), period.wireValue,
    points.map { point ->
        buildJsonObject {
            put("type", point.type.name)
            put("totalValueUsd", point.totalValueUsd?.let { JsonPrimitive(it.toDecimalString(MONEY_SCALE)) } ?: JsonNull)
            put("valuationStatus", point.valuationStatus.name)
            if (point.timestamp == null) put("snapshotDate", point.date.toString())
            else put("timestamp", point.timestamp.toString())
        }
    },
)
