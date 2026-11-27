package com.am24.auth

import kotlinx.serialization.Serializable

@Serializable
internal class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Long
)
