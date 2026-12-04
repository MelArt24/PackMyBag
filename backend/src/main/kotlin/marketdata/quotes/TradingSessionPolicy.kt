package com.am24.marketdata.quotes

import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal enum class TradingSessionStatus { OPEN, CLOSED, CALENDAR_UNAVAILABLE }

/** Regular sessions for supported US-listed stocks and ETFs. */
internal class TradingSessionPolicy(private val clock: Clock = Clock.systemUTC()) {
    fun currentStatus(): TradingSessionStatus {
        val eastern = clock.instant().atZone(exchangeZone)
        val date = eastern.toLocalDate()
        if (date.year !in 2026..2027) return TradingSessionStatus.CALENDAR_UNAVAILABLE
        if (date.dayOfWeek in weekend || date in holidays) return TradingSessionStatus.CLOSED

        val time = eastern.toLocalTime()
        val close = if (date in earlyClosures) earlyClose else regularClose
        return if (time >= opening && time < close) TradingSessionStatus.OPEN else TradingSessionStatus.CLOSED
    }

    private companion object {
        val exchangeZone: ZoneId = ZoneId.of("America/New_York")
        val opening: LocalTime = LocalTime.of(9, 30)
        val regularClose: LocalTime = LocalTime.of(16, 0)
        val earlyClose: LocalTime = LocalTime.of(13, 0)
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        val holidays = setOf(
            LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 1, 19),
            LocalDate.of(2026, 2, 16),
            LocalDate.of(2026, 4, 3),
            LocalDate.of(2026, 5, 25),
            LocalDate.of(2026, 6, 19),
            LocalDate.of(2026, 7, 3),
            LocalDate.of(2026, 9, 7),
            LocalDate.of(2026, 11, 26),
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2027, 1, 1),
            LocalDate.of(2027, 1, 18),
            LocalDate.of(2027, 2, 15),
            LocalDate.of(2027, 3, 26),
            LocalDate.of(2027, 5, 31),
            LocalDate.of(2027, 6, 18),
            LocalDate.of(2027, 7, 5),
            LocalDate.of(2027, 9, 6),
            LocalDate.of(2027, 11, 25),
            LocalDate.of(2027, 12, 24),
        )

        val earlyClosures = setOf(
            LocalDate.of(2026, 11, 27),
            LocalDate.of(2026, 12, 24),
            LocalDate.of(2027, 11, 26),
        )
    }
}
