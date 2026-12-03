package com.am24.simulation

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.util.UUID

@Serializable
private class CreateSimulationRequest(val initialCashUsd: JsonElement)

@Serializable
private data class SimulationResponse(
    val id: String,
    val initialCashUsd: String,
    val cashBalanceUsd: String,
    val startedAt: String,
)

internal fun Route.simulationRoutes(
    findActive: suspend (UUID) -> Simulation?,
    create: suspend (UUID, BigDecimal) -> Simulation?,
) {
    authenticate {
        get("/simulations/active") {
            val simulation = findActive(call.simulationOwner())
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (simulation == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Active simulation not found"))
            } else {
                call.respond(HttpStatusCode.OK, simulation.toResponse())
            }
        }

        post("/simulations") {
            if (call.request.contentType().withoutParameters() != ContentType.Application.Json) {
                call.respond(HttpStatusCode.UnsupportedMediaType)
                return@post
            }
            val request = try {
                call.receive<CreateSimulationRequest>()
            } catch (_: UnsupportedMediaTypeException) {
                call.respond(HttpStatusCode.UnsupportedMediaType)
                return@post
            } catch (_: BadRequestException) {
                null
            } catch (_: ContentConvertException) {
                null
            }
            val amount = request?.initialCashUsd as? JsonPrimitive
            if (amount == null || !amount.isString) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid simulation JSON"))
                return@post
            }

            val initialCash = parseInitialCash(amount.content)
            if (initialCash == null) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to "initialCashUsd"))
                return@post
            }

            val simulation = create(call.simulationOwner(), initialCash)
            if (simulation == null) {
                call.respond(HttpStatusCode.Conflict, mapOf("error" to "Active simulation already exists"))
            } else {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.Created, simulation.toResponse())
            }
        }
    }
}

private fun ApplicationCall.simulationOwner(): UUID =
    UUID.fromString(requireNotNull(principal<JWTPrincipal>()).payload.subject)

private fun Simulation.toResponse() = SimulationResponse(
    id = id.toString(),
    initialCashUsd = initialCashUsd.setScale(2).toPlainString(),
    cashBalanceUsd = cashBalanceUsd.setScale(2).toPlainString(),
    startedAt = startedAt.toString(),
)
