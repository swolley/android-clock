package it.sveglialuoghi.location

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.GeoPoint
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.SystemAlarm
import it.sveglialuoghi.domain.computeProposals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * One proposal check: where is the phone, which place alarms are due within the lead, and which
 * of those have not been proposed yet. Always succeeds: a failed check waits for the next one.
 *
 * Input: [KEY_PERIODIC] for the periodic check (which also re-registers the geofences, lost when
 * location is switched off); [KEY_LAT], [KEY_LON], [KEY_FIX_MILLIS] for the location that
 * triggered a geofence, used instead of a new fix when recent enough.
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

    /** Expedited runs before Android 12 are a foreground service: a quiet notification while it lasts. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val context = applicationContext
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.channel_location_checks), NotificationManager.IMPORTANCE_MIN),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(context.getString(R.string.location_check_running))
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private suspend fun check(context: Context) {
        val settings = ServiceLocator.settings(context).current()
        if (!settings.proposalsOn) return
        // Only the periodic run: the geofence-triggered one would trigger itself again.
        if (inputData.getBoolean(KEY_PERIODIC, false)) geofenceSync(context, false)
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        repo.pruneProposals(now.minusDays(LOG_KEEP_DAYS).toInstant())

        val point = triggeringLocation(now.toInstant()) ?: ServiceLocator.locationSource(context).current() ?: return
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

    /** The geofence's triggering fix, if given and at most [MAX_FIX_AGE] old. */
    private fun triggeringLocation(now: Instant): GeoPoint? {
        val millis = inputData.getLong(KEY_FIX_MILLIS, -1)
        if (millis < 0 || !inputData.hasKeyWithValueOfType(KEY_LAT, Double::class.javaObjectType)) return null
        if (Duration.between(Instant.ofEpochMilli(millis), now) > MAX_FIX_AGE) return null
        return GeoPoint(inputData.getDouble(KEY_LAT, 0.0), inputData.getDouble(KEY_LON, 0.0))
    }

    private val Proposal.key get() = ProposalKey(alarm.id, ring.toInstant())

    companion object {
        private const val TAG = "ProposalWorker"
        private const val LOG_KEEP_DAYS = 2L
        private const val CHANNEL_ID = "location_checks"
        private const val NOTIFICATION_ID = 8001
        private val MAX_FIX_AGE: Duration = Duration.ofHours(2)

        const val KEY_PERIODIC = "periodic"
        const val KEY_LAT = "lat"
        const val KEY_LON = "lon"
        const val KEY_FIX_MILLIS = "fix_millis"

        fun periodicInput(): Data = workDataOf(KEY_PERIODIC to true)

        fun triggeredInput(point: GeoPoint, fix: Instant): Data =
            workDataOf(KEY_LAT to point.lat, KEY_LON to point.lon, KEY_FIX_MILLIS to fix.toEpochMilli())

        /** A periodic and an on-demand check running together must not propose the same ring twice. */
        private val checkLock = Mutex()

        @VisibleForTesting
        val DEFAULT_GEOFENCE_SYNC: suspend (Context, Boolean) -> Unit = { c, initial -> GeofenceRegistrar.sync(c, initial) }

        /** Seam for tests: re-registering the geofences (context, initial ENTER trigger). */
        @VisibleForTesting
        @Volatile
        var geofenceSync: suspend (Context, Boolean) -> Unit = DEFAULT_GEOFENCE_SYNC

        /**
         * The next alarm clock of another app (ours are already among the alarms). AlarmManager
         * exposes only the single next alarm clock of the whole system: when one of ours comes
         * first, another app's alarm behind it is invisible. A platform limit.
         */
        fun systemNextAlarm(context: Context, zone: ZoneId): SystemAlarm? {
            val info = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
            val creator = info.showIntent?.creatorPackage
            if (creator == context.packageName) return null
            return SystemAlarm(Instant.ofEpochMilli(info.triggerTime).atZone(zone), creator)
        }
    }
}
