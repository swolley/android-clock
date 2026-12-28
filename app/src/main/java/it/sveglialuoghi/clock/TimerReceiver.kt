package it.sveglialuoghi.clock

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.TimerReceiverWakeLock

/** The end of a timer, and the buttons of the timer notifications and ringing screen. */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_TIMER_ID, -1)
        val timers = ServiceLocator.timers(context)
        when (intent.action) {
            ACTION_EXPIRE -> if (timers.onAlarm(id)) startRinging(context)
            ACTION_START -> timers.start(id)
            ACTION_PAUSE -> timers.pause(id)
            ACTION_RESET -> timers.reset(id)
            ACTION_PLUS_MINUTE -> timers.plusMinute(id)
            ACTION_STOP_EXPIRED -> timers.stopExpired()
        }
    }

    companion object {
        private const val TAG = "TimerReceiver"
        const val ACTION_EXPIRE = "it.sveglialuoghi.timer.EXPIRE"
        const val ACTION_START = "it.sveglialuoghi.timer.START"
        const val ACTION_PAUSE = "it.sveglialuoghi.timer.PAUSE"
        const val ACTION_RESET = "it.sveglialuoghi.timer.RESET"
        const val ACTION_PLUS_MINUTE = "it.sveglialuoghi.timer.PLUS_MINUTE"
        const val ACTION_STOP_EXPIRED = "it.sveglialuoghi.timer.STOP_EXPIRED"
        const val EXTRA_TIMER_ID = "timer_id"

        @VisibleForTesting
        val DEFAULT_STARTER: (Context, Intent) -> Unit = { c, i -> ContextCompat.startForegroundService(c, i) }

        @VisibleForTesting
        @Volatile
        var serviceStarter: (Context, Intent) -> Unit = DEFAULT_STARTER

        /** If the service may not start from the background, a full-screen notification starts it. */
        private fun startRinging(context: Context) {
            TimerReceiverWakeLock.acquire(context)
            try {
                serviceStarter(context, Intent(context, TimerRingingService::class.java))
            } catch (e: Exception) {
                Log.e(TAG, "Could not start the timer ringing service; posting full-screen fallback", e)
                TimerReceiverWakeLock.release()
                TimerNotifications.showRingingFallback(context)
            }
        }

        fun intent(context: Context, action: String, id: Long = 0): Intent =
            Intent(context, TimerReceiver::class.java).setAction(action).putExtra(EXTRA_TIMER_ID, id)

        fun pendingIntent(context: Context, action: String, id: Long = 0): PendingIntent = PendingIntent.getBroadcast(
            context, id.toInt(), intent(context, action, id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
