package com.am24.login

import com.am24.auth.TokenResponse
import com.am24.registration.isValidEmail
import com.am24.registration.isValidPassword
import com.am24.registration.normalizeEmail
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

internal fun Route.loginRoutes(
    login: suspend (String, String) -> TokenResponse?
) {
    val rateLimit = LoginRateLimit()
    post("/auth/login") {
        call.response.header(HttpHeaders.CacheControl, "no-store")

        print("IP" + call.request.local.remoteAddress)

        if (!rateLimit.allow(call.request.local.remoteAddress)) {
            call.response.header(HttpHeaders.RetryAfter, "60")
            call.respond(HttpStatusCode.TooManyRequests)
            return@post
        }
        if (call.request.contentType().withoutParameters() != ContentType.Application.Json) {
            call.respond(HttpStatusCode.UnsupportedMediaType)
            return@post
        }

        val request = try {
            call.receive<LoginRequest>()
        } catch (_: UnsupportedMediaTypeException) {
            call.respond(HttpStatusCode.UnsupportedMediaType)
            return@post
        } catch (_: BadRequestException) {
            null
        } catch (_: ContentConvertException) {
            null
        }
        if (request == null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid login JSON"))
            return@post
        }

        val email = normalizeEmail(request.email)
        val invalidField = when {
            !isValidEmail(email) -> "email"
            !isValidPassword(request.password) -> "password"
            else -> null
        }
        if (invalidField != null) {
            call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid field", "field" to invalidField))
            return@post
        }

        val response = login(email, request.password)
        if (response == null) {
            call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Invalid credentials"))
            return@post
        }
        call.respond(HttpStatusCode.OK, response)
    }
}
