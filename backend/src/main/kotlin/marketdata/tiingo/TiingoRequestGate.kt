package com.am24.marketdata.tiingo

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** One quota and cooldown for all REST requests made by the application client. */
internal class TiingoRequestGate(
    private val elapsed: () -> Duration = TimeSource.Monotonic.markNow()::elapsedNow,
    private val wait: suspend (Duration) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    private val requests = ArrayDeque<Duration>()
    private var blockedUntil = Duration.ZERO

    suspend fun <T> run(request: suspend () -> T): T = mutex.withLock {
        while (true) {
            val now = elapsed()
            while (requests.firstOrNull()?.let { now - it >= 1.hours } == true) requests.removeFirst()
            // Forty requests per rolling hour also stay below 1,000 requests per day.
            val quota = if (requests.size >= 40) requests.first() + 1.hours else now
            val spacing = requests.lastOrNull()?.plus(1.seconds) ?: now
            val remaining = maxOf(blockedUntil, quota, spacing) - now
            if (remaining <= Duration.ZERO) break
            wait(remaining)
        }
        requests.addLast(elapsed())
        try {
            request()
        } catch (failure: TiingoException) {
            if (failure.rateLimited) blockedUntil = elapsed() + (failure.retryAfter ?: 60.seconds)
            throw failure
        }
    }
}
