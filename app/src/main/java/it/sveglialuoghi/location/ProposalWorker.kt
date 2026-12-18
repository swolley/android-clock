package it.sveglialuoghi.location

import android.app.AlarmManager
import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.SystemAlarm
import it.sveglialuoghi.domain.computeProposals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One proposal check: where is the phone, which place alarms are due within the lead, and which
 * of those have not been proposed yet. Always succeeds: a failed check waits for the next one.
 */
class ProposalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            checkLock.withLock { check(applicationContext) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Proposal check failed", e)
        }
        return Result.success()
    }

    private suspend fun check(context: Context) {
        val settings = ServiceLocator.settings(context).current()
        if (!settings.proposalsOn) return
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        repo.pruneProposals(now.minusDays(LOG_KEEP_DAYS).toInstant())

        val point = ServiceLocator.locationSource(context).current() ?: return
        val proposals = computeProposals(
            now = now,
            point = point,
            alarms = repo.allAlarms(),
            places = repo.allPlaces(),
            alreadyProposed = repo.proposedKeys(),
            leadHours = settings.leadHours,
            systemNextAlarm = systemNextAlarm(context, now.zone),
        )
        val notifier = ServiceLocator.proposalNotifier(context)
        for (p in proposals) {
            repo.markProposed(p.key)
            notifier.show(p)
        }
    }

    private val Proposal.key
        get() = ProposalKey(alarm.id, ring.toInstant())

    companion object {
        private const val TAG = "ProposalWorker"
        private const val LOG_KEEP_DAYS = 2L

        /** A periodic and an on-demand check running together must not propose the same ring twice. */
        private val checkLock = Mutex()

        /** The next alarm clock of another app (ours are already among the alarms). */
        fun systemNextAlarm(context: Context, zone: ZoneId): SystemAlarm? {
            val info = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
            val creator = info.showIntent?.creatorPackage
            if (creator == context.packageName) return null
            return SystemAlarm(Instant.ofEpochMilli(info.triggerTime).atZone(zone), creator)
        }
    }
}
