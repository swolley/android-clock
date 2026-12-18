package it.sveglialuoghi.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

private val WEEKDAYS = setOf(
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
)

/** Rings produced by the alarm's days in (from, until], ignoring enabled, armedRing, skippedRing. */
fun scheduledRings(alarm: Alarm, from: ZonedDateTime, until: ZonedDateTime): List<ZonedDateTime> {
    val zone = from.zone
    val time = LocalTime.of(alarm.hour, alarm.minute)
    val rings = mutableListOf<ZonedDateTime>()
    var date = from.toLocalDate()
    val lastDate = until.withZoneSameInstant(zone).toLocalDate()
    while (!date.isAfter(lastDate)) {
        val matches = when (val r = alarm.repeat) {
            Repeat.Once, Repeat.Daily, Repeat.OnDemand -> true
            Repeat.Weekdays -> date.dayOfWeek in WEEKDAYS
            is Repeat.Days -> date.dayOfWeek in r.days
        }
        if (matches) {
            // ZonedDateTime.of resolves gaps forward and overlaps to the earlier offset.
            val ring = ZonedDateTime.of(date, time, zone)
            if (ring.isAfter(from) && !ring.isAfter(until)) rings += ring
        }
        date = date.plusDays(1)
    }
    return if (alarm.repeat == Repeat.Once) rings.take(1) else rings
}

/** The next time the alarm will actually ring, or null. */
fun nextRing(alarm: Alarm, now: ZonedDateTime, proposalsOn: Boolean): ZonedDateTime? {
    val candidates = mutableListOf<ZonedDateTime>()
    alarm.armedRing?.let { armed ->
        if (armed.isAfter(now.toInstant())) candidates += armed.atZone(now.zone)
    }
    val onlyArmed = (alarm.placeId != null && proposalsOn) || alarm.repeat == Repeat.OnDemand
    if (!onlyArmed && alarm.enabled) {
        scheduledRings(alarm, now, now.plusDays(15))
            .firstOrNull { it.toInstant() != alarm.skippedRing }
            ?.let { candidates += it }
    }
    return candidates.minOrNull()
}

/**
 * The alarm as it is once its regular [ring] has rung: the armed ring is consumed, and a `Once`
 * alarm acting as a normal alarm switches itself off.
 */
fun Alarm.afterRing(ring: Instant, proposalsOn: Boolean): Alarm {
    val actsAsNormal = placeId == null || !proposalsOn
    return copy(
        armedRing = armedRing.takeUnless { it == ring },
        enabled = enabled && !(repeat == Repeat.Once && actsAsNormal),
    )
}
