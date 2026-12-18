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

fun findConflicts(
    proposedRing: ZonedDateTime,
    proposedAlarmId: Long,
    alarms: List<Alarm>,
    now: ZonedDateTime,
    systemNextAlarm: SystemAlarm?,
): List<Conflict> {
    val result = mutableListOf<Conflict>()
    for (alarm in alarms) {
        if (alarm.id == proposedAlarmId) continue
        val ring = nextRing(alarm, now, proposalsOn = true) ?: continue
        if (withinWindow(ring, proposedRing)) result += Conflict.OwnAlarm(alarm, ring)
    }
    if (systemNextAlarm != null && withinWindow(systemNextAlarm.ring, proposedRing)) {
        result += Conflict.SystemClock(systemNextAlarm.ring, systemNextAlarm.creatorPackage)
    }
    return result
}

/** Quiet hours for proposal notifications: 23:00 inclusive to 07:00 exclusive. */
fun isQuietHours(time: LocalTime): Boolean =
    !time.isBefore(LocalTime.of(23, 0)) || time.isBefore(LocalTime.of(7, 0))
