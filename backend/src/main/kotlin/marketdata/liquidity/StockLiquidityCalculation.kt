package com.am24.marketdata.liquidity

import com.am24.marketdata.quotes.TradingSessionPolicy.RegularSession
import com.am24.marketdata.tiingo.DailyStockVolume
import com.am24.trading.remainingPurchaseAllowance
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

internal const val ADTV_SESSIONS = 20

internal fun calculateStockLiquidity(
    history: List<DailyStockVolume>,
    previousSessions: List<RegularSession>,
    target: LocalDate,
    quantityStep: BigDecimal,
    now: Instant,
): StockLiquidityLimit {
    require(previousSessions.size == ADTV_SESSIONS && previousSessions.all { it.close.toInstant() <= now })
    require(previousSessions.last().date < target)
    val records = history.filter { it.date < target }.groupBy(DailyStockVolume::date)
        .toSortedMap()
        .mapValues { (_, values) ->
            val record = values.first()
            require(values.all {
                it.volume == record.volume && it.adjustedVolume == record.adjustedVolume &&
                    it.splitFactor.compareTo(record.splitFactor) == 0
            }) { "Conflicting historical volume records" }
            record
        }
    var laterSplits = BigDecimal.ONE
    var total = BigDecimal.ZERO
    val expectedDates = previousSessions.mapTo(hashSetOf(), RegularSession::date)
    require(records.keys.none { it >= previousSessions.first().date && it !in expectedDates }) {
        "Historical volume contains a non-session date"
    }
    for (session in previousSessions.asReversed()) {
        val record = requireNotNull(records[session.date]) { "Missing historical volume session" }
        require(record.volume >= 0 && record.adjustedVolume >= 0 && record.splitFactor.signum() > 0)
        val throughPreviousClose = record.volume.toBigDecimal().multiply(laterSplits)
        val adjusted = record.adjustedVolume.toBigDecimal()
        // Tiingo publishes adjusted volume as whole shares. Allow less than one share of quantization.
        require(adjusted.subtract(throughPreviousClose).abs() < BigDecimal.ONE) {
            "Adjusted volume does not match the EOD share denomination"
        }
        total += adjusted
        // Ex-date volume is already traded in the new share denomination.
        laterSplits = laterSplits.multiply(record.splitFactor)
    }
    require(total.signum() > 0) { "ADTV must be positive" }
    val adtv = total.divide(ADTV_SESSIONS.toBigDecimal())
    return StockLiquidityLimit(
        adtv, remainingPurchaseAllowance(adtv, BigDecimal.ZERO, quantityStep),
        target, previousSessions.first().date, previousSessions.last().date, now,
    )
}

