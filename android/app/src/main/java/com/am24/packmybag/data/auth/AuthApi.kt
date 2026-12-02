package com.am24.packmybag.data.auth

import com.am24.packmybag.domain.AuthException
import com.am24.packmybag.domain.AuthProblem
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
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
    private val baseUrl: String,
    private val debug: Boolean
) {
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
        val base = try {
            URI.create(baseUrl)
        } catch (_: IllegalArgumentException) {
            throw AuthException(AuthProblem.Configuration)
        }
        val localDebug = debug && base.scheme == "http" &&
            base.host in setOf("10.0.2.2", "localhost", "127.0.0.1")
        if ((base.scheme != "https" && !localDebug) || base.host == null ||
            base.userInfo != null || base.query != null || base.fragment != null
        ) {
            throw AuthException(AuthProblem.Configuration)
        }

        try {
            val connection = URI.create("${base.toASCIIString().trimEnd('/')}/auth/$action")
                .toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("Accept", "application/json")
                if (bearer != null) connection.setRequestProperty("Authorization", "Bearer $bearer")
                val bytes = body?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                if (body != null) connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
                val status = connection.responseCode
                if (status == expectedStatus) {
                    return if (action == "login" || action == "refresh") {
                        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    } else ""
                }
                val error = if (status == 400) {
                    val errorBody = connection.errorStream?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }.orEmpty()
                    decode<InvalidField>(errorBody)
                } else null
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
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            throw AuthException(AuthProblem.Connection)
        }
    }

    private inline fun <reified T> decode(body: String): T? = try {
        json.decodeFromString<T>(body)
    } catch (_: SerializationException) {
        null
    }
}
