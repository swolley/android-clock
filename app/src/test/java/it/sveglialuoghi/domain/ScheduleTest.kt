package it.sveglialuoghi.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertEquals(at("2026-12-18T07:00"), nextRing(a, at("2026-12-18T06:00")))
        assertEquals(at("2026-12-19T07:00"), nextRing(a, at("2026-12-18T08:00")))
    }

    @Test
    fun weekdays_skip_weekend() {
        val a = alarm(repeat = Repeat.Weekdays)
        assertEquals(at("2026-12-21T07:00"), nextRing(a, at("2026-12-18T08:00")))
    }

    @Test
    fun disabled_normal_alarm_never_rings() {
        assertNull(nextRing(alarm(enabled = false), at("2026-12-18T08:00")))
    }

    @Test
    fun skipped_ring_is_jumped() {
        val a = alarm(skippedRing = at("2026-12-19T07:00").toInstant())
        assertEquals(at("2026-12-20T07:00"), nextRing(a, at("2026-12-18T20:00")))
    }

    @Test
    fun enabled_place_alarm_rings_on_its_days_like_a_normal_alarm() {
        val now = at("2026-12-18T20:00")
        assertEquals(at("2026-12-19T07:00"), nextRing(alarm(placeId = 1), now))
        assertNull(nextRing(alarm(placeId = 1, enabled = false), now))
    }

    @Test
    fun armed_ring_is_ignored() {
        // Left by an older version: no longer read.
        val a = alarm(placeId = 1, enabled = false, armedRing = at("2026-12-19T07:00").toInstant())
        assertNull(nextRing(a, at("2026-12-18T20:00")))
    }

    @Test
    fun past_skip_is_ignored() {
        val a = alarm(skippedRing = at("2026-12-18T07:00").toInstant())
        assertEquals(at("2026-12-19T07:00"), nextRing(a, at("2026-12-18T20:00")))
    }

    @Test
    fun after_the_skipped_ring_the_alarm_rings_again() {
        val skipped = at("2026-12-19T07:00")
        val a = alarm(skippedRing = skipped.toInstant())
        assertEquals(at("2026-12-20T07:00"), nextRing(a, at("2026-12-18T20:00")))
        // Once the skipped time has passed, the next day rings normally.
        assertEquals(at("2026-12-20T07:00"), nextRing(a, at("2026-12-19T07:30")))
        assertEquals(at("2026-12-21T07:00"), nextRing(a, at("2026-12-20T07:30")))
    }

    @Test
    fun once_alarm_switches_off_after_ring_place_linked_or_not() {
        assertFalse(alarm(repeat = Repeat.Once).afterRing().enabled)
        assertFalse(alarm(repeat = Repeat.Once, placeId = 1).afterRing().enabled)
    }

    @Test
    fun repeating_alarm_stays_on_after_ring_place_linked_or_not() {
        assertTrue(alarm().afterRing().enabled)
        assertTrue(alarm(placeId = 1, repeat = Repeat.Days(setOf(DayOfWeek.SUNDAY))).afterRing().enabled)
    }

    @Test
    fun skip_next_only_for_enabled_repeating_alarms() {
        assertTrue(alarm().canSkipNext())
        assertTrue(alarm(placeId = 1).canSkipNext())
        assertFalse(alarm(repeat = Repeat.Once).canSkipNext())
        assertFalse(alarm(enabled = false).canSkipNext())
    }

    @Test
    fun pending_skip_only_while_in_the_future() {
        val ring = at("2026-12-19T07:00").toInstant()
        assertEquals(ring, alarm(skippedRing = ring).pendingSkip(at("2026-12-18T20:00")))
        assertNull(alarm(skippedRing = ring).pendingSkip(at("2026-12-19T07:00")))
        assertNull(alarm().pendingSkip(at("2026-12-18T20:00")))
    }

    @Test
    fun day_chips_map_to_repeat() {
        assertEquals(Repeat.Once, repeatForDays(emptySet()))
        assertEquals(Repeat.Daily, repeatForDays(DayOfWeek.entries.toSet()))
        val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)
        assertEquals(Repeat.Weekdays, repeatForDays(weekdays))
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        assertEquals(Repeat.Days(weekend), repeatForDays(weekend))
        assertEquals(Repeat.Days(setOf(DayOfWeek.MONDAY)), repeatForDays(setOf(DayOfWeek.MONDAY)))
    }

    @Test
    fun day_chips_round_trip() {
        for (r in listOf(Repeat.Once, Repeat.Daily, Repeat.Weekdays, Repeat.Days(setOf(DayOfWeek.SUNDAY)))) {
            assertEquals(r, repeatForDays(daysOf(r)))
        }
        assertEquals(DayOfWeek.entries.toSet(), daysOf(Repeat.OnDemand))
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
        val next = nextRing(a, at("2027-03-27T20:00"))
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
        assertEquals(at("2027-01-04T07:00"), nextRing(a, at("2026-12-21T08:00")))
    }
}
