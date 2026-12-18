package it.sveglialuoghi.domain

import java.time.Instant
import java.time.ZonedDateTime

data class ProposalKey(val alarmId: Long, val ring: Instant)

data class Proposal(
    val alarm: Alarm,
    val place: Place,
    val ring: ZonedDateTime,
    val conflicts: List<Conflict>,
)

/** `enabled` is intentionally ignored for place alarms: their days define when to propose. */
fun computeProposals(
    now: ZonedDateTime,
    point: GeoPoint,
    alarms: List<Alarm>,
    places: List<Place>,
    alreadyProposed: Set<ProposalKey>,
    leadHours: Int,
    systemNextAlarm: SystemAlarm?,
): List<Proposal> {
    val here = placesAt(point, places).associateBy { it.id }
    val until = now.plusHours(leadHours.toLong())
    val result = mutableListOf<Proposal>()
    for (alarm in alarms) {
        val place = alarm.placeId?.let { here[it] } ?: continue
        for (ring in scheduledRings(alarm, now, until)) {
            val instant = ring.toInstant()
            if (instant == alarm.armedRing || instant == alarm.skippedRing) continue
            if (ProposalKey(alarm.id, instant) in alreadyProposed) continue
            result += Proposal(alarm, place, ring, findConflicts(ring, alarm.id, alarms, now, systemNextAlarm))
        }
    }
    return result
}
