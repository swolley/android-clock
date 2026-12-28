package it.sveglialuoghi.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WorldClockTest {
    private val rome = ZoneId.of("Europe/Rome")
    private fun diff(at: String, zone: String) = zoneDifference(Instant.parse(at), rome, ZoneId.of(zone))

    @Test fun halfHourOffsetsAndOtherDays() {
        assertEquals(ZoneDifference(270, 0), diff("2026-12-28T11:00:00Z", "Asia/Kolkata"))
        assertEquals(ZoneDifference(480, 1), diff("2026-12-28T17:00:00Z", "Asia/Tokyo"))
        assertEquals(ZoneDifference(-540, -1), diff("2026-12-28T03:00:00Z", "America/Los_Angeles"))
        assertEquals(ZoneDifference(0, 0), diff("2026-12-28T03:00:00Z", "Europe/Paris"))
    }

    @Test fun followsDaylightSaving() {
        assertEquals(480, diff("2026-12-28T10:00:00Z", "Asia/Tokyo").minutes)
        assertEquals(420, diff("2026-07-28T10:00:00Z", "Asia/Tokyo").minutes)
    }
}
