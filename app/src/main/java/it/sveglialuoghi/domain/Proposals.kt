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

/**
 * The alarms to suggest turning on at [point]: each alarm linked to a place there that is off,
 * whose next scheduled ring (other than its skipped one) is within [leadHours] and was not
 * proposed yet. Alarms already on are never proposed: they ring by themselves. With
 * [includeSkipped] (a manual check) a ring skipped with "Skip today" can be proposed again.
 */
fun computeProposals(
    now: ZonedDateTime,
    point: GeoPoint,
    alarms: List<Alarm>,
    places: List<Place>,
    alreadyProposed: Set<ProposalKey>,
    leadHours: Int,
    systemNextAlarm: SystemAlarm?,
    includeSkipped: Boolean = false,
): List<Proposal> {
    val here = placesAt(point, places).associateBy { it.id }
    val result = mutableListOf<Proposal>()
    for (alarm in alarms) {
        val place = alarm.placeId?.let { here[it] } ?: continue
        if (alarm.enabled) continue
        val ring = proposableRing(alarm, now, leadHours, includeSkipped) ?: continue
        if (ProposalKey(alarm.id, ring.toInstant()) in alreadyProposed) continue
        result += Proposal(alarm, place, ring, findConflicts(ring, alarm, alarms, now, systemNextAlarm, leadHours))
    }
    return result
}

/**
 * The alarm's next scheduled ring that is not skipped (unless [includeSkipped]), if it is within
 * [leadHours] of [now].
 */
fun proposableRing(alarm: Alarm, now: ZonedDateTime, leadHours: Int, includeSkipped: Boolean = false): ZonedDateTime? =
    scheduledRings(alarm, now, now.plusHours(leadHours.toLong()))
        .firstOrNull { includeSkipped || it.toInstant() != alarm.skippedRing }
