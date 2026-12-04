package com.am24.marketdata.quotes

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val easternTime = ZoneId.of("America/New_York")
private val overnightStart = LocalTime.of(20, 0)

internal data class PreviousClose(
    val priceUsd: BigDecimal,
    val date: LocalDate
)

internal fun PreviousClose.isValidAt(quotedAt: Instant): Boolean {
    val eastern = quotedAt.atZone(easternTime)
    // Tiingo switches to the current day's official close at 8 p.m. Eastern.
    val date = eastern.toLocalDate()
    val latestCloseDate = if (eastern.toLocalTime() < overnightStart) date.minusDays(1) else date
    return priceUsd.signum() > 0 && this.date <= latestCloseDate
}
