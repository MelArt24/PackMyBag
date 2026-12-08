package com.am24.portfolio

import com.am24.marketdata.quotes.MarketQuoteCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.slf4j.Logger
import java.time.Clock
import java.time.LocalDate

internal data class SnapshotSummary(
    val eligible: Int = 0,
    val created: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
)

internal class PortfolioSnapshotService(
    private val store: PortfolioSnapshotStore,
    private val quoteCache: MarketQuoteCache,
    private val clock: Clock,
    private val logger: Logger,
) {
    // Runs on the scheduler's IO dispatcher.
    suspend fun record(date: LocalDate): SnapshotSummary {
        if (!isSnapshotWindow(date, clock.instant())) return SnapshotSummary()

        val states = store.readActivePortfolios()
        currentCoroutineContext().ensureActive()
        val assetIds = buildSet {
            for (state in states) {
                for (position in state.positions) add(position.assetId)
            }
        }
        val (valuedAt, quotes) = quoteCache.currentQuotes(assetIds, clock)
        // A late read may contain next-day state. Discard the entire capture.
        if (!isSnapshotWindow(date, valuedAt)) {
            return SnapshotSummary(eligible = states.size, skipped = states.size)
        }

        var created = 0
        var skipped = 0
        var failed = 0
        for (state in states) {
            currentCoroutineContext().ensureActive()
            try {
                val portfolio = calculatePortfolio(state, quotes, valuedAt)
                if (store.insertIfActive(date, portfolio)) created++ else skipped++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed++
                logger.warn("Portfolio snapshot failed for {} ({})", date, failure.javaClass.simpleName)
            }
        }
        return SnapshotSummary(states.size, created, skipped, failed)
    }
}
