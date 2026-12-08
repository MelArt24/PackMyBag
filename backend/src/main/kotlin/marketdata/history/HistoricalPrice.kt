package com.am24.marketdata.history

import com.am24.marketdata.MarketDataSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

internal enum class HistoryInterval(val wireValue: String) {
    FIVE_MINUTES("5min"),
    SIXTY_MINUTES("60min"),
    DAILY("daily"),
}

internal enum class HistoricalPeriod(
    val wireValue: String,
    val interval: HistoryInterval,
    val ttl: Duration
) {
    DAY("1D", HistoryInterval.FIVE_MINUTES, 5.minutes),
    WEEK("1W", HistoryInterval.SIXTY_MINUTES, 60.minutes),
    MONTH("1M", HistoryInterval.DAILY, 24.hours),
    YEAR("1Y", HistoryInterval.DAILY, 24.hours),
}

internal data class HistoryWindow(val start: LocalDate, val end: LocalDate)

internal sealed interface HistoricalPricePoint {
    val priceUsd: BigDecimal

    data class Intraday(
        val timestamp: Instant,
        override val priceUsd: BigDecimal
    ) : HistoricalPricePoint

    data class Daily(
        val sessionDate: LocalDate,
        override val priceUsd: BigDecimal
    ) : HistoricalPricePoint
}

internal data class HistoricalPrices(
    val assetId: UUID,
    val ticker: String,
    val period: HistoricalPeriod,
    val fetchedAt: Instant,
    val points: List<HistoricalPricePoint>,
) {
    val interval get() = period.interval
    val source get() = MarketDataSource.TIINGO
    val priceBasis get() = "RAW_CLOSE"
}

internal enum class HistoryFailure {
    INVALID_PERIOD,
    ASSET_NOT_FOUND,
    UNSUPPORTED_ASSET,
    CALENDAR_UNAVAILABLE,
    HISTORY_PROVIDER_UNAVAILABLE,
    HISTORY_RATE_LIMITED,
    HISTORY_TIMEOUT,
    HISTORY_BUSY,
}

internal class HistoricalPriceException(
    val reason: HistoryFailure,
    val retryAfter: Duration? = null,
    cause: Throwable? = null,
) : RuntimeException(reason.name, cause)
