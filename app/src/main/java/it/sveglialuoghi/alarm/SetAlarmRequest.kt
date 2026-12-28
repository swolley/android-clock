package it.sveglialuoghi.alarm

import android.content.Intent
import android.provider.AlarmClock
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import java.time.DayOfWeek
import java.util.Calendar

private val CALENDAR_DAYS = mapOf(
    Calendar.MONDAY to DayOfWeek.MONDAY,
    Calendar.TUESDAY to DayOfWeek.TUESDAY,
    Calendar.WEDNESDAY to DayOfWeek.WEDNESDAY,
    Calendar.THURSDAY to DayOfWeek.THURSDAY,
    Calendar.FRIDAY to DayOfWeek.FRIDAY,
    Calendar.SATURDAY to DayOfWeek.SATURDAY,
    Calendar.SUNDAY to DayOfWeek.SUNDAY,
)

/**
 * The alarm requested by an [AlarmClock.ACTION_SET_ALARM] intent (id 0, not stored yet), or null
 * when the hour is missing or out of range. Without days it is a one-off alarm.
 */
fun parseSetAlarm(intent: Intent): Alarm? {
    if (!intent.hasExtra(AlarmClock.EXTRA_HOUR)) return null
    val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1)
    val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0)
    if (hour !in 0..23 || minute !in 0..59) return null
    val days = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS)
        ?.mapNotNull { CALENDAR_DAYS[it] }?.toSet().orEmpty()
    return Alarm(
        id = 0, hour = hour, minute = minute,
        label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty(),
        repeat = if (days.isEmpty()) Repeat.Once else Repeat.Days(days),
        enabled = true, placeId = null, armedRing = null, skippedRing = null,
        ringtoneUri = null,
        vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true),
        gradualVolume = false, snoozeMinutes = 10,
    )
}

/** The length in milliseconds asked by an [AlarmClock.ACTION_SET_TIMER] intent; null if missing or not 1 second to 24 hours. */
fun parseSetTimer(intent: Intent): Long? =
    intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0).takeIf { it in 1..86_400 }?.times(1000L)
