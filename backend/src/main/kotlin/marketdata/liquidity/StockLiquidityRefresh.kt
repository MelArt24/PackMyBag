package com.am24.marketdata.liquidity

import com.am24.marketdata.isSupported
import com.am24.marketdata.persistence.LiquidityStock
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionPolicy.RegularSession
import com.am24.marketdata.tiingo.DailyStockVolume
import com.am24.marketdata.tiingo.TiingoException
import com.am24.marketdata.tiingo.normalizeTiingoTicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.time.Duration as CoroutineDuration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

internal class StockLiquidityRefresh(
    private val loadStocks: () -> List<LiquidityStock>,
    private val getVolumes: suspend (String, LocalDate, LocalDate) -> List<DailyStockVolume>,
    private val cache: StockLiquidityCache,
    private val clock: Clock = Clock.systemUTC(),
    private val wait: suspend (CoroutineDuration) -> Unit = { delay(it) },
) {
    private val calendar = TradingSessionPolicy(clock)

    suspend fun run() {
        val eastern = clock.instant().atZone(TradingSessionPolicy.exchangeZone)
        val today = eastern.toLocalDate()
        var session = calendar.sessionAtOrAfter(today)?.let {
            if (eastern < it.close) it else calendar.sessionAtOrAfter(it.date.plusDays(1))
        } ?: return
        val start = session.open.with(refreshTime)
        if (eastern < start) {
            val budget = Duration.between(eastern, start).toKotlinDuration()
            withTimeoutOrNull(minOf(25.minutes, budget)) { refresh(session) }
        }
        while (true) {
            val untilRefresh = Duration.between(clock.instant(), session.open.with(refreshTime).toInstant())
            wait(untilRefresh.toKotlinDuration().coerceAtLeast(CoroutineDuration.ZERO))
            cache.clear()
            val loaded = mutableSetOf<UUID>()
            for (pass in 1..6) {
                val remaining = Duration.between(clock.instant(), session.close.toInstant()).toKotlinDuration()
                if (remaining <= CoroutineDuration.ZERO) break
                val complete = withTimeoutOrNull(minOf(25.minutes, remaining)) { refresh(session, loaded) }
                if (complete == true) break
                if (pass < 6) wait(30.minutes)
            }
            session = calendar.sessionAtOrAfter(session.date.plusDays(1)) ?: return
        }
    }

    internal suspend fun refresh(session: RegularSession, loaded: MutableSet<UUID> = mutableSetOf()): Boolean {
        val previous = calendar.previousSessions(session.date, ADTV_SESSIONS)
        if (previous.size != ADTV_SESSIONS || previous.last().close.toInstant() > clock.instant()) return false
        val stocks = attempt("active stock catalog") { loadStocks().filter { it.asset.isSupported() } } ?: return false
        val pending = stocks.filter { it.asset.id !in loaded }
        if (pending.isEmpty()) return true
        for ((ticker, listings) in pending.groupBy { normalizeTiingoTicker(it.asset.ticker) }) {
            currentCoroutineContext().ensureActive()
            val history = attempt("historical volume for $ticker") {
                retry { getVolumes(ticker, session.date.minusDays(45), session.date.minusDays(1)) }
            } ?: continue
            for ((asset, step) in listings) {
                val limit = attempt("limit for ${asset.id}") {
                    calculateStockLiquidity(
                        history, previous, session.date, step, clock.instant(),
                    )
                } ?: continue
                currentCoroutineContext().ensureActive()
                cache.store(asset.id, limit)
                loaded.add(asset.id)
            }
        }
        logger.info("Stock liquidity refresh for {} finished (ready={}, supported={})",
            session.date, stocks.count { it.asset.id in loaded }, stocks.size)
        return pending.all { it.asset.id in loaded }
    }

    private suspend fun <T> retry(request: suspend () -> T): T {
        for (attempt in 1..2) {
            try {
                return request()
            } catch (failure: TiingoException) {
                if (!failure.retryable) throw failure
                wait(maxOf((1 shl attempt).seconds, failure.retryAfter ?: CoroutineDuration.ZERO))
            }
        }
        return request()
    }

    private suspend fun <T> attempt(operation: String, action: suspend () -> T): T? = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        logger.warn("Stock liquidity refresh failed for {} ({})", operation, failure.javaClass.simpleName)
        null
    }

    private companion object {
        val logger = LoggerFactory.getLogger(StockLiquidityRefresh::class.java)
        val refreshTime: LocalTime = LocalTime.of(7, 0)
    }
}
