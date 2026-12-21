package it.sveglialuoghi.domain

import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

data class SystemAlarm(val ring: ZonedDateTime, val creatorPackage: String?)

sealed interface Conflict {
    data class OwnAlarm(val alarm: Alarm, val ring: ZonedDateTime) : Conflict
    data class SystemClock(val ring: ZonedDateTime, val creatorPackage: String?) : Conflict
}

private val CONFLICT_WINDOW: Duration = Duration.ofHours(3)

private fun withinWindow(a: ZonedDateTime, b: ZonedDateTime): Boolean =
    Duration.between(a, b).abs() <= CONFLICT_WINDOW

/**
 * What would ring too if [proposed] is turned on for [proposedRing]: our other enabled alarms
 * whose next ring is within 3 hours of it, our enabled alarms linked to another place whose next
 * ring is within [leadHours] from [now] (the phone is at [proposed]'s place, not theirs), and a
 * Clock alarm within 3 hours.
 */
fun findConflicts(
    proposedRing: ZonedDateTime,
    proposed: Alarm,
    alarms: List<Alarm>,
    now: ZonedDateTime,
    systemNextAlarm: SystemAlarm?,
    leadHours: Int,
): List<Conflict> {
    val result = mutableListOf<Conflict>()
    val until = now.plusHours(leadHours.toLong())
    for (alarm in alarms) {
        if (alarm.id == proposed.id) continue
        val ring = nextRing(alarm, now) ?: continue
        val otherPlace = alarm.placeId != null && alarm.placeId != proposed.placeId && !ring.isAfter(until)
        if (withinWindow(ring, proposedRing) || otherPlace) result += Conflict.OwnAlarm(alarm, ring)
    }
    if (systemNextAlarm != null && withinWindow(systemNextAlarm.ring, proposedRing)) {
        result += Conflict.SystemClock(systemNextAlarm.ring, systemNextAlarm.creatorPackage)
    }
    return result
}

/** Quiet hours for proposal notifications: 23:00 inclusive to 07:00 exclusive. */
fun isQuietHours(time: LocalTime): Boolean =
    !time.isBefore(LocalTime.of(23, 0)) || time.isBefore(LocalTime.of(7, 0))
