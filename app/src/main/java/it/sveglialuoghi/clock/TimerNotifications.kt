package it.sveglialuoghi.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import androidx.core.app.NotificationCompat
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.TimerState
import it.sveglialuoghi.domain.countdownText
import it.sveglialuoghi.ui.HomeTab

/** One silent notification per timer in progress, and the loud one while timers ring. */
object TimerNotifications {
    private const val TAG = "TimerNotifications"
    private const val NOTIFICATION_TAG = "timer"
    const val CHANNEL_RUNNING = "timers"
    const val CHANNEL_RINGING = "timers_ringing"
    const val RINGING_ID = 3
    private const val FALLBACK_ID = 4
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun show(context: Context, timer: ClockTimer, now: Moment) {
        if (timer.state == TimerState.RESET) return cancel(context, timer.id)
        // While the service rings, its own notification stands for the expired timers.
        if (timer.state == TimerState.EXPIRED && TimerRingingService.ringing.value) return cancel(context, timer.id)
        fun button(text: Int, action: String) =
            NotificationCompat.Action(0, context.getString(text), TimerReceiver.pendingIntent(context, action, timer.id))

        val builder = NotificationCompat.Builder(context, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_tab_timer)
            .setContentTitle(timer.label.ifBlank { context.getString(R.string.tab_timer) })
            .setContentIntent(openTimers(context))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        when (timer.state) {
            TimerState.RUNNING -> builder.setOngoing(true)
                .setWhen(now.wall + timer.remaining(now))
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(button(R.string.pause, TimerReceiver.ACTION_PAUSE))
                .addAction(button(R.string.plus_minute, TimerReceiver.ACTION_PLUS_MINUTE))
            TimerState.PAUSED -> builder.setShowWhen(false)
                .setContentText(context.getString(R.string.paused_at, countdownText(timer.left)))
                .addAction(button(R.string.resume, TimerReceiver.ACTION_START))
                .addAction(button(R.string.reset, TimerReceiver.ACTION_RESET))
            else -> builder.setContentText(context.getString(R.string.timer_expired))
                .setWhen(now.wall + timer.remaining(now))
                .setShowWhen(true)
                .addAction(button(R.string.reset, TimerReceiver.ACTION_RESET))
        }
        post(context) { it.notify(NOTIFICATION_TAG, timer.id.toInt(), builder.build()) }
    }

    fun cancel(context: Context, id: Long) = post(context) { it.cancel(NOTIFICATION_TAG, id.toInt()) }

    /** [fullScreen] is false while an alarm rings: the timer must not cover it. */
    fun ringing(context: Context, expired: List<ClockTimer>, fullScreen: Boolean): Notification {
        ensureChannels(context)
        val screen = PendingIntent.getActivity(context, 0, TimerRingingActivity.intent(context), FLAGS)
        val builder = NotificationCompat.Builder(context, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_tab_timer)
            .setContentTitle(context.getString(R.string.timer_expired))
            .setContentText(expired.joinToString(", ") { it.label }.trim(',', ' ').ifEmpty { null })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .addAction(0, context.getString(R.string.ringing_stop), TimerReceiver.pendingIntent(context, TimerReceiver.ACTION_STOP_EXPIRED))
        if (fullScreen) builder.setFullScreenIntent(screen, true)
        expired.singleOrNull()?.let {
            builder.addAction(0, context.getString(R.string.plus_minute), TimerReceiver.pendingIntent(context, TimerReceiver.ACTION_PLUS_MINUTE, it.id))
        }
        return builder.build()
    }

    /** The service could not start: opening this notification starts it. */
    fun showRingingFallback(context: Context) {
        ensureChannels(context)
        val screen = PendingIntent.getActivity(context, 1, TimerRingingActivity.intent(context, startService = true), FLAGS)
        val notification = NotificationCompat.Builder(context, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_tab_timer)
            .setContentTitle(context.getString(R.string.timer_expired))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .build()
        post(context) { it.notify(FALLBACK_ID, notification) }
    }

    fun cancelRingingFallback(context: Context) = post(context) { it.cancel(FALLBACK_ID) }

    fun openTab(context: Context, tab: HomeTab): PendingIntent =
        PendingIntent.getActivity(context, 1000 + tab.ordinal, MainActivity.tabIntent(context, tab), FLAGS)

    private fun openTimers(context: Context) = openTab(context, HomeTab.TIMER)

    /** A notification problem must never stop a timer. */
    private fun post(context: Context, action: (NotificationManager) -> Unit) {
        try {
            ensureChannels(context)
            action(context.getSystemService(NotificationManager::class.java))
        } catch (e: Exception) {
            Log.e(TAG, "Timer notification failed", e)
        }
    }

    private fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RUNNING, context.getString(R.string.channel_timers), NotificationManager.IMPORTANCE_LOW),
        )
        // The service plays the sound itself.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RINGING, context.getString(R.string.channel_timers_ringing), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }
}
