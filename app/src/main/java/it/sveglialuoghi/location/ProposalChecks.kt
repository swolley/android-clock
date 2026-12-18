package it.sveglialuoghi.location

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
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

    private fun enqueuePeriodic(context: Context, intervalHours: Int, policy: ExistingPeriodicWorkPolicy) {
        val request = PeriodicWorkRequestBuilder<ProposalWorker>(intervalHours.coerceAtLeast(1).toLong(), TimeUnit.HOURS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC_WORK, policy, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }

    /** One check as soon as possible, replacing one that is still waiting. */
    fun runNow(context: Context) {
        WorkManager.getInstance(context)
            .enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ProposalWorker>().build())
    }
}
