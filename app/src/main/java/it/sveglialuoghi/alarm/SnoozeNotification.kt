package it.sveglialuoghi.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.ui.formatTime
import java.time.Instant

/**
 * "Snoozed until HH:mm" with a Dismiss button, while a snooze is pending. Reads and writes no
 * storage, so it works before the first unlock. Tag [TAG] with the alarm id keeps it apart from
 * the app's other notifications.
 */
object SnoozeNotification {
    const val TAG = "snooze"
    const val CHANNEL_ID = "snoozed"
    private const val LOG_TAG = "SnoozeNotification"
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    /** Stable Int notification id for an alarm id (equal to it while it fits in an Int). */
    fun id(alarmId: Long): Int = (alarmId xor (alarmId ushr 32)).toInt()

    fun show(context: Context, ring: CachedRing) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_snoozed), NotificationManager.IMPORTANCE_LOW),
            )
            val at = Instant.ofEpochMilli(ring.ringMillis).atZone(ServiceLocator.clock().zone)
            val dismiss = PendingIntent.getBroadcast(
                context, id(ring.alarmId),
                AlarmReceiver.buttonIntent(context, AlarmReceiver.ACTION_DISMISS_SNOOZE, ring.alarmId), FLAGS,
            )
            val open = PendingIntent.getActivity(context, id(ring.alarmId), Intent(context, MainActivity::class.java), FLAGS)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_alarm)
                .setContentTitle(ring.label.ifBlank { context.getString(R.string.alarm_default_name) })
                .setContentText(context.getString(R.string.snoozed_until, formatTime(context, at.hour, at.minute)))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setSilent(true)
                .setShowWhen(false)
                .setContentIntent(open)
                .addAction(0, context.getString(R.string.action_dismiss_snooze), dismiss)
                .build()
            nm.notify(TAG, id(ring.alarmId), notification)
        } catch (e: Exception) {
            // Notifications off or refused: the snooze rings anyway.
            Log.w(LOG_TAG, "Cannot show the snooze of alarm ${ring.alarmId}", e)
        }
    }

    fun cancel(context: Context, alarmId: Long) {
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(TAG, id(alarmId))
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Cannot remove the snooze notification of alarm $alarmId", e)
        }
    }
}
