package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.PlaceModelMigration
import it.sveglialuoghi.location.GeofenceRegistrar
import it.sveglialuoghi.location.ProposalChecks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Re-registers all alarms after boot (also before the first unlock: it is direct-boot aware),
 * clock or time zone changes, app updates and exact-alarm permission changes. The manifest
 * limits it to those system broadcasts.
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
        private const val GEOFENCE_SYNC_TIMEOUT_MILLIS = 10_000L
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
        val DEFAULT_RESCHEDULER: suspend (Context) -> Unit = { ServiceLocator.scheduler(it).rescheduleAll() }

        /** Seam for tests: the full reschedule from Room. */
        @VisibleForTesting
        @Volatile
        var rescheduler: suspend (Context) -> Unit = DEFAULT_RESCHEDULER

        /** Actions after which AlarmManager has lost every alarm, snoozes included. */
        private val ERASING_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
        )

        /**
         * Before the first unlock only [RingCache] is readable: its future rings are registered and
         * Room is not touched. Once unlocked, rings that rang while locked are applied to Room
         * first, then everything is rescheduled from Room. ACTION_USER_UNLOCKED is not used: it is
         * delivered only to registered receivers, never to manifest ones, while BOOT_COMPLETED is
         * sent after the first unlock.
         */
        @VisibleForTesting
        suspend fun handle(context: Context, action: String) {
            if (action !in ACTIONS) return
            val nowMillis = ServiceLocator.clock().millis()
            syncClock(context)
            if (!context.isUserUnlocked()) {
                AlarmScheduler.scheduleFromCache(context, nowMillis)
                return
            }
            // Snoozes do not depend on Room: registered even if the full reschedule fails.
            if (action in ERASING_ACTIONS) AlarmScheduler.rescheduleCachedSnoozes(context, nowMillis)
            try {
                // Older data first gets the new meaning of `enabled`, before any ring is applied.
                PlaceModelMigration.ensure(
                    ServiceLocator.repository(context), ServiceLocator.settings(context), ServiceLocator.clock().instant(),
                )
                AlarmActions.replayPending(context)
                rescheduler(context)
            } catch (e: Exception) {
                // Better the cached rings than none.
                Log.e(TAG, "Reschedule from Room failed after $action; using the ring cache", e)
                AlarmScheduler.scheduleCachedRings(context, nowMillis)
            }
            // After the alarms, which matter more. Geofences are gone after a reboot.
            try {
                proposalSync(context)
            } catch (e: Exception) {
                Log.e(TAG, "Proposal checks setup failed after $action", e)
            }
        }

        /** Timers and stopwatch, before the first unlock too. A failure must not touch the alarms. */
        private fun syncClock(context: Context) {
            try {
                ServiceLocator.timers(context).sync()
                ServiceLocator.stopwatch(context).sync()
            } catch (e: Exception) {
                Log.e(TAG, "Timers could not be restored", e)
            }
        }

        /** Geofences and the periodic check, as the proposals setting wants them. */
        private suspend fun syncProposalChecks(context: Context) {
            // Play services may not answer this early after boot: the receiver's time is limited.
            if (withTimeoutOrNull(GEOFENCE_SYNC_TIMEOUT_MILLIS) { GeofenceRegistrar.sync(context) } == null) {
                Log.w(TAG, "Geofence sync timed out")
            }
            val settings = ServiceLocator.settings(context).current()
            if (settings.proposalsOn) {
                ProposalChecks.schedule(context, settings.checkIntervalHours)
            } else {
                ProposalChecks.cancel(context)
            }
        }

        @VisibleForTesting
        val DEFAULT_PROPOSAL_SYNC: suspend (Context) -> Unit = { syncProposalChecks(it) }

        /** Seam for tests: geofences and periodic checks. */
        @VisibleForTesting
        @Volatile
        var proposalSync: suspend (Context) -> Unit = DEFAULT_PROPOSAL_SYNC
    }
}
