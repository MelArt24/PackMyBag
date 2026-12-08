package com.am24.packmybag.presentation.history

import com.am24.packmybag.domain.AssetHistory
import com.am24.packmybag.domain.AssetPeriod
import com.am24.packmybag.domain.HistoryTime
import com.am24.packmybag.domain.ObservationType
import com.am24.packmybag.domain.Portfolio
import com.am24.packmybag.domain.PortfolioHistory
import com.am24.packmybag.domain.ValuationStatus
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

internal val exchangeZone: ZoneId = ZoneId.of("America/New_York")
// Older Android time-zone databases use the legacy IANA spelling.
internal val kyivZone: ZoneId = try {
    ZoneId.of("Europe/Kyiv")
} catch (_: java.time.zone.ZoneRulesException) {
    ZoneId.of("Europe/Kiev")
}

private val shortDate = DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val shortTime = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val detailedTime = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss z", Locale.US)

internal enum class HistorySeriesStyle { Regular, Stale, Initial, Live, StaleLive }

internal data class HistoryChartPoint(
    val x: Int,
    val value: BigDecimal,
    val axisLabel: String,
    val markerLabel: String,
)

internal data class HistorySeries(
    val style: HistorySeriesStyle,
    val points: List<HistoryChartPoint>,
)

internal data class HistoryChartData(
    val series: List<HistorySeries>,
    val description: String,
    val valuationNotes: List<String> = emptyList(),
)

internal fun AssetHistory.toChart(): HistoryChartData {
    val singleSession = period == AssetPeriod.DAY
    val series = mutableListOf<MutableList<HistoryChartPoint>>()
    var previous: Instant? = null
    points.forEachIndexed { index, point ->
        val time = point.time
        val label = when (time) {
            is HistoryTime.Timestamp -> {
                val local = time.instant.atZone(exchangeZone)
                val cadence = if (singleSession) 5L else 60L
                val last = previous
                if (last != null && (last.atZone(exchangeZone).toLocalDate() != local.toLocalDate() ||
                        Duration.between(last, time.instant) > Duration.ofMinutes(cadence))) {
                    series.add(mutableListOf())
                }
                previous = time.instant
                if (singleSession) shortTime.format(local) to detailedTime.format(local)
                else "${shortDate.format(local)} ${shortTime.format(local)}" to detailedTime.format(local)
            }
            is HistoryTime.SessionDate -> shortDate.format(time.date) to "${time.date} · Exchange session"
            is HistoryTime.SnapshotDate -> error("Asset history has no portfolio snapshots")
        }
        if (series.isEmpty()) series.add(mutableListOf())
        series.last().add(HistoryChartPoint(index, point.priceUsd, label.first, label.second))
    }
    val session = if (singleSession) previous?.atZone(exchangeZone)?.toLocalDate()?.let { " · Session $it" }.orEmpty() else ""
    return HistoryChartData(
        series.map { HistorySeries(HistorySeriesStyle.Regular, it) },
        "Raw close · America/New_York$session\nEven spacing between available observations",
    )
}

internal fun PortfolioHistory.withLivePortfolio(portfolio: Portfolio?): PortfolioHistory {
    if (portfolio == null || portfolio.simulationId != simulationId) return this
    val previous = points.lastOrNull()?.takeIf { it.type == ObservationType.LIVE } ?: return this
    val previousInstant = (previous.time as? HistoryTime.Timestamp)?.instant ?: return this
    val instant = try {
        Instant.parse(portfolio.valuedAt)
    } catch (_: DateTimeParseException) {
        return this
    }
    if (!instant.isAfter(previousInstant) || instant.kyivDate() != previousInstant.kyivDate()) return this
    return copy(points = points.dropLast(1) + previous.copy(
        time = HistoryTime.Timestamp(instant),
        totalValueUsd = portfolio.totalValueUsd,
        valuationStatus = portfolio.valuationStatus,
    ))
}

internal fun Instant.kyivDate(): LocalDate = atZone(kyivZone).toLocalDate()

internal fun PortfolioHistory.toChart(): HistoryChartData {
    val series = mutableListOf<HistorySeries>()
    val historical = mutableListOf<HistoryChartPoint>()
    var previousSnapshot: LocalDate? = null
    fun finishSegment() {
        if (historical.isNotEmpty()) {
            series += HistorySeries(HistorySeriesStyle.Regular, historical.toList())
            historical.clear()
        }
    }

    points.forEachIndexed { index, observation ->
        val time = observation.time
        val date = when (time) {
            is HistoryTime.Timestamp -> time.instant.kyivDate()
            is HistoryTime.SnapshotDate -> time.date
            is HistoryTime.SessionDate -> error("Portfolio history has no exchange session dates")
        }
        val value = observation.totalValueUsd
        val stale = observation.valuationStatus == ValuationStatus.STALE_QUOTES
        val label = when (time) {
            is HistoryTime.Timestamp -> detailedTime.format(time.instant.atZone(kyivZone))
            else -> date.toString()
        }
        val type = when (observation.type) {
            ObservationType.INITIAL -> "Initial"
            ObservationType.HISTORICAL -> "Snapshot"
            ObservationType.LIVE -> "Live"
        }
        if (observation.type != ObservationType.HISTORICAL || stale || value == null ||
            observation.valuationStatus == ValuationStatus.UNAVAILABLE || previousSnapshot?.plusDays(1) != date) {
            finishSegment()
        }
        if (value != null && observation.valuationStatus != ValuationStatus.UNAVAILABLE) {
            val suffix = if (stale) " · Stale quotes" else ""
            val point = HistoryChartPoint(index, value, shortDate.format(date), "$type · $label$suffix")
            when {
                observation.type == ObservationType.INITIAL -> series += HistorySeries(HistorySeriesStyle.Initial, listOf(point))
                observation.type == ObservationType.LIVE -> series += HistorySeries(
                    if (stale) HistorySeriesStyle.StaleLive else HistorySeriesStyle.Live, listOf(point),
                )
                stale -> series += HistorySeries(HistorySeriesStyle.Stale, listOf(point))
                else -> historical += point
            }
        }
        previousSnapshot = date.takeIf {
            observation.type == ObservationType.HISTORICAL && value != null &&
                observation.valuationStatus == ValuationStatus.COMPLETE
        }
    }
    finishSegment()
    val notes = buildList {
        if (points.any { it.valuationStatus == ValuationStatus.STALE_QUOTES }) add("Amber points use stale quotes")
        if (points.any { it.totalValueUsd == null || it.valuationStatus == ValuationStatus.UNAVAILABLE }) {
            add("Some valuations are unavailable")
        }
        if (points.any { it.type == ObservationType.LIVE && it.totalValueUsd == null }) add("Live valuation unavailable")
    }
    return HistoryChartData(
        series,
        "Europe/Kyiv · Even spacing by observation\nInitial and live values are shown as separate points",
        notes,
    )
}
