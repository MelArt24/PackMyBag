package com.am24.marketdata.history

import com.am24.assets.CatalogAsset
import com.am24.marketdata.isSupportedStockMarket
import com.am24.marketdata.quotes.TradingSessionPolicy
import com.am24.marketdata.quotes.TradingSessionPolicy.Companion.exchangeZone
import com.am24.marketdata.tiingo.TiingoException
import com.am24.trading.PRICE_SCALE
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.RoundingMode.HALF_UP
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal class HistoricalPriceService(
    private val findActiveAsset: suspend (UUID) -> CatalogAsset?,
    private val fetchPrices: suspend (String, HistoryInterval, HistoryWindow) -> List<HistoricalPricePoint>,
    private val clock: Clock = Clock.systemUTC(),
    private val sessions: TradingSessionPolicy = TradingSessionPolicy(clock),
    private val cache: HistoricalPriceCache = HistoricalPriceCache(clock),
    private val timeout: Duration = 12.seconds,
) {
    suspend fun getHistory(assetId: UUID, periodValue: String): HistoricalPrices {
        val period = HistoricalPeriod.entries.firstOrNull { it.wireValue == periodValue }
            ?: throw HistoricalPriceException(HistoryFailure.INVALID_PERIOD)
        return withTimeoutOrNull(timeout) {
            val asset = findActiveAsset(assetId) ?: throw HistoricalPriceException(HistoryFailure.ASSET_NOT_FOUND)
            if (!asset.supportsAssetHistory()) {
                throw HistoricalPriceException(HistoryFailure.UNSUPPORTED_ASSET)
            }

            val now = clock.instant()
            val window = windowFor(period, now)
            val result = cache.getOrLoad(HistoricalCacheKey(assetId, asset.ticker, period, window)) {
                val rows = try {
                    fetchPrices(asset.ticker, period.interval, window)
                } catch (failure: TiingoException) {
                    val reason = if (failure.rateLimited) HistoryFailure.HISTORY_RATE_LIMITED
                        else HistoryFailure.HISTORY_PROVIDER_UNAVAILABLE
                    throw HistoricalPriceException(reason, failure.retryAfter, failure)
                }
                val fetchedAt = clock.instant()
                HistoricalPrices(assetId, asset.ticker, period, fetchedAt, validated(rows, period, window, fetchedAt))
            }
            // An in-flight response can cross a session boundary while waiting for Tiingo.
            if (window != windowFor(period, clock.instant())) {
                throw HistoricalPriceException(HistoryFailure.HISTORY_TIMEOUT)
            }
            result
        } ?: throw HistoricalPriceException(HistoryFailure.HISTORY_TIMEOUT)
    }

    private fun windowFor(period: HistoricalPeriod, now: Instant): HistoryWindow {
        val today = now.atZone(exchangeZone).toLocalDate()
        if (!sessions.covers(today)) calendarUnavailable()
        val session = sessions.sessionOn(today)
        fun previousDate(): LocalDate = sessions.previousSessions(today, 1).singleOrNull()?.date
            ?: calendarUnavailable()

        val window = when (period) {
            HistoricalPeriod.DAY -> {
                val date = if (session != null && now >= session.open.toInstant()) today else previousDate()
                HistoryWindow(date, date)
            }
            HistoricalPeriod.WEEK -> HistoryWindow(today.minusDays(6), today)
            HistoricalPeriod.MONTH, HistoricalPeriod.YEAR -> {
                val boundary = if (period == HistoricalPeriod.MONTH) today.minusMonths(1) else today.minusYears(1)
                val end = if (session != null && now >= session.close.toInstant()) today else previousDate()
                HistoryWindow(boundary.plusDays(1), end)
            }
        }
        if (!sessions.covers(window.start)) calendarUnavailable()
        return window
    }

    private fun validated(
        rows: List<HistoricalPricePoint>, period: HistoricalPeriod, window: HistoryWindow, now: Instant,
    ): List<HistoricalPricePoint> =
        if (period.interval == HistoryInterval.DAILY) {
            rows.filterIsInstance<HistoricalPricePoint.Daily>()
                .filter { point ->
                    point.sessionDate in window.start..window.end &&
                        sessions.sessionOn(point.sessionDate)?.let { it.close.toInstant() <= now } == true
                }
                .uniqueSorted { it.sessionDate }
                .mapNotNull { point -> point.priceUsd.normalizedPrice()?.let { point.copy(priceUsd = it) } }
        } else {
            rows.filterIsInstance<HistoricalPricePoint.Intraday>()
                .filter { point ->
                    val time = point.timestamp.atZone(exchangeZone)
                    time.toLocalDate() in window.start..window.end && point.timestamp <= now &&
                        sessions.sessionOn(time.toLocalDate())?.contains(time) == true
                }
                .uniqueSorted { it.timestamp }
                .mapNotNull { point -> point.priceUsd.normalizedPrice()?.let { point.copy(priceUsd = it) } }
        }

    private fun <P : HistoricalPricePoint, T : Comparable<T>> List<P>.uniqueSorted(coordinate: (P) -> T): List<P> =
        filter { it.priceUsd.signum() > 0 }.groupBy(coordinate).toSortedMap().values.mapNotNull { observations ->
            val first = observations.first()
            first.takeIf { observations.all { point -> point.priceUsd.compareTo(first.priceUsd) == 0 } }
        }

    private fun BigDecimal.normalizedPrice(): BigDecimal? =
        setScale(PRICE_SCALE, HALF_UP).takeIf { it.signum() > 0 && it.precision() <= 24 }

    private fun calendarUnavailable(): Nothing = throw HistoricalPriceException(HistoryFailure.CALENDAR_UNAVAILABLE)
}

internal fun CatalogAsset.supportsAssetHistory(): Boolean =
    typeCode == "STOCK" && isSupportedStockMarket(marketCode, quoteCurrency)
