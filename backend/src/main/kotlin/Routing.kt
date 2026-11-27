package com.am24

import com.am24.database.createDatabasePool
import com.am24.login.LoginRepository
import com.am24.login.LoginResponse
import com.am24.login.LoginService
import com.am24.login.loginRoutes
import com.am24.registration.RegistrationRepository
import com.am24.registration.RegistrationService
import com.am24.registration.registrationRoutes
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import java.util.UUID

// During the development of this function,
// I lost someone dear to me. In loving memory.
// 22.11.2026

fun Application.configureRouting() {
    val accessTokens = AccessTokens(environment.config)
    configureSecurity(accessTokens)
    val pool = createDatabasePool()
    val repository = RegistrationRepository(pool)
    val registrationService = RegistrationService(repository)
    val loginService = LoginService(LoginRepository(pool), accessTokens)

    configureRoutes(loginService::login, registrationService::register)
}

internal fun Application.configureRoutes(
    login: (suspend (String, String) -> LoginResponse?)? = null,
    register: suspend (String, String, String) -> UUID
) {
    routing {
        get("/") {
            call.respondText("Hello, World!")
        }
        get("/json/kotlinx-serialization") {
            call.respond(mapOf("hello" to "world"))
        }
        registrationRoutes(register)
        if (login != null) loginRoutes(login)
    }
}
