package com.am24.registration

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post

fun Route.registrationRoutes() {
    post("/auth/register") {
        val request = try {
            call.receive<RegisterRequest>()
        } catch (_: UnsupportedMediaTypeException) {
            call.respond(HttpStatusCode.UnsupportedMediaType)
            return@post
        } catch (_: BadRequestException) {
            null
        } catch (_: ContentConvertException) {
            null
        }

        if (request == null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid registration JSON"))
            return@post
        }

        val invalidField = when {
            !isValidEmail(normalizeEmail(request.email)) -> "email"
            !isValidPassword(request.password) -> "password"
            !isValidNickname(request.nickname) -> "nickname"
            else -> null
        }
        if (invalidField != null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to invalidField))
            return@post
        }

        call.respond(HttpStatusCode.NotImplemented)
    }
}
