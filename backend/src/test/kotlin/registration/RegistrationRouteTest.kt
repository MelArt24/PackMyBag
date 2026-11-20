package com.am24.registration

import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RegistrationRouteTest {
    @Test
    fun `valid registration request reaches the placeholder`() = testApplication {
        configure()

        val response = client.post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody("""{"email":" User@Example.COM ","password":"a long password","nickname":"  Ab  "}""")
        }

        assertEquals(HttpStatusCode.NotImplemented, response.status)
        assertFalse(response.bodyAsText().contains("a long password"))
    }

    @Test
    fun `invalid JSON and missing fields return bad request`() = testApplication {
        configure()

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
        configure()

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
}
