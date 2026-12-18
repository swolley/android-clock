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

    @Test
    fun boundary_three_hours_inclusive() {
        val exact = alarm(2, 7)
        val over = alarm(3, 6, 59)
        val r = findConflicts(proposed, 1, listOf(exact, over), now, null)
        assertEquals(listOf<Conflict>(Conflict.OwnAlarm(exact, at("2026-12-19T07:00"))), r)
    }

    @Test
    fun later_side_also_conflicts() {
        val a = alarm(2, 13)
        assertEquals(1, findConflicts(proposed, 1, listOf(a), now, null).size)
    }

    @Test
    fun excludes_proposed_alarm_itself() {
        val a = alarm(1, 10)
        assertTrue(findConflicts(proposed, 1, listOf(a), now, null).isEmpty())
    }

    @Test
    fun skips_alarms_without_next_ring() {
        val disabled = alarm(2, 10, enabled = false)
        val placeOn = alarm(3, 10, placeId = 5)
        assertTrue(findConflicts(proposed, 1, listOf(disabled, placeOn), now, null).isEmpty())
    }

    @Test
    fun armed_place_alarm_conflicts() {
        val armed = at("2026-12-19T09:00")
        val a = alarm(2, 9, placeId = 5, armedRing = armed.toInstant())
        assertEquals(listOf<Conflict>(Conflict.OwnAlarm(a, armed)), findConflicts(proposed, 1, listOf(a), now, null))
    }

    @Test
    fun system_alarm_window() {
        val near = SystemAlarm(at("2026-12-19T13:00"), null)
        val far = SystemAlarm(at("2026-12-19T13:01"), "x")
        assertEquals(listOf<Conflict>(Conflict.SystemClock(near.ring, null)), findConflicts(proposed, 1, emptyList(), now, near))
        assertTrue(findConflicts(proposed, 1, emptyList(), now, far).isEmpty())
    }

    @Test
    fun own_alarms_then_system_in_order() {
        val a = alarm(2, 9)
        val sys = SystemAlarm(at("2026-12-19T10:30"), "x")
        val r = findConflicts(proposed, 1, listOf(a), now, sys)
        assertEquals(2, r.size)
        assertTrue(r[0] is Conflict.OwnAlarm)
        assertTrue(r[1] is Conflict.SystemClock)
    }
}
