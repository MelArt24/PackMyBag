package com.am24.refresh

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

class RefreshRouteTest {
    private val token = "a".repeat(43)

    @Test
    fun `refresh accepts a token without an authorization header and returns a token pair`() = testApplication {
        configureRefresh { received ->
            assertEquals(token, received)
            TokenResponse("new-access", "new-refresh", "Bearer", 300)
        }
        val response = client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$token"}""")
        }
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
        assertEquals(
            """{"accessToken":"new-access","refreshToken":"new-refresh","tokenType":"Bearer","expiresIn":300}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `invalid input is rejected before reaching refresh`() = testApplication {
        configureRefresh { error("Invalid request reached refresh") }
        for (body in listOf("{", "{}", """{"refreshToken":"short"}""", """{"refreshToken":" $token"}""")) {
            assertEquals(HttpStatusCode.BadRequest, client.post("/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }.status)
        }
        assertEquals(HttpStatusCode.UnsupportedMediaType, client.post("/auth/refresh") {
            contentType(ContentType.Text.Plain)
            setBody(token)
        }.status)
    }

    @Test
    fun `invalid credentials return a generic unauthorized response`() = testApplication {
        configureRefresh { null }
        val response = client.post("/auth/refresh") {
            contentType(ContentType.Application.Json)
            setBody("""{"refreshToken":"$token"}""")
        }
        assertEquals(HttpStatusCode.Unauthorized, response.status)
        assertEquals("""{"error":"Invalid refresh token"}""", response.bodyAsText())
    }

    private fun TestApplicationBuilder.configureRefresh(refresh: suspend (String) -> TokenResponse?) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            configureRoutes(
                refresh = refresh,
                register = { _, _, _ -> error("Registration is not part of this test") }
            )
        }
    }
}
