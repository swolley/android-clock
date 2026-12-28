package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.clock.TimerNotifications
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.displayName
import it.sveglialuoghi.domain.nextRing
import it.sveglialuoghi.ui.HomeTab
import it.sveglialuoghi.ui.formatTime
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZonedDateTime

/**
 * The quiet notification some time before an alarm rings, with a button that turns off that ring
 * only. Follows every reschedule. Errors stay here: the alarms do not depend on it.
 */
object UpcomingAlarms {
    private const val TAG = "UpcomingAlarms"
    private const val NOTIFICATION_TAG = "upcoming"
    private const val CHANNEL = "upcoming"
    private const val WINDOW_MILLIS = 10 * 60_000L

    fun update(context: Context, alarms: List<Alarm>, now: ZonedDateTime) {
        try {
            val lead = ServiceLocator.clockStore(context).options.value.upcomingMinutes
            for (alarm in alarms) {
                val ring = nextRing(alarm, now)
                val showAt = ring?.minusMinutes(lead.toLong())
                when {
                    ring == null || showAt == null || lead <= 0 -> cancel(context, alarm.id)
                    showAt.isAfter(now) -> {
                        cancel(context, alarm.id)
                        // Without waking the phone: seen as soon as the user picks it up. The window
                        // keeps the system from putting it off until after the ring.
                        context.getSystemService(AlarmManager::class.java).setWindow(
                            AlarmManager.RTC, showAt.toInstant().toEpochMilli(), WINDOW_MILLIS, UpcomingReceiver.show(context, alarm.id),
                        )
                    }
                    else -> notify(context, alarm, ring)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Upcoming alarm notifications failed", e)
        }
    }

    fun cancel(context: Context, alarmId: Long) {
        try {
            context.getSystemService(AlarmManager::class.java).cancel(UpcomingReceiver.show(context, alarmId))
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_TAG, alarmId.toInt())
        } catch (e: Exception) {
            Log.e(TAG, "Could not cancel the upcoming notification of alarm $alarmId", e)
        }
    }

    private fun notify(context: Context, alarm: Alarm, ring: ZonedDateTime) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_upcoming), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.upcoming_title, formatTime(context, ring.hour, ring.minute)))
            .setContentText(alarm.displayName(context.getString(R.string.alarm_default_name)))
            .setContentIntent(TimerNotifications.openTab(context, HomeTab.ALARM))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .addAction(0, context.getString(R.string.upcoming_dismiss), UpcomingReceiver.dismiss(context, alarm.id, ring.toInstant()))
            .build()
        manager.notify(NOTIFICATION_TAG, alarm.id.toInt(), notification)
    }

    /** Turns off only the ring at [ring]: a one-time alarm goes off, a repeating one skips it. */
    @VisibleForTesting
    suspend fun dismiss(context: Context, alarmId: Long, ring: Instant) {
        val now = ZonedDateTime.now(ServiceLocator.clock())
        ServiceLocator.repository(context).update(alarmId) { alarm ->
            when {
                // Changed, skipped or rung meanwhile: an old button does nothing.
                nextRing(alarm, now)?.toInstant() != ring -> alarm
                alarm.repeat == Repeat.Once -> alarm.copy(enabled = false)
                else -> alarm.copy(skippedRing = ring)
            }
        }
        ServiceLocator.scheduler(context).rescheduleAll()
    }
}

class UpcomingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.isUserUnlocked()) return
        val alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1)
        val pending = goAsync()
        ServiceLocator.appScope().launch {
            try {
                if (intent.action == ACTION_DISMISS) {
                    UpcomingAlarms.dismiss(context, alarmId, Instant.ofEpochMilli(intent.getLongExtra(AlarmReceiver.EXTRA_RING_AT, 0L)))
                } else {
                    UpcomingAlarms.update(
                        context, ServiceLocator.repository(context).allAlarms().filter { it.id == alarmId },
                        ZonedDateTime.now(ServiceLocator.clock()),
                    )
                }
            } catch (e: Exception) {
                Log.e("UpcomingReceiver", "${intent.action} failed for alarm $alarmId", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_SHOW = "it.sveglialuoghi.upcoming.SHOW"
        private const val ACTION_DISMISS = "it.sveglialuoghi.upcoming.DISMISS"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        fun show(context: Context, alarmId: Long): PendingIntent = pending(context, ACTION_SHOW, alarmId, null)

        fun dismiss(context: Context, alarmId: Long, ring: Instant): PendingIntent = pending(context, ACTION_DISMISS, alarmId, ring)

        private fun pending(context: Context, action: String, alarmId: Long, ring: Instant?) = PendingIntent.getBroadcast(
            context, alarmId.toInt(),
            Intent(context, UpcomingReceiver::class.java).setAction(action)
                .putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
                .putExtra(AlarmReceiver.EXTRA_RING_AT, ring?.toEpochMilli() ?: 0L),
            FLAGS,
        )
    }
}
