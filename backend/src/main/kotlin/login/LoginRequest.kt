package com.am24.login

import kotlinx.serialization.Serializable

@Serializable
internal class LoginRequest(
    val email: String,
    val password: String
)
