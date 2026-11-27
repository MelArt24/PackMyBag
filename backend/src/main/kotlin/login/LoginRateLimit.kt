package com.am24.login

import java.util.concurrent.TimeUnit

internal class LoginRateLimit {
    private val attemptsByAddress = mutableMapOf<String, Int>()
    private var windowStart = System.nanoTime()

    @Synchronized
    fun allow(address: String): Boolean {
        val now = System.nanoTime()
        if (now - windowStart >= TimeUnit.MINUTES.toNanos(1)) {
            attemptsByAddress.clear()
            windowStart = now
        }
        val attempts = attemptsByAddress[address]
        if (attempts == null && attemptsByAddress.size >= 10_000) return false
        if (attempts != null && attempts >= 10) return false
        attemptsByAddress[address] = (attempts ?: 0) + 1
        return true
    }
}
