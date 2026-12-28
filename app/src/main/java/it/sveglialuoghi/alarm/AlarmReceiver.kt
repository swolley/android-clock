package it.sveglialuoghi.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Fired by AlarmManager at a ring ([ACTION_RING]); also receives the Stop and Snooze buttons
 * of the ringing notification and screen, and the Dismiss button of the snooze notification.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
        if (alarmId < 0 || intent.action !in ACTIONS) return
        if (intent.action == ACTION_RING) {
            // Ring first: nothing below may delay or prevent the sound.
            ReceiverWakeLock.acquire(context)
            startRinging(context, alarmId, Instant.ofEpochMilli(intent.getLongExtra(EXTRA_RING_AT, 0L)))
        }
        val pending = goAsync()
        scope.launch {
            try {
                handleAsync(context, intent)
            } catch (e: Exception) {
                Log.e(TAG, "Alarm action ${intent.action} failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RING = "it.sveglialuoghi.action.RING"
        const val ACTION_STOP = "it.sveglialuoghi.action.STOP"
        const val ACTION_SNOOZE = "it.sveglialuoghi.action.SNOOZE"
        /** Dismiss button of the "Snoozed until" notification. */
        const val ACTION_DISMISS_SNOOZE = "it.sveglialuoghi.action.DISMISS_SNOOZE"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_RING_AT = "ring_at"
        const val EXTRA_SNOOZED = "snoozed"
        /** Shown only when the ringing service could not be started from the background. */
        const val FALLBACK_NOTIFICATION_ID = 2
        private const val TAG = "AlarmReceiver"
        private val ACTIONS = setOf(ACTION_RING, ACTION_STOP, ACTION_SNOOZE, ACTION_DISMISS_SNOOZE)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @VisibleForTesting
        val DEFAULT_STARTER: (Context, Intent) -> Unit = { c, i -> ContextCompat.startForegroundService(c, i) }

        @VisibleForTesting
        @Volatile
        var serviceStarter: (Context, Intent) -> Unit = DEFAULT_STARTER

        /**
         * Starts [RingingService]. A foreground-service start from the background is allowed only
         * for exact alarms; if it is refused (for example after the inexact fallback in
         * [AlarmScheduler]), post a full-screen notification whose activity starts the ringing.
         */
        @VisibleForTesting
        fun startRinging(context: Context, alarmId: Long, ringAt: Instant) {
            try {
                serviceStarter(context, RingingService.startIntent(context, alarmId))
            } catch (e: Exception) {
                Log.e(TAG, "Could not start ringing service for alarm $alarmId; posting full-screen fallback", e)
                ReceiverWakeLock.release()
                postFallback(context, alarmId, ringAt)
            }
        }

        private fun postFallback(context: Context, alarmId: Long, ringAt: Instant) {
            try {
                RingingService.ensureChannel(context)
                val activity = PendingIntent.getActivity(
                    context, alarmId.toInt(), RingingActivity.fallbackIntent(context, alarmId, ringAt),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = NotificationCompat.Builder(context, RingingService.CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_alarm)
                    .setContentTitle(context.getString(R.string.alarm_default_name))
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                    .setAutoCancel(true)
                    .setContentIntent(activity)
                    .setFullScreenIntent(activity, true)
                    .build()
                context.getSystemService(NotificationManager::class.java).notify(FALLBACK_NOTIFICATION_ID, notification)
            } catch (e: Exception) {
                Log.e(TAG, "Fallback notification failed for alarm $alarmId", e)
            }
        }

        /** The work after the broadcast returns: state update for rings, and the buttons. */
        @VisibleForTesting
        suspend fun handleAsync(context: Context, intent: Intent) {
            val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
            if (alarmId < 0) return
            when (intent.action) {
                ACTION_RING -> {
                    // A snoozed ring changes nothing: the regular ring already updated the alarm.
                    if (intent.getBooleanExtra(EXTRA_SNOOZED, false)) {
                        SnoozeNotification.cancel(context, alarmId)
                    } else {
                        val ringAt = intent.getLongExtra(EXTRA_RING_AT, System.currentTimeMillis())
                        if (context.isUserUnlocked()) {
                            AlarmActions.onRang(context, alarmId, Instant.ofEpochMilli(ringAt))
                        } else {
                            // Room is unreadable before the first unlock: applied on BOOT_COMPLETED.
                            RingCache(context).addPending(PendingRing(alarmId, ringAt))
                            val after = maxOf(ringAt, ServiceLocator.clock().millis())
                            AlarmScheduler.scheduleNextCached(context, alarmId, after)
                        }
                    }
                }
                ACTION_STOP -> AlarmActions.stop(context, alarmId)
                // RingCache only: works before the first unlock.
                ACTION_DISMISS_SNOOZE -> AlarmScheduler.cancelSnooze(context, alarmId)
                ACTION_SNOOZE -> {
                    val minutes = if (context.isUserUnlocked()) {
                        ServiceLocator.repository(context).get(alarmId)?.snoozeMinutes
                            ?: ServiceLocator.settings(context).current().defaultSnoozeMinutes
                    } else {
                        RingCache(context).get(alarmId)?.snoozeMinutes ?: Settings().defaultSnoozeMinutes
                    }
                    AlarmActions.snooze(context, alarmId, minutes)
                }
            }
        }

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
internal object ReceiverWakeLock : HandoffWakeLock("sveglialuoghi:receiver")

/** The timers' own lock, so releasing it never lets go of an alarm's. */
internal object TimerReceiverWakeLock : HandoffWakeLock("sveglialuoghi:timer_receiver")

internal open class HandoffWakeLock(private val tag: String) {
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        if (lock?.isHeld == true) return
        lock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag)
            .apply { acquire(60_000L) }
    }

    @Synchronized
    fun release() {
        lock?.takeIf { it.isHeld }?.release()
        lock = null
    }
}
