package com.am24

import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.client.statement.bodyAsText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.*

class ServerTest {

    @Test
    fun `test root endpoint`() = testApplication {
        application {
            configureRoutes(register = { _, _, _ -> error("Registration is not part of this test") })
        }
        assertEquals(HttpStatusCode.OK, client.get("/").status)
    }

    @Test
    fun `test 500 response`() = testApplication {

        application {
            configureStatusPages()
            routing {
                get("/test-error") {
                    error("private test detail")
                }
            }
        }

        val request = client.get("/test-error")

        assertEquals(HttpStatusCode.InternalServerError, request.status)
        assertEquals("500: Internal server error", request.bodyAsText())
    }



}
