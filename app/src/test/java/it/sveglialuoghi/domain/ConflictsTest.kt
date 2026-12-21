package it.sveglialuoghi.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictsTest {
    private val zone = ZoneId.of("Europe/Rome")
    private fun at(s: String): ZonedDateTime = LocalDateTime.parse(s).atZone(zone)
    private val now = at("2026-12-18T20:00")

    private fun alarm(
        id: Long,
        hour: Int,
        minute: Int = 0,
        enabled: Boolean = true,
        placeId: Long? = null,
        armedRing: Instant? = null,
        repeat: Repeat = Repeat.Daily,
    ) = Alarm(
        id = id, hour = hour, minute = minute, label = "", repeat = repeat, enabled = enabled,
        placeId = placeId, armedRing = armedRing, skippedRing = null,
        ringtoneUri = null, vibrate = true, gradualVolume = false, snoozeMinutes = 10,
    )

    private val proposed = at("2026-12-19T10:00")
    private val me = alarm(1, 10, enabled = false, placeId = 5)

    @Test
    fun boundary_three_hours_inclusive() {
        val exact = alarm(2, 7)
        val over = alarm(3, 6, 59)
        val r = findConflicts(proposed, me, listOf(exact, over), now, null, 12)
        assertEquals(listOf<Conflict>(Conflict.OwnAlarm(exact, at("2026-12-19T07:00"))), r)
    }

    @Test
    fun later_side_also_conflicts() {
        val a = alarm(2, 13)
        assertEquals(1, findConflicts(proposed, me, listOf(a), now, null, 12).size)
    }

    @Test
    fun excludes_proposed_alarm_itself() {
        val a = alarm(1, 10)
        assertTrue(findConflicts(proposed, me, listOf(a), now, null, 12).isEmpty())
    }

    @Test
    fun skips_alarms_without_next_ring() {
        val disabled = alarm(2, 10, enabled = false)
        val placeOff = alarm(3, 10, enabled = false, placeId = 6, armedRing = at("2026-12-19T10:00").toInstant())
        assertTrue(findConflicts(proposed, me, listOf(disabled, placeOff), now, null, 12).isEmpty())
    }

    @Test
    fun enabled_place_alarm_conflicts_like_any_alarm() {
        val a = alarm(2, 9, placeId = 5)
        assertEquals(listOf<Conflict>(Conflict.OwnAlarm(a, at("2026-12-19T09:00"))), findConflicts(proposed, me, listOf(a), now, null, 12))
    }

    @Test
    fun other_place_alarm_within_lead_conflicts_beyond_3h() {
        val other = alarm(2, 7, placeId = 6)
        assertEquals(1, findConflicts(at("2026-12-19T13:00"), me, listOf(other), now, null, 12).size)
        // Same lead boundary as proposals: 08:00 is now + 12 h, 08:01 is beyond.
        assertEquals(1, findConflicts(at("2026-12-19T13:00"), me, listOf(alarm(3, 8, placeId = 6)), now, null, 12).size)
        assertTrue(findConflicts(at("2026-12-19T13:00"), me, listOf(alarm(4, 8, 1, placeId = 6)), now, null, 12).isEmpty())
    }

    @Test
    fun unlinked_or_same_place_alarm_beyond_3h_does_not_conflict() {
        val unlinked = alarm(2, 7)
        val samePlace = alarm(3, 7, placeId = 5)
        assertTrue(findConflicts(at("2026-12-19T13:00"), me, listOf(unlinked, samePlace), now, null, 12).isEmpty())
    }

    @Test
    fun system_alarm_window() {
        val near = SystemAlarm(at("2026-12-19T13:00"), null)
        val far = SystemAlarm(at("2026-12-19T13:01"), "x")
        assertEquals(listOf<Conflict>(Conflict.SystemClock(near.ring, null)), findConflicts(proposed, me, emptyList(), now, near, 12))
        assertTrue(findConflicts(proposed, me, emptyList(), now, far, 12).isEmpty())
    }

    @Test
    fun own_alarms_then_system_in_order() {
        val a = alarm(2, 9)
        val sys = SystemAlarm(at("2026-12-19T10:30"), "x")
        val r = findConflicts(proposed, me, listOf(a), now, sys, 12)
        assertEquals(2, r.size)
        assertTrue(r[0] is Conflict.OwnAlarm)
        assertTrue(r[1] is Conflict.SystemClock)
    }
}
