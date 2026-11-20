package com.am24.registration

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.UnsupportedMediaTypeException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import java.util.UUID

fun Route.registrationRoutes(
    register: (suspend (String, String, String) -> UUID)? = null
) {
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

        val normalizedEmail = normalizeEmail(request.email)

        val invalidField = when {
            !isValidNickname(request.nickname) -> "nickname"
            !isValidEmail(normalizedEmail) -> "email"
            !isValidPassword(request.password) -> "password"
            else -> null
        }
        if (invalidField != null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to invalidField))
            return@post
        }

        if (register == null) {
            call.respond(HttpStatusCode.NotImplemented)
            return@post
        }

        val userId = try {
            register(
                normalizedEmail,
                request.nickname.trim(' '),
                request.password
            )
        } catch (_: EmailAlreadyRegisteredException) {
            call.respond(HttpStatusCode.Conflict, mapOf("error" to "Email is already registered"))
            return@post
        }

        call.respond(HttpStatusCode.Created, mapOf("id" to userId.toString()))
    }
}
