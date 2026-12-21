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
     * Runs the fix at most once, guarded by [Settings.placeModelV2Done]. The flag is set first,
     * then every alarm is changed in one transaction: [migrate] is not idempotent (a second run
     * would switch off alarms the user turned on since), so it must never run twice. If the
     * transaction fails, no row changes and the old data is kept; its place alarms are enabled,
     * so they ring rather than stay silent. Failures are logged, never thrown, so the caller can
     * still schedule the alarms.
     */
    suspend fun ensure(repo: AlarmRepository, settings: SettingsStore, now: Instant) {
        try {
            lock.withLock {
                val current = settings.current()
                if (current.placeModelV2Done) return
                settings.update { it.copy(placeModelV2Done = true) }
                repo.updateAll { migrate(it, now, current.proposalsOn) }
            }
        } catch (e: Exception) {
            Log.e("PlaceModelMigration", "Place model migration failed; old data kept", e)
        }
    }

    /**
     * The alarm with the new meaning of `enabled`: it is on if its switch showed on. A place
     * alarm with suggestions on showed its armed ring: it stays on if that ring is still to
     * come. Otherwise (suggestions off, or no place) it was on if enabled or armed ahead. An
     * "on request" alarm becomes a daily alarm, on only if it was armed ahead. Every armed ring
     * is dropped.
     */
    fun migrate(alarm: Alarm, now: Instant, proposalsOn: Boolean): Alarm {
        val armedAhead = alarm.armedRing?.isAfter(now) == true
        return when {
            alarm.repeat == Repeat.OnDemand -> alarm.copy(repeat = Repeat.Daily, enabled = armedAhead)
            alarm.placeId != null && proposalsOn -> alarm.copy(enabled = armedAhead)
            else -> alarm.copy(enabled = alarm.enabled || armedAhead)
        }.copy(armedRing = null)
    }
}
