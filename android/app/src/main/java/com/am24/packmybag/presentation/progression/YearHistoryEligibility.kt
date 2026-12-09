package com.am24.packmybag.presentation.progression

import com.am24.packmybag.domain.AssetHistory
import com.am24.packmybag.domain.AssetPeriod
import com.am24.packmybag.domain.CatalogAsset
import com.am24.packmybag.presentation.history.AssetHistoryKey
import com.am24.packmybag.presentation.history.ChartHistoryState
import com.am24.packmybag.presentation.history.HistoryChartData

internal fun canReportYearHistory(
    request: AssetHistoryKey,
    response: ChartHistoryState<AssetHistoryKey, AssetHistory>,
    asset: CatalogAsset?,
    plot: HistoryChartData?,
    visible: Boolean,
): Boolean {
    val history = response.data ?: return false
    return visible && request.period == AssetPeriod.YEAR && response.key == request &&
        !response.loading && response.problem == null &&
        history.assetId == request.assetId && history.period == request.period &&
        asset?.id?.toString() == request.assetId && asset.typeCode == "STOCK" &&
        asset.quoteCurrency == "USD" && asset.marketCode in setOf("NASDAQ", "NYSE") &&
        plot?.series.orEmpty().any { series ->
            series.points.any { it.value.signum() > 0 && it.value.toDouble().isFinite() }
        }
}
