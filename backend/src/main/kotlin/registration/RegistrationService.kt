package com.am24.registration

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

class RegistrationService(
    private val repository: RegistrationRepository
) {
    suspend fun register(
        normalizedEmail: String,
        nickname: String,
        password: String
    ): UUID {

        val passwordHash = withContext(Dispatchers.Default) {
            hash(password)
        }

        return withContext(Dispatchers.IO) {
            repository.createUser(normalizedEmail, nickname, passwordHash)
        }
    }
}