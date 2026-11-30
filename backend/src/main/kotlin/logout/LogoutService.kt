package com.am24.logout

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

internal class LogoutService(
    private val logoutRepository: LogoutRepository,
) {
    suspend fun logout(
        userId: UUID,
        sessionId: UUID
    ) {
        withContext(Dispatchers.IO) {
            logoutRepository.revokeSession(userId, sessionId)
        }
    }
}