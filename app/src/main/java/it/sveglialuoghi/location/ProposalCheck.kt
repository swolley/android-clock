package it.sveglialuoghi.location

import android.content.Context
import android.location.LocationManager
import androidx.core.location.LocationManagerCompat
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.GeoPoint
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.computeProposals
import it.sveglialuoghi.domain.distanceMeters
import it.sveglialuoghi.domain.placesAt
import it.sveglialuoghi.domain.proposableRing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/** What a proposal check found. The manual "Suggest now" button shows it to the user. */
sealed interface CheckOutcome {
    data object ProposalsOff : CheckOutcome
    data object NoPermission : CheckOutcome
    data object LocationOff : CheckOutcome
    data object NoFix : CheckOutcome
    data object NoPlaces : CheckOutcome
    data class NotInPlace(val nearest: String, val meters: Int) : CheckOutcome
    data class NoAlarmHere(val place: String) : CheckOutcome
    data class NothingDue(val place: String, val leadHours: Int) : CheckOutcome
    /** The alarms due at this place are already on. */
    data object AlreadyDone : CheckOutcome
    data class Proposed(val count: Int) : CheckOutcome
}

/** One proposal check, shared by the background worker and the manual button. */
object ProposalCheck {
    /** A periodic and an on-demand check running together must not propose the same ring twice. */
    internal val lock = Mutex()

    /**
     * Where is the phone, which place alarms there are off and due within the lead, and which of
     * those have not been proposed yet. [trigger] is a recent geofence fix, used instead of a new
     * one. A [manual] check ignores what was proposed or skipped before, so a dismissed
     * suggestion can be asked for again.
     * With [syncGeofences] the geofences are registered again first (periodic check).
     */
    suspend fun run(
        context: Context,
        trigger: GeoPoint? = null,
        manual: Boolean = false,
        syncGeofences: Boolean = false,
    ): CheckOutcome = lock.withLock {
        val settings = ServiceLocator.settings(context).current()
        if (!settings.proposalsOn) return@withLock CheckOutcome.ProposalsOff
        if (syncGeofences) ProposalWorker.geofenceSync(context, false)
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        repo.pruneProposals(now.minusDays(LOG_KEEP_DAYS).toInstant())

        val point = trigger ?: ServiceLocator.locationSource(context).current() ?: return@withLock noFix(context)
        val alarms = repo.allAlarms()
        val places = repo.allPlaces()
        val proposals = computeProposals(
            now = now,
            point = point,
            alarms = alarms,
            places = places,
            alreadyProposed = if (manual) emptySet() else repo.proposedKeys(),
            leadHours = settings.leadHours,
            systemNextAlarm = ProposalWorker.systemNextAlarm(context, now.zone),
            includeSkipped = manual,
        )
        val notifier = ServiceLocator.proposalNotifier(context)
        for (p in proposals) {
            repo.markProposed(p.key)
            notifier.show(p)
        }
        if (proposals.isNotEmpty()) return@withLock CheckOutcome.Proposed(proposals.size)

        if (places.isEmpty()) return@withLock CheckOutcome.NoPlaces
        val here = placesAt(point, places)
        if (here.isEmpty()) {
            val nearest = places.minBy { distanceMeters(point, GeoPoint(it.lat, it.lon)) }
            val meters = distanceMeters(point, GeoPoint(nearest.lat, nearest.lon)).roundToInt()
            return@withLock CheckOutcome.NotInPlace(nearest.name, meters)
        }
        val placeName = here.joinToString { it.name }
        val linked = alarms.filter { a -> here.any { it.id == a.placeId } }
        if (linked.isEmpty()) return@withLock CheckOutcome.NoAlarmHere(placeName)
        // Due: a ring within the lead that is not skipped. Any due alarm left unproposed is on.
        if (linked.none { proposableRing(it, now, settings.leadHours, includeSkipped = manual) != null }) {
            return@withLock CheckOutcome.NothingDue(placeName, settings.leadHours)
        }
        CheckOutcome.AlreadyDone
    }

    /** Why there is no position: permission, the phone's location switch, or simply no fix. */
    private fun noFix(context: Context): CheckOutcome = when {
        !LocationPermissions.hasAny(context) -> CheckOutcome.NoPermission
        !isLocationEnabled(context) -> CheckOutcome.LocationOff
        else -> CheckOutcome.NoFix
    }

    /** The phone's own location switch. */
    fun isLocationEnabled(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return true
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    private val Proposal.key get() = ProposalKey(alarm.id, ring.toInstant())

    private const val LOG_KEEP_DAYS = 2L
}
