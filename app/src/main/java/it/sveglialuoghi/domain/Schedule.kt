package it.sveglialuoghi.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

private val WEEKDAYS = setOf(
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
)

/** Rings produced by the alarm's days in (from, until], ignoring enabled and skippedRing. */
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

/**
 * The next time the alarm will actually ring, or null: its first scheduled ring after [now] that
 * is not [Alarm.skippedRing], if it is enabled. A skipped ring in the past matches nothing.
 */
fun nextRing(alarm: Alarm, now: ZonedDateTime): ZonedDateTime? {
    if (!alarm.enabled) return null
    return scheduledRings(alarm, now, now.plusDays(15)).firstOrNull { it.toInstant() != alarm.skippedRing }
}

/** The alarm as it is once its regular ring has rung: a `Once` alarm switches itself off. */
fun Alarm.afterRing(): Alarm = copy(enabled = enabled && repeat != Repeat.Once)

/** Whether "Skip next alarm" applies: an enabled repeating alarm. */
fun Alarm.canSkipNext(): Boolean = enabled && repeat != Repeat.Once

/** The skip still waiting to take effect, if any: a skipped ring after [now]. */
fun Alarm.pendingSkip(now: ZonedDateTime): Instant? = skippedRing?.takeIf { it.isAfter(now.toInstant()) }

private val ALL_DAYS: Set<DayOfWeek> = DayOfWeek.entries.toSet()

/**
 * The repeat for the selected day chips, as the native clock: none is `Once`, all seven
 * `Daily`, Monday to Friday `Weekdays`, any other set `Days`.
 */
fun repeatForDays(days: Set<DayOfWeek>): Repeat = when (days) {
    emptySet<DayOfWeek>() -> Repeat.Once
    ALL_DAYS -> Repeat.Daily
    WEEKDAYS -> Repeat.Weekdays
    else -> Repeat.Days(days)
}

/** The day chips selected for [repeat]; the inverse of [repeatForDays]. */
fun daysOf(repeat: Repeat): Set<DayOfWeek> = when (repeat) {
    Repeat.Once -> emptySet()
    Repeat.Daily, Repeat.OnDemand -> ALL_DAYS
    Repeat.Weekdays -> WEEKDAYS
    is Repeat.Days -> repeat.days
}
