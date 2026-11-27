package com.am24.login

import kotlinx.serialization.Serializable

@Serializable
internal class LoginRequest(
    val email: String,
    val password: String
)

@Serializable
internal class LoginResponse(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Long
)