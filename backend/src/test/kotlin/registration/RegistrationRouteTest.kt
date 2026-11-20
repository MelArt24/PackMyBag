package com.am24.registration

import com.am24.configureSerialization
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.TestApplicationBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegistrationRouteTest {
    @Test
    fun `valid registration returns the created user ID`() = testApplication {
        val userId = UUID.fromString("7af936ae-c468-4b76-a626-b2d88b08c0a3")
        configureRegistration { email, nickname, password ->
            assertEquals("user@example.com", email)
            assertEquals("Ab", nickname)
            assertEquals(" a long password ", password)
            userId
        }

        val response = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":" User@Example.COM ","password":" a long password ","nickname":"  Ab  "}""")
        }

        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals("""{"id":"$userId"}""", response.bodyAsText())
    }

    @Test
    fun `registered email returns conflict`() = testApplication {
        configureRegistration { _, _, _ ->
            throw EmailAlreadyRegisteredException(IllegalStateException("Internal test detail"))
        }

        val response = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":"user@example.com","password":"a long password","nickname":"Ab"}""")
        }

        assertEquals(HttpStatusCode.Conflict, response.status)
        assertEquals("""{"error":"Email is already registered"}""", response.bodyAsText())
    }

    @Test
    fun `invalid JSON and missing fields return bad request`() = testApplication {
        configureRegistration()

        for (body in listOf("{", """{"email":"user@example.com","nickname":"Ab"}""")) {
            val response = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals(HttpStatusCode.BadRequest, response.status)
        }
    }

    @Test
    fun `invalid registration fields return bad request`() = testApplication {
        configureRegistration()

        val invalidRequests = mapOf(
            "email" to """{"email":"user@example..com","password":"a long password","nickname":"Ab"}""",
            "password" to """{"email":"user@example.com","password":"short","nickname":"Ab"}""",
            "nickname" to """{"email":"user@example.com","password":"a long password","nickname":"A"}"""
        )
        for ((field, body) in invalidRequests) {
            val response = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertTrue(response.bodyAsText().contains(""""field":"$field""""))
        }
    }

    private fun TestApplicationBuilder.configureRegistration(
        register: suspend (String, String, String) -> UUID = { _, _, _ ->
            error("Invalid request reached registration")
        }
    ) {
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            routing { registrationRoutes(register) }
        }
    }
}
