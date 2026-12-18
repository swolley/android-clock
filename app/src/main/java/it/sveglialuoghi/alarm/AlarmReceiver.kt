package it.sveglialuoghi.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Fired by AlarmManager at a ring ([ACTION_RING]); also receives the Stop and Snooze buttons
 * of the ringing notification.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
        if (alarmId < 0) return
        val pending = goAsync()
        when (intent.action) {
            ACTION_RING -> {
                val ringAt = intent.getLongExtra(EXTRA_RING_AT, System.currentTimeMillis())
                val snoozed = intent.getBooleanExtra(EXTRA_SNOOZED, false)
                // Ring first: nothing below may delay or prevent the sound.
                ReceiverWakeLock.acquire(context)
                try {
                    ContextCompat.startForegroundService(context, RingingService.startIntent(context, alarmId))
                } catch (e: Exception) {
                    Log.e(TAG, "Could not start ringing for alarm $alarmId", e)
                    ReceiverWakeLock.release()
                }
                runAsync(pending) {
                    // A snoozed ring changes nothing: the regular ring already updated the alarm.
                    if (!snoozed) AlarmActions.onRang(context, alarmId, Instant.ofEpochMilli(ringAt))
                }
            }
            ACTION_STOP -> runAsync(pending) { AlarmActions.stop(context, alarmId) }
            ACTION_SNOOZE -> runAsync(pending) {
                val minutes = ServiceLocator.repository(context).get(alarmId)?.snoozeMinutes
                    ?: ServiceLocator.settings(context).current().defaultSnoozeMinutes
                AlarmActions.snooze(context, alarmId, minutes)
            }
            else -> pending.finish()
        }
    }

    private fun runAsync(pending: PendingResult, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                Log.e(TAG, "Alarm action failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RING = "it.sveglialuoghi.action.RING"
        const val ACTION_STOP = "it.sveglialuoghi.action.STOP"
        const val ACTION_SNOOZE = "it.sveglialuoghi.action.SNOOZE"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_RING_AT = "ring_at"
        const val EXTRA_SNOOZED = "snoozed"
        private const val TAG = "AlarmReceiver"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun ringIntent(context: Context, alarmId: Long, at: Instant?, snoozed: Boolean = false) =
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_RING_AT, at?.toEpochMilli() ?: 0L)
                .putExtra(EXTRA_SNOOZED, snoozed)

        fun buttonIntent(context: Context, action: String, alarmId: Long) =
            Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_ALARM_ID, alarmId)
    }
}

/** Keeps the CPU awake between the alarm broadcast and the ringing service taking its own lock. */
internal object ReceiverWakeLock {
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        if (lock?.isHeld == true) return
        lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sveglialuoghi:receiver")
            .apply { acquire(60_000L) }
    }

    @Synchronized
    fun release() {
        lock?.takeIf { it.isHeld }?.release()
        lock = null
    }
}
