package com.am24.packmybag.data.auth

import com.am24.packmybag.data.network.ApiHttpClient
import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
private class Registration(
    val nickname: String,
    val email: String,
    val password: String
)

@Serializable
private class Credentials(val email: String, val password: String)

@Serializable
private class Refresh(val refreshToken: String)

@Serializable
private class InvalidField(val field: String? = null)

@Serializable
internal class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Long,
)

internal class AuthApi(
    baseUrl: String,
    debug: Boolean
) {
    val http = ApiHttpClient(baseUrl, debug)
    private val json = Json { ignoreUnknownKeys = true }

    fun register(nickname: String, email: String, password: String) {
        post(
            "register",
            201,
            json.encodeToString(
                Registration(nickname, email, password)
            )
        )
    }

    fun login(email: String, password: String): TokenResponse =
        tokens(
            post(
                "login",
                200,
                json.encodeToString(
                    Credentials(email, password)
                )
            )
        )

    fun refresh(refreshToken: String): TokenResponse =
        tokens(
            post(
                "refresh",
                200,
                json.encodeToString(
                    Refresh(refreshToken)
                )
            )
        )

    fun logout(accessToken: String) {
        post(
            "logout",
            204,
            bearer = accessToken
        )
    }

    private fun tokens(body: String): TokenResponse {
        val response = decode<TokenResponse>(body)
        if (
            response == null ||
            response.accessToken.isBlank() ||
            !Regex("[A-Za-z0-9_-]{43}").matches(response.refreshToken) ||
            response.tokenType != "Bearer" || response.expiresIn !in 1L..900L
        ) {
            throw AuthException(AuthProblem.Service)
        }
        return response
    }

    private fun post(
        action: String,
        expectedStatus: Int,
        body: String? = null,
        bearer: String? = null,
    ): String {
        val (status, response) = http.request("POST", "auth/$action", body, bearer) {
            it == 400 || (it == expectedStatus && action in setOf("login", "refresh"))
        }
        if (status == expectedStatus) return response
        val error = decode<InvalidField>(response)
        throw AuthException(
            when (status) {
                400 -> when (error?.field) {
                    "email" -> AuthProblem.InvalidEmail
                    "nickname" -> AuthProblem.InvalidNickname
                    "password" -> AuthProblem.InvalidPassword
                    else -> AuthProblem.InvalidRequest
                }
                401 -> if (action == "login") AuthProblem.InvalidCredentials
                    else AuthProblem.SessionExpired
                409 -> AuthProblem.EmailTaken
                429 -> AuthProblem.RateLimited
                else -> AuthProblem.Service
            }
        )
    }

    private inline fun <reified T> decode(body: String): T? = try {
        json.decodeFromString<T>(body)
    } catch (_: SerializationException) {
        null
    }
}
