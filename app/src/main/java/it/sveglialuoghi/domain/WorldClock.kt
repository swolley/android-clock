package it.sveglialuoghi.domain

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How a zone's clock differs from here: [minutes] ahead (negative: behind), [days] -1, 0 or +1. */
data class ZoneDifference(val minutes: Int, val days: Int)

fun zoneDifference(at: Instant, here: ZoneId, there: ZoneId): ZoneDifference {
    val a = at.atZone(here)
    val b = at.atZone(there)
    return ZoneDifference(
        minutes = (b.offset.totalSeconds - a.offset.totalSeconds) / 60,
        days = ChronoUnit.DAYS.between(a.toLocalDate(), b.toLocalDate()).toInt(),
    )
}
