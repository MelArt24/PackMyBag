package com.am24.registration

import kotlinx.serialization.Serializable

@Serializable
class RegisterRequest(
    val nickname: String,
    val email: String,
    val password: String
)

