package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.PlaceModelMigration
import it.sveglialuoghi.data.SettingsStore
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.afterRing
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
     * regular rings. Snoozes are left alone. The one-time [PlaceModelMigration] runs first, so
     * data from an older version is never scheduled with the new meaning of `enabled`.
     */
    suspend fun rescheduleAll() = lock.withLock {
        PlaceModelMigration.ensure(repo, settings, clock.instant())
        val now = ZonedDateTime.now(clock)
        val cached = mutableListOf<CachedRing>()
        val alarms = repo.allAlarms()
        for (alarm in alarms) {
            // One bad alarm must not stop the others from being scheduled.
            try {
                val ring = nextRing(alarm, now)?.toInstant()
                if (ring == null) {
                    cancelRequest(context, requestCode(alarm.id, snoozed = false))
                } else {
                    set(context, alarm.id, snoozed = false, ring)
                    upcomingRings(alarm, ring, now).mapTo(cached) { alarm.toCachedRing(it) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Could not schedule alarm ${alarm.id}", e)
            }
        }
        cache.write(cached)
        // Last, and never in the way of a ring.
        UpcomingAlarms.update(context, alarms, now)
    }

    /**
     * Schedules a one-off snoozed ring of [alarmId] at [at], shown in the status bar like any
     * alarm, and caches it so it survives a reboot. Needs the user unlocked; see [scheduleSnoozeFromCache].
     */
    suspend fun scheduleSnooze(alarmId: Long, at: Instant, minutes: Int) {
        val template = repo.get(alarmId)?.toCachedRing(at) ?: cache.get(alarmId)
        scheduleSnooze(context, alarmId, at, template ?: defaultRing(alarmId, at, minutes))
    }

    /**
     * Cancels the regular and snoozed rings of [alarmId], cached copies and the snooze
     * notification included. For deleting an alarm. Holds the reschedule lock, so a running
     * [rescheduleAll] cannot put the alarm back into the cache.
     */
    suspend fun cancel(alarmId: Long) = lock.withLock {
        cancelRequest(context, requestCode(alarmId, snoozed = false))
        cancelSnoozeLocked(context, alarmId)
        cache.remove(alarmId)
        UpcomingAlarms.cancel(context, alarmId)
    }

    /** Cancels the pending snooze of [alarmId], if any. For switching off or editing an alarm. */
    suspend fun cancelSnooze(alarmId: Long) = cancelSnooze(context, alarmId)

    /**
     * [first] and the rings after it up to [CACHE_DAYS] from [now], each computed by [nextRing]
     * on the alarm as it will be once the previous ring has rung.
     */
    private fun upcomingRings(alarm: Alarm, first: Instant, now: ZonedDateTime): List<Instant> {
        val until = now.plusDays(CACHE_DAYS).toInstant()
        val rings = mutableListOf(first)
        var state = alarm.afterRing()
        while (rings.size < MAX_CACHED_PER_ALARM) {
            val next = nextRing(state, rings.last().atZone(now.zone))?.toInstant() ?: break
            if (next.isAfter(until)) break
            rings += next
            state = state.afterRing()
        }
        return rings
    }

    companion object {
        private const val TAG = "AlarmScheduler"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private val lock = Mutex()

        /** How far ahead the regular rings are cached, for a phone that stays locked after a reboot. */
        private const val CACHE_DAYS = 8L
        private const val MAX_CACHED_PER_ALARM = 64

        /**
         * Before the first unlock: registers the earliest future cached ring of every alarm and
         * every future cached snooze, with the same request codes. Reads only [RingCache].
         */
        fun scheduleFromCache(context: Context, nowMillis: Long) {
            scheduleCachedRings(context, nowMillis)
            rescheduleCachedSnoozes(context, nowMillis)
        }

        /** Registers the earliest cached regular ring after [nowMillis] of every alarm. */
        fun scheduleCachedRings(context: Context, nowMillis: Long) {
            RingCache(context).read()
                .filter { it.ringMillis > nowMillis }
                .groupBy { it.alarmId }
                .values
                .forEach { rings -> setCached(context, rings.minBy { it.ringMillis }, snoozed = false, nowMillis) }
        }

        /**
         * Before the first unlock, after a regular ring of [alarmId] rang: registers its next
         * cached ring after [afterMillis], so a repeating alarm keeps ringing while still locked.
         */
        fun scheduleNextCached(context: Context, alarmId: Long, afterMillis: Long) {
            val next = RingCache(context).read()
                .filter { it.alarmId == alarmId && it.ringMillis > afterMillis }
                .minByOrNull { it.ringMillis } ?: return
            setCached(context, next, snoozed = false, afterMillis)
        }

        /**
         * Registers again the cached snoozes still in the future, which a reboot, an app update or
         * a force stop erased, and shows their notification again.
         */
        fun rescheduleCachedSnoozes(context: Context, nowMillis: Long) {
            for (ring in RingCache(context).snoozes()) {
                if (ring.ringMillis <= nowMillis) continue
                setCached(context, ring, snoozed = true, nowMillis)
                SnoozeNotification.show(context, ring)
            }
        }

        /**
         * Cancels the pending snooze of [alarmId]: its AlarmManager alarm, its [RingCache] entry
         * and its notification. Reads only [RingCache], so the Dismiss button of the snooze
         * notification works before the first unlock too.
         */
        suspend fun cancelSnooze(context: Context, alarmId: Long) = lock.withLock { cancelSnoozeLocked(context, alarmId) }

        private fun cancelSnoozeLocked(context: Context, alarmId: Long) {
            cancelRequest(context, requestCode(alarmId, snoozed = true))
            RingCache(context).removeSnooze(alarmId)
            SnoozeNotification.cancel(context, alarmId)
        }

        /** Before the first unlock: snoozes [alarmId] with the ringing settings found in [RingCache]. */
        fun scheduleSnoozeFromCache(context: Context, alarmId: Long, at: Instant, minutes: Int) {
            val template = RingCache(context).get(alarmId)
            scheduleSnooze(context, alarmId, at, template ?: defaultRing(alarmId, at, minutes))
        }

        private fun scheduleSnooze(context: Context, alarmId: Long, at: Instant, template: CachedRing) {
            val ring = template.copy(alarmId = alarmId, ringMillis = at.toEpochMilli())
            RingCache(context).writeSnooze(ring)
            set(context, alarmId, snoozed = true, at)
            SnoozeNotification.show(context, ring)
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
            // The list shows a red banner when exact alarms are not allowed (ui/ReliabilityBanner).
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
