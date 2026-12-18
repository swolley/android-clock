package it.sveglialuoghi.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleTest {
    private val zone = ZoneId.of("Europe/Rome")

    private fun at(s: String): ZonedDateTime = java.time.LocalDateTime.parse(s).atZone(zone)

    private fun alarm(
        hour: Int = 7,
        minute: Int = 0,
        repeat: Repeat = Repeat.Daily,
        enabled: Boolean = true,
        placeId: Long? = null,
        armedRing: Instant? = null,
        skippedRing: Instant? = null,
    ) = Alarm(
        id = 1, hour = hour, minute = minute, label = "", repeat = repeat, enabled = enabled,
        placeId = placeId, armedRing = armedRing, skippedRing = skippedRing,
        ringtoneUri = null, vibrate = true, gradualVolume = false, snoozeMinutes = 10,
    )

    @Test
    fun once_today_if_future_else_tomorrow() {
        val a = alarm(repeat = Repeat.Once)
        assertEquals(at("2026-12-18T07:00"), nextRing(a, at("2026-12-18T06:00"), true))
        assertEquals(at("2026-12-19T07:00"), nextRing(a, at("2026-12-18T08:00"), true))
    }

    @Test
    fun weekdays_skip_weekend() {
        val a = alarm(repeat = Repeat.Weekdays)
        assertEquals(at("2026-12-21T07:00"), nextRing(a, at("2026-12-18T08:00"), true))
    }

    @Test
    fun disabled_normal_alarm_never_rings() {
        assertNull(nextRing(alarm(enabled = false), at("2026-12-18T08:00"), true))
    }

    @Test
    fun skipped_ring_is_jumped() {
        val a = alarm(skippedRing = at("2026-12-19T07:00").toInstant())
        assertEquals(at("2026-12-20T07:00"), nextRing(a, at("2026-12-18T20:00"), true))
    }

    @Test
    fun place_alarm_with_proposals_on_rings_only_when_armed() {
        val now = at("2026-12-18T20:00")
        assertNull(nextRing(alarm(placeId = 1), now, true))
        val armed = at("2026-12-19T07:00")
        assertEquals(armed, nextRing(alarm(placeId = 1, armedRing = armed.toInstant()), now, true))
    }

    @Test
    fun place_alarm_with_proposals_off_behaves_normally() {
        assertEquals(at("2026-12-19T07:00"), nextRing(alarm(placeId = 1), at("2026-12-18T20:00"), false))
    }

    @Test
    fun armed_ring_survives_proposals_off() {
        val armed = at("2026-12-19T07:00")
        val a = alarm(placeId = 1, repeat = Repeat.Days(setOf(DayOfWeek.MONDAY)), armedRing = armed.toInstant())
        assertEquals(armed, nextRing(a, at("2026-12-18T20:00"), false))
    }

    @Test
    fun on_demand_rings_only_when_armed() {
        val now = at("2026-12-18T20:00")
        assertNull(nextRing(alarm(repeat = Repeat.OnDemand), now, false))
        val armed = at("2026-12-19T07:00")
        assertEquals(armed, nextRing(alarm(repeat = Repeat.OnDemand, armedRing = armed.toInstant()), now, false))
    }

    @Test
    fun past_armed_ring_is_ignored() {
        val a = alarm(repeat = Repeat.OnDemand, armedRing = at("2026-12-18T07:00").toInstant())
        assertNull(nextRing(a, at("2026-12-18T20:00"), true))
    }

    @Test
    fun earliest_of_armed_and_normal_wins() {
        val armed = at("2026-12-18T22:00")
        val a = alarm(placeId = 1, armedRing = armed.toInstant())
        assertEquals(armed, nextRing(a, at("2026-12-18T20:00"), false))
    }

    @Test
    fun scheduled_rings_on_demand_every_day() {
        val rings = scheduledRings(alarm(repeat = Repeat.OnDemand), at("2026-12-18T00:00"), at("2026-12-21T00:00"))
        assertEquals(3, rings.size)
    }

    @Test
    fun display_name_falls_back_to_default() {
        assertEquals("Sveglia", alarm().displayName("Sveglia"))
        assertEquals("Work", alarm().copy(label = "Work").displayName("Sveglia"))
        assertEquals("Sveglia", alarm().copy(label = "  ").displayName("Sveglia"))
    }

    @Test
    fun dst_spring_forward_rings_once() {
        val a = alarm(hour = 2, minute = 30)
        val next = nextRing(a, at("2027-03-27T20:00"), true)
        assertEquals(ZonedDateTime.parse("2027-03-28T03:30+02:00[Europe/Rome]"), next)
    }

    @Test
    fun dst_fall_back_no_double_ring() {
        val a = alarm(hour = 2, minute = 30)
        val now = at("2027-10-31T00:00")
        val rings = scheduledRings(a, now, now.plusDays(1))
        assertEquals(1, rings.count { it.toLocalDate() == java.time.LocalDate.of(2027, 10, 31) })
        assertEquals(ZonedDateTime.parse("2027-10-31T02:30+02:00[Europe/Rome]"), rings.single())
    }

    @Test
    fun weekly_skipped_ring_finds_following_week() {
        val a = alarm(repeat = Repeat.Days(setOf(DayOfWeek.MONDAY)), skippedRing = at("2026-12-28T07:00").toInstant())
        assertEquals(at("2027-01-04T07:00"), nextRing(a, at("2026-12-21T08:00"), true))
    }
}
