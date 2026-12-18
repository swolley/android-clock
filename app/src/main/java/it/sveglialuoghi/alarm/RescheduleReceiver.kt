package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-registers all alarms after boot, clock or time zone changes, app updates and exact-alarm
 * permission changes. The manifest limits it to those system broadcasts.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in ACTIONS) return
        val pending = goAsync()
        scope.launch {
            try {
                handle(context, action)
            } catch (e: Exception) {
                Log.e(TAG, "Reschedule after $action failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "RescheduleReceiver"
        private val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @VisibleForTesting
        suspend fun handle(context: Context, action: String) {
            if (action in ACTIONS) ServiceLocator.scheduler(context).rescheduleAll()
        }
    }
}
