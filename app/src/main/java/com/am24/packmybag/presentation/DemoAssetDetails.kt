package com.am24.packmybag.presentation

import com.am24.packmybag.R
import kotlin.math.PI
import kotlin.math.sin

internal enum class AssetPeriod(
    val labelRes: Int,
    val startLabelRes: Int,
    val middleLabelRes: Int,
    val demoChange: Double,
) {
    DAY(R.string.period_day, R.string.chart_day_start, R.string.chart_day_middle, 0.032),
    WEEK(R.string.period_week, R.string.chart_week_start, R.string.chart_week_middle, -0.018),
    MONTH(R.string.period_month, R.string.chart_month_start, R.string.chart_month_middle, 0.084),
    YEAR(R.string.period_year, R.string.chart_year_start, R.string.chart_year_middle, 0.246)
}

// Synthetic prices, not market history. All periods end at the catalog's demo price.
internal fun demoPriceHistory(priceUsdCents: Long, period: AssetPeriod): List<Double> {
    require(priceUsdCents > 0)
    val latest = priceUsdCents / 100.0
    val start = latest / (1.0 + period.demoChange)
    return List(41) { index ->
        val progress = index / 40.0
        when (index) {
            0 -> start
            40 -> latest
            else -> {
                val trend = start + (latest - start) * progress
                val wave = sin(progress * PI) *
                    (sin(progress * PI * 8) + 0.45 * sin(progress * PI * 19))
                trend + latest * (0.008 + period.ordinal * 0.005) * wave
            }
        }
    }
}

internal fun historyChangePercent(history: List<Double>): Double =
    (history.last() / history.first() - 1.0) * 100.0

internal data class DemoAssetMetric(val labelRes: Int, val value: String)

internal data class DemoAssetStatistics(
    val trading: List<DemoAssetMetric>,
    val additional: List<DemoAssetMetric>,
)

internal fun demoAssetStatistics(
    category: String,
    priceUsdCents: Long,
    money: (Double) -> String,
): DemoAssetStatistics {
    val day = demoPriceHistory(priceUsdCents, AssetPeriod.DAY)
    val year = demoPriceHistory(priceUsdCents, AssetPeriod.YEAR)
    val price = priceUsdCents / 100.0
    val trading = mutableListOf(
        DemoAssetMetric(R.string.metric_open, money(day.first())),
        DemoAssetMetric(R.string.metric_previous_close, money(price / 1.025)),
        DemoAssetMetric(R.string.metric_day_low, money(day.min())),
        DemoAssetMetric(R.string.metric_day_high, money(day.max()))
    )
    // Volume has a different meaning per market; do not invent a consolidated FX/metal volume.
    if (category == "stocks" || category == "etf") {
        trading += DemoAssetMetric(R.string.metric_volume_shares, "8.4M")
        trading += DemoAssetMetric(R.string.metric_average_volume, "7.1M")
    } else if (category == "crypto") {
        trading += DemoAssetMetric(R.string.metric_volume_24h, "$1.25B")
    }
    val yearRange = listOf(
        DemoAssetMetric(R.string.metric_year_low, money(minOf(year.min(), day.min()))),
        DemoAssetMetric(R.string.metric_year_high, money(maxOf(year.max(), day.max())))
    )
    val additional = when (category) {
        "stocks" -> listOf(
            DemoAssetMetric(R.string.metric_market_cap, "$125.4B"),
            DemoAssetMetric(R.string.metric_pe_ratio, "24.8"),
            DemoAssetMetric(R.string.metric_dividend_yield, "1.20%")
        ) + yearRange
        "etf" -> listOf(
            DemoAssetMetric(R.string.metric_fund_assets, "$42.6B"),
            DemoAssetMetric(R.string.metric_expense_ratio, "0.15%")
        ) + yearRange
        "crypto" -> listOf(
            DemoAssetMetric(R.string.metric_market_cap, "$85.2B"),
            DemoAssetMetric(R.string.metric_circulating_supply, "18.5M")
        ) + yearRange
        else -> yearRange
    }
    return DemoAssetStatistics(trading, additional)
}
