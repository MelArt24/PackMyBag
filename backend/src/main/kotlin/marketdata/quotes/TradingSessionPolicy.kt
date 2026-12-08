package com.am24.marketdata.quotes

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal enum class TradingSessionStatus { OPEN, CLOSED, CALENDAR_UNAVAILABLE }

/** Regular sessions for supported US-listed stocks and ETFs. */
internal class TradingSessionPolicy(private val clock: Clock = Clock.systemUTC()) {
    fun currentStatus(at: Instant = clock.instant()): TradingSessionStatus {
        val eastern = at.atZone(exchangeZone)
        val date = eastern.toLocalDate()
        if (date.year !in 2026..2027) return TradingSessionStatus.CALENDAR_UNAVAILABLE
        val session = sessionOn(date) ?: return TradingSessionStatus.CLOSED
        return if (session.contains(eastern)) {
            TradingSessionStatus.OPEN
        } else {
            TradingSessionStatus.CLOSED
        }
    }

    fun sessionOn(date: LocalDate): RegularSession? {
        if (!covers(date) || date.dayOfWeek in weekend || date in holidays) return null
        val close = if (date in earlyClosures) earlyClose else regularClose
        return RegularSession(date, date.atTime(opening).atZone(exchangeZone), date.atTime(close).atZone(exchangeZone))
    }

    fun covers(date: LocalDate): Boolean = date in firstCalendarDate..lastCalendarDate

    fun sessionAtOrAfter(date: LocalDate): RegularSession? {
        var candidate = date
        while (candidate in firstCalendarDate..lastCalendarDate) {
            sessionOn(candidate)?.let { return it }
            candidate = candidate.plusDays(1)
        }
        return null
    }

    fun previousSessions(target: LocalDate, count: Int): List<RegularSession> =
        generateSequence(target.minusDays(1)) { it.minusDays(1) }
            .takeWhile { it in firstCalendarDate..lastCalendarDate }
            .mapNotNull(::sessionOn)
            .take(count)
            .toList()
            .asReversed()

    internal data class RegularSession(
        val date: LocalDate,
        val open: ZonedDateTime,
        val close: ZonedDateTime
    ) {
        fun contains(time: ZonedDateTime): Boolean = time in open..<close
    }

    companion object {
        val exchangeZone: ZoneId = ZoneId.of("America/New_York")
        private val firstCalendarDate = LocalDate.of(2025, 11, 1)
        private val lastCalendarDate = LocalDate.of(2027, 12, 31)
        private val opening: LocalTime = LocalTime.of(9, 30)
        private val regularClose: LocalTime = LocalTime.of(16, 0)
        private val earlyClose: LocalTime = LocalTime.of(13, 0)
        private val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

        private val holidays = setOf(
            LocalDate.of(2025, 11, 27),
            LocalDate.of(2025, 12, 25),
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

        private val earlyClosures = setOf(
            LocalDate.of(2025, 11, 28),
            LocalDate.of(2025, 12, 24),
            LocalDate.of(2026, 11, 27),
            LocalDate.of(2026, 12, 24),
            LocalDate.of(2027, 11, 26),
        )
    }
}
