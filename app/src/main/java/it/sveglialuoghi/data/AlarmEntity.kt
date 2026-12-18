package it.sveglialuoghi.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import it.sveglialuoghi.domain.Alarm
import java.time.Instant

@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int,
    val minute: Int,
    val label: String,
    val repeat: String,
    val enabled: Boolean,
    val placeId: Long?,
    val armedRing: Long?,
    val skippedRing: Long?,
    val ringtoneUri: String?,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val snoozeMinutes: Int,
)

fun AlarmEntity.toDomain() = Alarm(
    id = id, hour = hour, minute = minute, label = label, repeat = repeatFromString(repeat),
    enabled = enabled, placeId = placeId,
    armedRing = armedRing?.let(Instant::ofEpochMilli),
    skippedRing = skippedRing?.let(Instant::ofEpochMilli),
    ringtoneUri = ringtoneUri, vibrate = vibrate, gradualVolume = gradualVolume,
    snoozeMinutes = snoozeMinutes,
)

fun Alarm.toEntity() = AlarmEntity(
    id = id, hour = hour, minute = minute, label = label, repeat = repeat.asString(),
    enabled = enabled, placeId = placeId,
    armedRing = armedRing?.toEpochMilli(), skippedRing = skippedRing?.toEpochMilli(),
    ringtoneUri = ringtoneUri, vibrate = vibrate, gradualVolume = gradualVolume,
    snoozeMinutes = snoozeMinutes,
)
