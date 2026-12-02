package com.am24.packmybag.domain

import kotlinx.coroutines.flow.StateFlow

internal enum class SessionStatus {
    Checking,
    SignedOut,
    SignedIn
}

internal enum class AuthProblem {
    InvalidEmail,
    InvalidPassword,
    InvalidNickname,
    InvalidRequest,
    InvalidCredentials,
    EmailTaken,
    RateLimited,
    Connection,
    Service,
    SessionExpired,
    Storage,
    Configuration
}

internal class AuthException(val problem: AuthProblem) : Exception()

internal interface AuthRepository {
    val session: StateFlow<SessionStatus>

    suspend fun resumeSession()
    suspend fun register(nickname: String, email: String, password: String)
    suspend fun signIn(email: String, password: String)
    suspend fun signOut()
}
