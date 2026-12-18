package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.SettingsStore
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.nextRing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime

/**
 * Registers every alarm's next ring with [AlarmManager.setAlarmClock].
 * Request code = alarm id for the regular ring, -alarm id for a snoozed ring.
 * Every registered ring is also copied to [RingCache], so it can be registered again after a
 * reboot before the first unlock (see the companion functions, which never touch Room).
 */
class AlarmScheduler(
    private val context: Context,
    private val repo: AlarmRepository,
    private val settings: SettingsStore,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    private val cache = RingCache(context)

    /**
     * Sets the next ring of every alarm, cancels alarms that have none, and rewrites the cached
     * regular rings. Snoozes are left alone.
     */
    suspend fun rescheduleAll() = lock.withLock {
        val proposalsOn = settings.current().proposalsOn
        val now = ZonedDateTime.now(clock)
        val cached = mutableListOf<CachedRing>()
        for (alarm in repo.allAlarms()) {
            // One bad alarm must not stop the others from being scheduled.
            try {
                val ring = nextRing(alarm, now, proposalsOn)?.toInstant()
                if (ring == null) {
                    cancelRequest(context, requestCode(alarm.id, snoozed = false))
                } else {
                    set(context, alarm.id, snoozed = false, ring)
                    cached += alarm.toCachedRing(ring)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Could not schedule alarm ${alarm.id}", e)
            }
        }
        cache.write(cached)
    }

    /**
     * Schedules a one-off snoozed ring of [alarmId] at [at], shown in the status bar like any
     * alarm, and caches it so it survives a reboot. Needs the user unlocked; see [scheduleSnoozeFromCache].
     */
    suspend fun scheduleSnooze(alarmId: Long, at: Instant, minutes: Int) {
        val template = repo.get(alarmId)?.toCachedRing(at) ?: cache.get(alarmId)
        scheduleSnooze(context, alarmId, at, template ?: defaultRing(alarmId, at, minutes))
    }

    /** Cancels the regular and snoozed rings of [alarmId], cached copies included. For deleting or switching off an alarm. */
    fun cancel(alarmId: Long) {
        cancelRequest(context, requestCode(alarmId, snoozed = false))
        cancelRequest(context, requestCode(alarmId, snoozed = true))
        cache.remove(alarmId)
    }

    companion object {
        private const val TAG = "AlarmScheduler"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private val lock = Mutex()

        /**
         * Before the first unlock: registers every cached regular ring and snooze still in the
         * future, with the same request codes. Reads only [RingCache].
         */
        fun scheduleFromCache(context: Context, nowMillis: Long) {
            val cache = RingCache(context)
            for (ring in cache.read()) setCached(context, ring, snoozed = false, nowMillis)
            rescheduleCachedSnoozes(context, nowMillis)
        }

        /** Registers again the cached snoozes still in the future, which a reboot or app update erased. */
        fun rescheduleCachedSnoozes(context: Context, nowMillis: Long) {
            for (ring in RingCache(context).snoozes()) setCached(context, ring, snoozed = true, nowMillis)
        }

        /** Before the first unlock: snoozes [alarmId] with the ringing settings found in [RingCache]. */
        fun scheduleSnoozeFromCache(context: Context, alarmId: Long, at: Instant, minutes: Int) {
            val template = RingCache(context).get(alarmId)
            scheduleSnooze(context, alarmId, at, template ?: defaultRing(alarmId, at, minutes))
        }

        private fun scheduleSnooze(context: Context, alarmId: Long, at: Instant, template: CachedRing) {
            RingCache(context).writeSnooze(template.copy(alarmId = alarmId, ringMillis = at.toEpochMilli()))
            set(context, alarmId, snoozed = true, at)
        }

        private fun setCached(context: Context, ring: CachedRing, snoozed: Boolean, nowMillis: Long) {
            if (ring.ringMillis <= nowMillis) return
            try {
                set(context, ring.alarmId, snoozed, Instant.ofEpochMilli(ring.ringMillis))
            } catch (e: Exception) {
                Log.e(TAG, "Could not schedule cached ring of alarm ${ring.alarmId}", e)
            }
        }

        private fun defaultRing(alarmId: Long, at: Instant, minutes: Int) = CachedRing(
            alarmId = alarmId, ringMillis = at.toEpochMilli(), label = "", ringtoneUri = null,
            vibrate = true, gradualVolume = false, snoozeMinutes = minutes,
        )

        private fun Alarm.toCachedRing(ring: Instant) = CachedRing(
            alarmId = id, ringMillis = ring.toEpochMilli(), label = label, ringtoneUri = ringtoneUri,
            vibrate = vibrate, gradualVolume = gradualVolume, snoozeMinutes = snoozeMinutes,
        )

        private fun requestCode(alarmId: Long, snoozed: Boolean) = if (snoozed) -alarmId.toInt() else alarmId.toInt()

        private fun set(context: Context, alarmId: Long, snoozed: Boolean, at: Instant) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            val requestCode = requestCode(alarmId, snoozed)
            val operation = PendingIntent.getBroadcast(
                context, requestCode, AlarmReceiver.ringIntent(context, alarmId, at, snoozed), FLAGS,
            )
            val millis = at.toEpochMilli()
            if (canScheduleExact(alarmManager)) {
                try {
                    val show = PendingIntent.getActivity(context, requestCode, Intent(context, MainActivity::class.java), FLAGS)
                    alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(millis, show), operation)
                    return
                } catch (e: SecurityException) {
                    Log.e(TAG, "setAlarmClock refused for alarm $alarmId", e)
                }
            }
            // TODO(Task 10): show the warning banner when exact alarms are not allowed.
            // Until then ring late rather than never: an inexact alarm that still fires in Doze.
            // Inexact alarms do not allow a background foreground-service start, so AlarmReceiver
            // falls back to a full-screen notification that starts the ringing from RingingActivity.
            Log.w(TAG, "Exact alarms not allowed; alarm $alarmId scheduled inexactly")
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, operation)
        }

        private fun canScheduleExact(alarmManager: AlarmManager) =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

        private fun cancelRequest(context: Context, requestCode: Int) {
            val existing = PendingIntent.getBroadcast(
                context, requestCode, AlarmReceiver.ringIntent(context, 0, null),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return
            context.getSystemService(AlarmManager::class.java).cancel(existing)
            existing.cancel()
        }
    }
}
