package com.am24.marketdata.history

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlin.time.toJavaDuration

internal data class HistoricalCacheKey(
    val assetId: UUID,
    val ticker: String,
    val period: HistoricalPeriod,
    val window: HistoryWindow,
)

internal class HistoricalPriceCache(
    private val clock: Clock = Clock.systemUTC(),
    private val capacity: Int = 256,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<HistoricalCacheKey, HistoricalPrices>(16, 0.75f, true)
    private val inFlight = mutableMapOf<HistoricalCacheKey, CompletableDeferred<HistoricalPrices?>>()

    init {
        require(capacity > 0)
    }

    suspend fun getOrLoad(
        key: HistoricalCacheKey,
        load: suspend () -> HistoricalPrices
    ): HistoricalPrices {
        while (true) {
            currentCoroutineContext().ensureActive()
            val (flight, leader) = synchronized(lock) {
                val now = clock.instant()
                entries.entries.removeIf { (cachedKey, value) -> !value.isFreshAt(now, cachedKey.period) }
                entries.keys.removeIf { it.assetId == key.assetId && it.period == key.period && it != key }
                entries[key]?.let { return it }
                inFlight[key]?.let { it to false } ?: run {
                    if (inFlight.size >= capacity) throw HistoricalPriceException(HistoryFailure.HISTORY_BUSY)
                    val pending = CompletableDeferred<HistoricalPrices?>()
                    inFlight[key] = pending
                    pending to true
                }
            }
            if (!leader) {
                // If the leader was canceled, an active waiter can take over.
                flight.await()?.takeIf { it.isFreshAt(clock.instant(), key.period) }?.let { return it }
                continue
            }

            try {
                val result = load()
                currentCoroutineContext().ensureActive()
                synchronized(lock) {
                    entries[key] = result
                    if (entries.size > capacity) entries.remove(entries.keys.first())
                    inFlight.remove(key)
                }
                flight.complete(result)
                return result
            } catch (failure: Throwable) {
                synchronized(lock) { inFlight.remove(key) }
                if (failure is CancellationException) flight.complete(null)
                else flight.completeExceptionally(failure)
                throw failure
            }
        }
    }

    private fun HistoricalPrices.isFreshAt(now: Instant, period: HistoricalPeriod): Boolean =
        now >= fetchedAt && now < fetchedAt.plus(period.ttl.toJavaDuration())
}
