package com.am24.portfolio

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import java.util.UUID

internal fun Route.portfolioRoutes(findActivePortfolio: suspend (UUID) -> Portfolio?) {
    authenticate {
        get("/portfolio") {
            val userId = UUID.fromString(requireNotNull(call.principal<JWTPrincipal>()).payload.subject)
            val portfolio = findActivePortfolio(userId)
            if (portfolio == null) {
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Active simulation not found"))
            } else {
                val response = portfolio.toResponse()
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(HttpStatusCode.OK, response)
            }
        }
    }
}
