package com.am24.refresh

import com.am24.auth.RefreshTokens
import com.am24.auth.TokenResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.Serializable

@Serializable
private class RefreshRequest(val refreshToken: String)

internal fun Route.refreshRoutes(refresh: suspend (String) -> TokenResponse?) {
    post("/auth/refresh") {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (call.request.contentType().withoutParameters() != ContentType.Application.Json) {
            call.respond(HttpStatusCode.UnsupportedMediaType)
            return@post
        }

        val request = try {
            call.receive<RefreshRequest>()
        } catch (_: UnsupportedMediaTypeException) {
            call.respond(HttpStatusCode.UnsupportedMediaType)
            return@post
        } catch (_: BadRequestException) {
            null
        } catch (_: ContentConvertException) {
            null
        }
        if (request == null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid refresh JSON"))
            return@post
        }
        if (!RefreshTokens.isValidFormat(request.refreshToken)) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to "refreshToken"))
            return@post
        }

        val response = refresh(request.refreshToken)
        if (response == null) {
            call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Invalid refresh token"))
            return@post
        }
        call.respond(HttpStatusCode.OK, response)
    }
}
