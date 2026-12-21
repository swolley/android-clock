package it.sveglialuoghi.domain

import java.time.Instant

data class Alarm(
    val id: Long,
    val hour: Int,
    val minute: Int,
    val label: String,
    val repeat: Repeat,
    val enabled: Boolean,
    val placeId: Long?,
    /** Unused since the persistent place model: always null (kept so the Room schema stays). */
    val armedRing: Instant?,
    val skippedRing: Instant?,
    val ringtoneUri: String?,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val snoozeMinutes: Int,
)

fun Alarm.displayName(default: String): String = label.ifBlank { default }
