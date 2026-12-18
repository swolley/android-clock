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
import it.sveglialuoghi.domain.nextRing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime

/**
 * Registers every alarm's next ring with [AlarmManager.setAlarmClock].
 * Request code = alarm id for the regular ring, -alarm id for a snoozed ring.
 */
class AlarmScheduler(
    private val context: Context,
    private val repo: AlarmRepository,
    private val settings: SettingsStore,
    val clock: Clock = Clock.systemDefaultZone(),
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /** Sets the next ring of every alarm and cancels alarms that have none. Snoozes are left alone. */
    suspend fun rescheduleAll() = lock.withLock {
        val proposalsOn = settings.current().proposalsOn
        val now = ZonedDateTime.now(clock)
        for (alarm in repo.allAlarms()) {
            // One bad alarm must not stop the others from being scheduled.
            try {
                val ring = nextRing(alarm, now, proposalsOn)
                if (ring == null) cancelRequest(requestCode(alarm.id, snoozed = false)) else set(alarm.id, snoozed = false, ring.toInstant())
            } catch (e: Exception) {
                Log.e(TAG, "Could not schedule alarm ${alarm.id}", e)
            }
        }
    }

    /** Schedules a one-off snoozed ring of [alarmId] at [at], shown in the status bar like any alarm. */
    fun scheduleSnooze(alarmId: Long, at: Instant) = set(alarmId, snoozed = true, at)

    /** Cancels the regular and snoozed rings of [alarmId]. For deleting or switching off an alarm. */
    fun cancel(alarmId: Long) {
        cancelRequest(requestCode(alarmId, snoozed = false))
        cancelRequest(requestCode(alarmId, snoozed = true))
    }

    private fun requestCode(alarmId: Long, snoozed: Boolean) = if (snoozed) -alarmId.toInt() else alarmId.toInt()

    private fun set(alarmId: Long, snoozed: Boolean, at: Instant) {
        val requestCode = requestCode(alarmId, snoozed)
        val operation = PendingIntent.getBroadcast(
            context, requestCode, AlarmReceiver.ringIntent(context, alarmId, at, snoozed), FLAGS,
        )
        val millis = at.toEpochMilli()
        if (canScheduleExact()) {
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

    private fun canScheduleExact() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()

    private fun cancelRequest(requestCode: Int) {
        val existing = PendingIntent.getBroadcast(
            context, requestCode, AlarmReceiver.ringIntent(context, 0, null),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(existing)
        existing.cancel()
    }

    private companion object {
        const val TAG = "AlarmScheduler"
        const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val lock = Mutex()
    }
}
