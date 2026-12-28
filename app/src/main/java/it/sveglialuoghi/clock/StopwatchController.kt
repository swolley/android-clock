package it.sveglialuoghi.clock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.ClockStore
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.Stopwatch
import it.sveglialuoghi.domain.stopwatchText
import it.sveglialuoghi.ui.HomeTab

/** Changes the stopwatch and keeps its notification in step. Nothing runs in the background. */
class StopwatchController(
    private val context: Context,
    private val store: ClockStore,
    private val now: () -> Moment,
) {
    fun start() = change { it.started(now()) }
    fun pause() = change { it.paused(now()) }
    fun lap() = change { it.withLap(now()) }
    fun reset() = change { Stopwatch() }

    /** After a boot, an update or a change of the phone's time. */
    fun sync() = change { it.rebased(now()) }

    private fun change(change: (Stopwatch) -> Stopwatch) {
        store.updateStopwatch(change)
        try {
            notify(store.stopwatch.value)
        } catch (e: Exception) {
            Log.e("StopwatchController", "Stopwatch notification failed", e)
        }
    }

    private fun notify(watch: Stopwatch) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (watch.isZero) return manager.cancel(NOTIFICATION_ID)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.tab_stopwatch), NotificationManager.IMPORTANCE_LOW),
        )
        val moment = now()
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tab_stopwatch)
            .setContentTitle(context.getString(R.string.tab_stopwatch))
            .setContentIntent(TimerNotifications.openTab(context, HomeTab.STOPWATCH))
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        if (watch.running) {
            builder.setOngoing(true).setShowWhen(true).setUsesChronometer(true).setWhen(moment.wall - watch.elapsed(moment))
                .addAction(0, context.getString(R.string.pause), StopwatchReceiver.pendingIntent(context, StopwatchReceiver.ACTION_PAUSE))
                .addAction(0, context.getString(R.string.lap), StopwatchReceiver.pendingIntent(context, StopwatchReceiver.ACTION_LAP))
            if (watch.laps.isNotEmpty()) builder.setContentText(context.getString(R.string.lap_number, watch.laps.size + 1))
        } else {
            builder.setShowWhen(false).setContentText(context.getString(R.string.paused_at, stopwatchText(watch.total)))
                .addAction(0, context.getString(R.string.resume), StopwatchReceiver.pendingIntent(context, StopwatchReceiver.ACTION_START))
                .addAction(0, context.getString(R.string.reset), StopwatchReceiver.pendingIntent(context, StopwatchReceiver.ACTION_RESET))
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }

    companion object {
        const val NOTIFICATION_ID = 5
        private const val CHANNEL = "stopwatch"
    }
}

/** Buttons of the stopwatch notification. */
class StopwatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val stopwatch = ServiceLocator.stopwatch(context)
        when (intent.action) {
            ACTION_START -> stopwatch.start()
            ACTION_PAUSE -> stopwatch.pause()
            ACTION_LAP -> stopwatch.lap()
            ACTION_RESET -> stopwatch.reset()
        }
    }

    companion object {
        const val ACTION_START = "it.sveglialuoghi.stopwatch.START"
        const val ACTION_PAUSE = "it.sveglialuoghi.stopwatch.PAUSE"
        const val ACTION_LAP = "it.sveglialuoghi.stopwatch.LAP"
        const val ACTION_RESET = "it.sveglialuoghi.stopwatch.RESET"

        fun pendingIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, StopwatchReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
