package it.sveglialuoghi.location

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import it.sveglialuoghi.domain.GeoPoint
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Background proposal checks through WorkManager. */
object ProposalChecks {
    const val PERIODIC_WORK = "proposal-check"
    const val NOW_WORK = "proposal-check-now"

    /** Ensures the periodic check exists. An existing one is kept as it is, with its schedule. */
    fun schedule(context: Context, intervalHours: Int) =
        enqueuePeriodic(context, intervalHours, ExistingPeriodicWorkPolicy.KEEP)

    /** For a changed check interval: the periodic check switches to [intervalHours]. */
    fun updateInterval(context: Context, intervalHours: Int) =
        enqueuePeriodic(context, intervalHours, ExistingPeriodicWorkPolicy.UPDATE)

    @VisibleForTesting
    fun periodicRequest(intervalHours: Int): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<ProposalWorker>(intervalHours.coerceAtLeast(1).toLong(), TimeUnit.HOURS)
            .setInputData(ProposalWorker.periodicInput())
            .build()

    private fun enqueuePeriodic(context: Context, intervalHours: Int, policy: ExistingPeriodicWorkPolicy) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC_WORK, policy, periodicRequest(intervalHours))
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    /**
     * Expedited, so arriving at a place gives a proposal within minutes even in Doze or a low
     * standby bucket; out of quota it runs as ordinary work. [point] and [fix] are the location
     * that triggered a geofence, if any.
     */
    @VisibleForTesting
    fun nowRequest(point: GeoPoint? = null, fix: Instant? = null): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ProposalWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .apply { if (point != null && fix != null) setInputData(ProposalWorker.triggeredInput(point, fix)) }
            .build()

    /** One check as soon as possible, replacing one that is still waiting. */
    fun runNow(context: Context, point: GeoPoint? = null, fix: Instant? = null) {
        WorkManager.getInstance(context).enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, nowRequest(point, fix))
    }
}
