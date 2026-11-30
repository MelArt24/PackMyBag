package com.am24.login

import com.am24.auth.TokenResponse
import com.am24.configureRoutes
import com.am24.configureSerialization
import com.am24.configureStatusPages
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.testing.TestApplicationBuilder
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class LoginRouteTest {
    @Test
    fun `login normalizes email and returns a non-cacheable token pair`() = testApplication {
        configureLogin { email, password ->
            assertEquals("user@example.com", email)
            assertEquals(" a long password ", password)
            TokenResponse("access", "refresh", "Bearer", 900)
        }

        val response = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":" User@Example.COM ","password":" a long password "}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(
            """{"accessToken":"access","refreshToken":"refresh","tokenType":"Bearer","expiresIn":900}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `malformed fields and unsupported media types are rejected`() = testApplication {
        configureLogin { _, _ -> error("Invalid request reached login") }
        for (body in listOf(
            "{",
            """{"email":"user@example.com"}""",
            """{"email":"invalid","password":"long password"}""",
            """{"email":"user@example.com","password":"short"}"""
        )) {
            val response = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals(HttpStatusCode.BadRequest, response.status)
        }

        val response = client.post("/auth/login") {
            contentType(ContentType.Text.Plain)
            setBody("plain text")
        }
        assertEquals(HttpStatusCode.UnsupportedMediaType, response.status)
    }

    @Test
    fun `invalid credentials are generic and repeated attempts are limited`() = testApplication {
        var calls = 0
        configureLogin { _, _ ->
            calls++
            null
        }

        repeat(11) { attempt ->
            val response = client.post("/auth/login") {
                contentType(ContentType.Application.Json)
                setBody("""{"email":"user@example.com","password":"long password"}""")
            }
            if (attempt < 10) {
                assertEquals(HttpStatusCode.Unauthorized, response.status)
                assertEquals("""{"error":"Invalid credentials"}""", response.bodyAsText())
            } else {
                assertEquals(HttpStatusCode.TooManyRequests, response.status)
                assertEquals("60", response.headers[HttpHeaders.RetryAfter])
            }
        }
        assertEquals(10, calls)
    }

    @Test
    fun `unexpected login failure returns a generic server error`() = testApplication {
        configureLogin { _, _ -> error("Private details") }
        val response = client.post("/auth/login") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"user@example.com","password":"long password"}""")
        }
        assertEquals(HttpStatusCode.InternalServerError, response.status)
        assertEquals("500: Internal server error", response.bodyAsText())
    }

    private fun TestApplicationBuilder.configureLogin(
        login: suspend (String, String) -> TokenResponse?
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureRoutes(
                login = login,
                register = { _, _, _ -> error("Registration is not part of this test") }
            )
        }
    }
}
