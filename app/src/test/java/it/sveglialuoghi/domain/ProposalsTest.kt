package it.sveglialuoghi.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProposalsTest {
    private val zone = ZoneId.of("Europe/Rome")
    private fun at(s: String): ZonedDateTime = LocalDateTime.parse(s).atZone(zone)

    private val home = Place(1, "Casa", 45.0, 9.0, 300)
    private val office = Place(2, "Ufficio", 45.0005, 9.0, 300)
    private val point = GeoPoint(45.0, 9.0)

    private fun alarm(
        id: Long = 1,
        enabled: Boolean = false,
        skippedRing: Instant? = null,
        hour: Int = 8,
        minute: Int = 0,
        repeat: Repeat = Repeat.Daily,
        placeId: Long? = 1,
        armedRing: Instant? = null,
    ) = Alarm(
        id = id, hour = hour, minute = minute, label = "", repeat = repeat, enabled = enabled,
        placeId = placeId, armedRing = armedRing, skippedRing = skippedRing,
        ringtoneUri = null, vibrate = true, gradualVolume = false, snoozeMinutes = 10,
    )

    private fun propose(
        now: ZonedDateTime,
        alarms: List<Alarm>,
        places: List<Place> = listOf(home),
        point: GeoPoint = this.point,
        already: Set<ProposalKey> = emptySet(),
        system: SystemAlarm? = null,
        includeSkipped: Boolean = false,
    ) = computeProposals(now, point, alarms, places, already, 12, system, includeSkipped)

    @Test
    fun proposes_tomorrow_morning_in_the_evening() {
        val r = propose(at("2026-12-18T20:00"), listOf(alarm()))
        assertEquals(1, r.size)
        assertEquals(at("2026-12-19T08:00"), r[0].ring)
        assertEquals(home, r[0].place)
    }

    @Test
    fun does_not_propose_tomorrow_in_the_morning() {
        assertTrue(propose(at("2026-12-18T08:00"), listOf(alarm())).isEmpty())
    }

    @Test
    fun does_not_propose_past_rings() {
        assertTrue(propose(at("2026-12-18T13:00"), listOf(alarm())).isEmpty())
        val r = propose(at("2026-12-18T20:00"), listOf(alarm()))
        assertEquals(listOf(at("2026-12-19T08:00")), r.map { it.ring })
    }

    @Test
    fun respects_days() {
        val a = alarm(repeat = Repeat.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
        assertTrue(propose(at("2026-12-21T20:00"), listOf(a)).isEmpty())
        val r = propose(at("2026-12-22T20:00"), listOf(a))
        assertEquals(listOf(at("2026-12-23T08:00")), r.map { it.ring })
    }

    @Test
    fun off_alarm_proposed_every_evening_until_turned_on() {
        val a = alarm()
        for (day in 18..22) {
            val r = propose(at("2026-12-${day}T20:00"), listOf(a))
            assertEquals(1, r.size)
            assertEquals(at("2026-12-${day + 1}T08:00"), r[0].ring)
        }
    }

    @Test
    fun not_proposed_when_already_enabled() {
        // Already on: it rings by itself, nothing to confirm every evening.
        assertTrue(propose(at("2026-12-18T20:00"), listOf(alarm(enabled = true))).isEmpty())
    }

    @Test
    fun armed_ring_left_by_older_version_does_not_block_proposal() {
        val a = alarm(armedRing = at("2026-12-19T08:00").toInstant())
        assertEquals(1, propose(at("2026-12-18T20:00"), listOf(a)).size)
    }

    @Test
    fun only_the_next_ring_is_proposed() {
        val r = computeProposals(at("2026-12-18T20:00"), point, listOf(alarm()), listOf(home), emptySet(), 48, null)
        assertEquals(listOf(at("2026-12-19T08:00")), r.map { it.ring })
    }

    @Test
    fun not_proposed_twice() {
        val key = ProposalKey(1, at("2026-12-19T08:00").toInstant())
        assertTrue(propose(at("2026-12-18T20:00"), listOf(alarm()), already = setOf(key)).isEmpty())
    }

    @Test
    fun outside_any_place_no_proposal() {
        val far = GeoPoint(46.0, 10.0)
        assertTrue(propose(at("2026-12-18T20:00"), listOf(alarm()), point = far).isEmpty())
    }

    @Test
    fun overlapping_places_propose_both() {
        val alarms = listOf(alarm(id = 1, placeId = 1), alarm(id = 2, placeId = 2))
        val r = propose(at("2026-12-18T20:00"), alarms, places = listOf(home, office))
        assertEquals(setOf(1L, 2L), r.map { it.alarm.id }.toSet())
        assertEquals(2, r.size)
    }

    @Test
    fun normal_alarm_never_proposed() {
        assertTrue(propose(at("2026-12-18T20:00"), listOf(alarm(placeId = null))).isEmpty())
    }

    @Test
    fun conflict_with_own_alarm_within_3h() {
        val place = alarm(id = 1, hour = 7, minute = 30)
        val other = alarm(id = 2, hour = 7, minute = 0, placeId = null, enabled = true)
        val r = propose(at("2026-12-18T20:00"), listOf(place, other))
        assertEquals(1, r.size)
        val c = r[0].conflicts
        assertEquals(1, c.size)
        assertEquals(Conflict.OwnAlarm(other, at("2026-12-19T07:00")), c[0])
    }

    @Test
    fun no_conflict_with_own_alarm_beyond_3h() {
        val place = alarm(id = 1, hour = 11, minute = 0)
        val other = alarm(id = 2, hour = 7, minute = 0, placeId = null, enabled = true)
        val r = propose(at("2026-12-18T23:30"), listOf(place, other))
        assertEquals(1, r.size)
        assertTrue(r[0].conflicts.isEmpty())
    }

    @Test
    fun conflict_with_other_place_alarm_within_lead() {
        // At the girlfriend's: her alarm at 10:00 is proposed, home's 07:00 is on.
        val gf = alarm(id = 1, hour = 10, placeId = 2)
        val homeAlarm = alarm(id = 2, hour = 7, placeId = 1, enabled = true)
        val r = propose(at("2026-12-19T00:30"), listOf(gf, homeAlarm), places = listOf(Place(2, "Lei", 45.0, 9.0, 300), home.copy(lat = 46.0)))
        assertEquals(1, r.size)
        assertEquals(listOf<Conflict>(Conflict.OwnAlarm(homeAlarm, at("2026-12-19T07:00"))), r[0].conflicts)
    }

    @Test
    fun conflict_with_other_place_alarm_even_far_from_the_proposed_ring() {
        // 5 hours apart: beyond the 3 h rule, but within the lead and at another place.
        val gf = alarm(id = 1, hour = 12, placeId = 2)
        val homeAlarm = alarm(id = 2, hour = 7, placeId = 1, enabled = true)
        val r = propose(at("2026-12-19T00:30"), listOf(gf, homeAlarm), places = listOf(Place(2, "Lei", 45.0, 9.0, 300)))
        assertEquals(listOf(Conflict.OwnAlarm(homeAlarm, at("2026-12-19T07:00"))), r.single().conflicts)
    }

    @Test
    fun no_conflict_with_other_place_alarm_beyond_lead_or_off() {
        val gf = alarm(id = 1, hour = 8, placeId = 2)
        val homeLater = alarm(id = 2, hour = 12, placeId = 1, enabled = true, repeat = Repeat.Days(setOf(DayOfWeek.MONDAY)))
        val homeOff = alarm(id = 3, hour = 7, placeId = 1, enabled = false)
        val r = propose(at("2026-12-18T20:00"), listOf(gf, homeLater, homeOff), places = listOf(Place(2, "Lei", 45.0, 9.0, 300)))
        assertTrue(r.single().conflicts.isEmpty())
    }

    @Test
    fun same_place_alarm_conflicts_only_within_3h() {
        val a = alarm(id = 1, hour = 12)
        val sameFar = alarm(id = 2, hour = 7, enabled = true)
        val r = propose(at("2026-12-19T00:30"), listOf(a, sameFar))
        assertTrue(r.single().conflicts.isEmpty())
    }

    @Test
    fun conflict_with_system_clock() {
        val sys = SystemAlarm(at("2026-12-19T07:00"), "com.example.clock")
        val r = propose(at("2026-12-18T20:00"), listOf(alarm(hour = 7, minute = 30)), system = sys)
        assertEquals(1, r.size)
        assertEquals(listOf<Conflict>(Conflict.SystemClock(sys.ring, "com.example.clock")), r[0].conflicts)
    }

    @Test
    fun quiet_hours_edges() {
        assertFalse(isQuietHours(LocalTime.of(22, 59)))
        assertTrue(isQuietHours(LocalTime.of(23, 0)))
        assertTrue(isQuietHours(LocalTime.of(6, 59)))
        assertFalse(isQuietHours(LocalTime.of(7, 0)))
        assertTrue(isQuietHours(LocalTime.of(0, 0)))
    }

    @Test
    fun skipped_ring_not_proposed() {
        val a = alarm(skippedRing = at("2026-12-19T08:00").toInstant())
        assertTrue(propose(at("2026-12-18T20:00"), listOf(a)).isEmpty())
    }

    @Test
    fun manual_check_can_propose_a_skipped_ring_again() {
        val a = alarm(skippedRing = at("2026-12-19T08:00").toInstant())
        assertEquals(1, propose(at("2026-12-18T20:00"), listOf(a), includeSkipped = true).size)
    }

    @Test
    fun disabled_place_alarm_still_proposed() {
        val r = propose(at("2026-12-18T20:00"), listOf(alarm(enabled = false)))
        assertEquals(listOf(at("2026-12-19T08:00")), r.map { it.ring })
    }

    @Test
    fun lead_boundary_inclusive() {
        // ring exactly now+12h
        assertEquals(1, propose(at("2026-12-18T20:00"), listOf(alarm(hour = 8))).size)
        // now+12h01m is outside: ring 08:01 from now 20:00 is 12h01m
        assertTrue(propose(at("2026-12-18T20:00"), listOf(alarm(hour = 8, minute = 1))).isEmpty())
    }
}
