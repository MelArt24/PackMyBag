package com.am24.progression

import com.am24.assets.CatalogAsset
import com.am24.marketdata.history.HistoricalPeriod
import com.am24.marketdata.history.supportsAssetHistory
import com.am24.portfolio.Portfolio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.util.UUID

internal data class ProgressionEvent(val type: String, val assetId: UUID, val period: String)
internal enum class ProgressionEventFailure { INVALID_TYPE, INVALID_PERIOD, ASSET_NOT_FOUND, UNSUPPORTED_ASSET }
internal class InvalidProgressionEvent(val reason: ProgressionEventFailure) : IllegalArgumentException(reason.name)

internal class AchievementEngine(
    private val store: ProgressionStore,
    private val activePortfolio: suspend (UUID) -> Pair<Portfolio, Instant>?,
    private val findActiveAsset: suspend (UUID) -> CatalogAsset?,
    private val clock: Clock = Clock.systemUTC(),
) {
    suspend fun simulationCreated(userId: UUID) {
        award(userId, setOf(AchievementCode.ACCOUNT_OPENED))
    }

    suspend fun tradeCommitted(userId: UUID) {
        evaluate(userId)
    }

    suspend fun snapshotCaptured(userId: UUID, startedAt: Instant, portfolio: Portfolio) {
        award(userId, AchievementRules.duration(startedAt, portfolio.valuedAt) +
            AchievementRules.performance(portfolio))
    }

    suspend fun refresh(userId: UUID): AccountProgression {
        evaluate(userId)
        return read(userId)
    }

    suspend fun handleEvent(userId: UUID, event: ProgressionEvent): ProgressionEventResult {
        if (event.type != "ASSET_HISTORY_VIEWED") throw InvalidProgressionEvent(ProgressionEventFailure.INVALID_TYPE)
        if (event.period != HistoricalPeriod.YEAR.wireValue) {
            throw InvalidProgressionEvent(ProgressionEventFailure.INVALID_PERIOD)
        }
        val asset = findActiveAsset(event.assetId)
            ?: throw InvalidProgressionEvent(ProgressionEventFailure.ASSET_NOT_FOUND)
        if (!asset.supportsAssetHistory()) throw InvalidProgressionEvent(ProgressionEventFailure.UNSUPPORTED_ASSET)

        val unlocked = award(userId, setOf(AchievementCode.LONG_VIEW))
        return ProgressionEventResult(unlocked, read(userId))
    }

    private suspend fun evaluate(userId: UUID) {
        val activity = withContext(Dispatchers.IO) { store.readActivity(userId) }
        val candidates = AchievementRules.account(activity).toMutableSet()
        activePortfolio(userId)?.let { (portfolio, startedAt) ->
            candidates += AchievementRules.diversification(portfolio)
            candidates += AchievementRules.performance(portfolio)
            candidates += AchievementRules.duration(startedAt, clock.instant())
        }
        award(userId, candidates)
    }

    private suspend fun read(userId: UUID): AccountProgression =
        withContext(Dispatchers.IO) { store.readProgression(userId) }

    private suspend fun award(userId: UUID, candidates: Set<AchievementCode>): List<Achievement> =
        if (candidates.isEmpty()) emptyList() else withContext(Dispatchers.IO) { store.unlock(userId, candidates) }
}

private val progressionLogger = LoggerFactory.getLogger(AchievementEngine::class.java)

internal suspend fun evaluateProgressionSafely(trigger: String, evaluate: suspend () -> Unit) {
    try {
        evaluate()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        progressionLogger.warn("Achievement evaluation failed after {} ({})", trigger, failure.javaClass.simpleName)
    }
}
