package it.sveglialuoghi.data

import android.util.Log
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

/**
 * One-time fix of the data of versions where a place alarm, with suggestions on, rang only when
 * armed for a single ring. Since then `enabled` is the only on/off state of every alarm.
 */
object PlaceModelMigration {
    private val lock = Mutex()

    /**
     * Runs the fix once, guarded by [Settings.placeModelV2Done]. The alarms are changed in one
     * transaction, then the flag is set: a failure leaves the flag unset, to try again next
     * time, and is logged, never thrown, so the caller can still schedule the alarms.
     */
    suspend fun ensure(repo: AlarmRepository, settings: SettingsStore, now: Instant) {
        try {
            lock.withLock {
                val current = settings.current()
                if (current.placeModelV2Done) return
                repo.updateAll { migrate(it, now, current.proposalsOn) }
                settings.update { it.copy(placeModelV2Done = true) }
            }
        } catch (e: Exception) {
            Log.e("PlaceModelMigration", "Place model migration failed; will retry", e)
        }
    }

    /**
     * The alarm with the new meaning of `enabled`: it is on if its switch showed on. A place
     * alarm with suggestions on showed its armed ring: it stays on if that ring is still to
     * come. With suggestions off it was a normal alarm and keeps `enabled`. An "on request"
     * alarm becomes a daily alarm that is off. Every armed ring is dropped.
     */
    fun migrate(alarm: Alarm, now: Instant, proposalsOn: Boolean): Alarm {
        val armedAhead = alarm.armedRing?.isAfter(now) == true
        return when {
            alarm.repeat == Repeat.OnDemand -> alarm.copy(repeat = Repeat.Daily, enabled = false)
            alarm.placeId != null && proposalsOn -> alarm.copy(enabled = armedAhead)
            alarm.placeId != null -> alarm.copy(enabled = alarm.enabled || armedAhead)
            else -> alarm
        }.copy(armedRing = null)
    }
}
