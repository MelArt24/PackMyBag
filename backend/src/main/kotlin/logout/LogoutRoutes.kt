package com.am24.logout

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import java.util.UUID

internal fun Route.logoutRoutes(
    logout: suspend (UUID, UUID) -> Unit,
) {
    authenticate {
        post("/auth/logout") {
            call.response.header(HttpHeaders.CacheControl, "no-store")

            val principal = call.principal<JWTPrincipal>()
            val sid = principal?.payload?.getClaim("sid")?.asString()
            val sessionId = sid?.let { rawSid ->
                runCatching {
                    UUID.fromString(rawSid)
                }.getOrNull()
            }

            val sub = principal?.payload?.getClaim("sub")?.asString()
            if (sessionId == null || sub == null || sessionId.toString() != sid) {
                call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
                call.respond(HttpStatusCode.Unauthorized)
                return@post
            }

            val userId = UUID.fromString(sub)

            logout(userId, sessionId)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}