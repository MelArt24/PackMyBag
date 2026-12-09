package com.am24.packmybag.progression

import com.am24.packmybag.domain.*
import com.am24.packmybag.presentation.PortfolioScope
import com.am24.packmybag.presentation.history.AssetHistoryKey
import com.am24.packmybag.presentation.history.ChartHistoryState
import com.am24.packmybag.presentation.history.toChart
import com.am24.packmybag.presentation.progression.canReportYearHistory
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YearHistoryEligibilityTest {
    private val id = UUID.fromString("607b2939-a462-4ec6-80b1-77917fcc9ecb")
    private val owner = PortfolioScope("session", "simulation")
    private val request = AssetHistoryKey(owner, id.toString(), AssetPeriod.YEAR)
    private val stock = CatalogAsset(id, "STOCK", "TEST", "Test", "NASDAQ", "USD", "share", BigDecimal.ONE)
    private val year = AssetHistory(id.toString(), "TEST", AssetPeriod.YEAR, "1D", "RAW_CLOSE",
        "TIINGO", Instant.EPOCH, listOf(AssetHistoryPoint(HistoryTime.SessionDate(LocalDate.EPOCH), BigDecimal.TEN)))
    private val success = ChartHistoryState(request, year, loading = false)

    @Test
    fun requiresEligibleAssetAndVisibleYearChart() {
        assertTrue(canReportYearHistory(request, success, stock, year.toChart(), visible = true))
        assertFalse(canReportYearHistory(request, success, stock, year.toChart(), visible = false))
        assertFalse(canReportYearHistory(request, success, stock.copy(marketCode = "OTHER"), year.toChart(), true))
        assertFalse(canReportYearHistory(request, success, stock.copy(quoteCurrency = "EUR"), year.toChart(), true))
        assertFalse(canReportYearHistory(request, success, null, year.toChart(), true))
        assertFalse(canReportYearHistory(request.copy(period = AssetPeriod.MONTH), success, stock, year.toChart(), true))
    }

    @Test
    fun rejectsEmptyFailedLoadingAndObsoleteResponses() {
        val empty = year.copy(points = emptyList())
        val unusable = year.copy(points = year.points.map { it.copy(priceUsd = BigDecimal.ZERO) })
        assertFalse(canReportYearHistory(request, success.copy(data = empty), stock, empty.toChart(), true))
        assertFalse(canReportYearHistory(request, success.copy(data = unusable), stock, unusable.toChart(), true))
        assertFalse(canReportYearHistory(request, success.copy(problem = HistoryProblem.Connection), stock, year.toChart(), true))
        assertFalse(canReportYearHistory(request, success.copy(loading = true), stock, year.toChart(), true))
        assertFalse(canReportYearHistory(request, success.copy(key = request.copy(assetId = "old")), stock, year.toChart(), true))
        assertFalse(canReportYearHistory(request, success.copy(data = year.copy(assetId = "old")), stock, year.toChart(), true))
    }
}
