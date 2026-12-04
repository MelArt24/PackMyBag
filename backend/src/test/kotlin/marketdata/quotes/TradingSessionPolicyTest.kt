package com.am24.marketdata.quotes

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

class TradingSessionPolicyTest {
    @Test
    fun regularSessionIncludesOpeningAndExcludesClosing() {
        assertStatus(TradingSessionStatus.CLOSED, "2026-12-03T14:29:59.999999999Z")
        assertStatus(TradingSessionStatus.OPEN, "2026-12-03T14:30:00Z")
        assertStatus(TradingSessionStatus.OPEN, "2026-12-03T17:00:00Z")
        assertStatus(TradingSessionStatus.OPEN, "2026-12-03T20:59:59.999999999Z")
        assertStatus(TradingSessionStatus.CLOSED, "2026-12-03T21:00:00Z")
        assertStatus(TradingSessionStatus.CLOSED, "2026-12-03T23:00:00Z")
    }

    @Test
    fun closesOnWeekendsAndExchangeHolidays() {
        assertStatus(TradingSessionStatus.CLOSED, "2026-12-05T16:00:00Z") // Saturday
        assertStatus(TradingSessionStatus.CLOSED, "2026-12-06T16:00:00Z") // Sunday
        assertStatus(TradingSessionStatus.CLOSED, "2026-04-03T16:00:00Z") // Good Friday
        assertStatus(TradingSessionStatus.CLOSED, "2027-06-18T16:00:00Z") // Juneteenth observed
        assertStatus(TradingSessionStatus.CLOSED, "2027-12-24T16:00:00Z") // Christmas observed
        assertStatus(TradingSessionStatus.OPEN, "2027-12-31T16:00:00Z")
    }

    @Test
    fun closesAtOneEasternOnScheduledEarlyClosureDates() {
        for (date in listOf("2026-11-27", "2026-12-24", "2027-11-26")) {
            assertStatus(TradingSessionStatus.OPEN, "${date}T17:59:59.999999999Z")
            assertStatus(TradingSessionStatus.CLOSED, "${date}T18:00:00Z")
        }
    }

    @Test
    fun openingTracksSpringAndFallDaylightSavingTransitions() {
        assertStatus(TradingSessionStatus.CLOSED, "2026-03-06T13:30:00Z")
        assertStatus(TradingSessionStatus.OPEN, "2026-03-09T13:30:00Z")
        assertStatus(TradingSessionStatus.OPEN, "2026-10-30T13:30:00Z")
        assertStatus(TradingSessionStatus.CLOSED, "2026-11-02T13:30:00Z")
    }

    @Test
    fun reportsCalendarAvailabilityUsingTheExchangeDate() {
        assertStatus(TradingSessionStatus.CALENDAR_UNAVAILABLE, "2025-12-31T17:00:00Z")
        assertStatus(TradingSessionStatus.CLOSED, "2028-01-01T01:00:00Z")
        assertStatus(TradingSessionStatus.CALENDAR_UNAVAILABLE, "2028-01-03T17:00:00Z")
    }

    private fun assertStatus(expected: TradingSessionStatus, utc: String) {
        val clock = Clock.fixed(Instant.parse(utc), ZoneOffset.UTC)
        assertEquals(expected, TradingSessionPolicy(clock).currentStatus(), utc)
    }
}
