package it.sveglialuoghi.ui

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.Settings
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.nextRing
import it.sveglialuoghi.domain.canSkipNext
import it.sveglialuoghi.location.GeofenceRegistrar
import it.sveglialuoghi.location.CheckOutcome
import it.sveglialuoghi.location.ProposalCheck
import it.sveglialuoghi.location.ProposalChecks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZonedDateTime

/** The alarm after its switch is flipped. A pending skip is always cleared. */
fun toggleAlarm(alarm: Alarm, on: Boolean): Alarm = alarm.copy(enabled = on, armedRing = null, skippedRing = null)

/** State of the switch on the list: `enabled`, for every alarm. */
fun isAlarmOn(alarm: Alarm): Boolean = alarm.enabled

/**
 * "Skip next alarm": the alarm's next ring is skipped, the ones after it ring as usual. Only for
 * an enabled repeating alarm; any other is returned unchanged.
 */
fun skipNextRing(alarm: Alarm, now: ZonedDateTime): Alarm {
    if (!alarm.canSkipNext()) return alarm
    val ring = nextRing(alarm, now) ?: return alarm
    return alarm.copy(skippedRing = ring.toInstant())
}

/** "Cancel skip": the skipped ring rings again. */
fun withoutSkip(alarm: Alarm): Alarm = alarm.copy(skippedRing = null)

/**
 * The alarm to store when [edited] is saved over [original] (null for a new alarm). As in the
 * native clock a new or edited alarm is switched on, except with place suggestions on: a new
 * alarm linked to a place starts off (a suggestion turns it on there), an edited one keeps its
 * switch (an alarm for another place must not start ringing because it was edited). A pending
 * skip is cleared: the edited alarm rings as now set.
 */
fun alarmToSave(original: Alarm?, edited: Alarm, proposalsOn: Boolean): Alarm {
    val placeRules = proposalsOn && edited.placeId != null
    val on = when {
        !placeRules -> true
        original == null -> false
        else -> original.enabled
    }
    return edited.copy(enabled = on, armedRing = null, skippedRing = null)
}

/** The alarm once its place is deleted: it stays a normal alarm, its switch unchanged. */
fun unlinkedFromPlace(alarm: Alarm): Alarm = alarm.copy(placeId = null)

data class ListState(
    val alarms: List<Alarm>,
    val places: List<Place>,
    val settings: Settings,
    val now: ZonedDateTime,
) {
    val nextRing: ZonedDateTime? get() =
        alarms.mapNotNull { nextRing(it, now) }.minOrNull()
}

class AlarmListViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServiceLocator.repository(app)
    private val settingsStore = ServiceLocator.settings(app)

    /** Emits every minute so the header and the switches do not go stale. */
    private val ticker = flow {
        while (true) {
            emit(Unit)
            delay(60_000)
        }
    }

    val state: StateFlow<ListState?> = combine(repo.alarms(), repo.places(), settingsStore.settings, ticker) { a, p, s, _ ->
        ListState(a, p, s, ZonedDateTime.now(ServiceLocator.clock()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun scheduler() = ServiceLocator.scheduler(getApplication())

    /**
     * Runs a change to the alarms and the reschedule after it in the app scope, so closing the
     * screen can never leave a stored change without its reschedule.
     */
    private fun launchChange(block: suspend () -> Unit): Job = ServiceLocator.appScope().launch { block() }

    /** Switching off also cancels a pending snooze: an alarm that is off must not ring. */
    fun toggle(alarm: Alarm, on: Boolean) = launchChange {
        repo.update(alarm.id) { toggleAlarm(it, on) }
        if (!on) scheduler().cancelSnooze(alarm.id)
        scheduler().rescheduleAll()
    }

    /** "Skip next alarm" on a card. */
    fun skipNext(alarm: Alarm) = launchChange {
        val now = ZonedDateTime.now(ServiceLocator.clock())
        repo.update(alarm.id) { skipNextRing(it, now) }
        scheduler().rescheduleAll()
    }

    /** "Cancel skip" on a card. */
    fun cancelSkip(alarm: Alarm) = launchChange {
        repo.update(alarm.id) { withoutSkip(it) }
        scheduler().rescheduleAll()
    }

    fun delete(alarm: Alarm) = launchChange {
        // Removed first, so a reschedule running meanwhile cannot set it again after the cancel.
        repo.delete(alarm.id)
        scheduler().cancel(alarm.id)
        scheduler().rescheduleAll()
    }

    fun undoDelete(alarm: Alarm) = launchChange {
        repo.upsert(alarm)
        scheduler().rescheduleAll()
    }

    /** Loads [id], or a new alarm at 07:00 with the default snooze when [id] is 0. */
    suspend fun load(id: Long): Alarm? =
        if (id == 0L) newAlarm(settingsStore.current().defaultSnoozeMinutes) else repo.get(id)

    /** Saving an edit cancels a pending snooze of the alarm: the edited alarm rings as now set. */
    fun save(original: Alarm?, edited: Alarm, onDone: () -> Unit = {}) = viewModelScope.launch {
        launchChange {
            repo.upsert(alarmToSave(original, edited, settingsStore.current().proposalsOn))
            if (original != null && original.id != 0L) scheduler().cancelSnooze(original.id)
            scheduler().rescheduleAll()
        }.join()
        onDone()
    }

    /**
     * The single entry point of the "Place suggestions" switch. The screen asks for the location
     * permissions before switching on; without background location the checks still run and find
     * no position unless the app is open. Runs in the app scope so it completes if the screen closes.
     */
    fun onProposalsToggled(on: Boolean) {
        ServiceLocator.appScope().launch { applyProposalsSwitch(getApplication(), on) }
    }

    /**
     * The list is shown again, with proposals on: re-registers the geofences, which Android drops
     * when location is switched off. With [permissionsChanged] (e.g. "Allow all the time" just
     * granted in settings) a check also runs at once if the phone is already inside a place.
     */
    fun onListResumed(permissionsChanged: Boolean) {
        val app = getApplication<Application>()
        ServiceLocator.appScope().launch { GeofenceRegistrar.sync(app, initialTrigger = permissionsChanged) }
    }

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking
    private val _checkResults = MutableSharedFlow<CheckOutcome>(extraBufferCapacity = 1)

    /** What each manual check found, to tell the user. */
    val checkResults: SharedFlow<CheckOutcome> = _checkResults

    /** A proposal check right now, in the app, so the user hears what it found. */
    fun onProposeNow() {
        if (_checking.value) return
        _checking.value = true
        ServiceLocator.appScope().launch {
            val outcome = try {
                ProposalCheck.run(getApplication(), manual = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AlarmListViewModel", "Manual check failed", e)
                CheckOutcome.NoFix
            } finally {
                _checking.value = false
            }
            _checkResults.emit(outcome)
        }
    }
}

private const val GEOFENCE_SYNC_TIMEOUT_MILLIS = 10_000L

/**
 * Applies the "Place suggestions" switch: the alarms are rescheduled at once (the switch does not
 * change how alarms ring, but a reschedule is cheap and keeps the order), then the geofences, which may wait on Play services, with a
 * time limit, then the periodic check. Same order as after a reboot.
 */
internal suspend fun applyProposalsSwitch(
    app: Context,
    on: Boolean,
    syncGeofences: suspend (Context) -> Unit = { GeofenceRegistrar.sync(it) },
) {
    val settingsStore = ServiceLocator.settings(app)
    settingsStore.update { it.copy(proposalsOn = on) }
    ServiceLocator.scheduler(app).rescheduleAll()
    // Registers the places, or removes them all when off.
    if (withTimeoutOrNull(GEOFENCE_SYNC_TIMEOUT_MILLIS) { syncGeofences(app) } == null) {
        Log.w("AlarmListViewModel", "Geofence sync timed out")
    }
    if (on) {
        ProposalChecks.schedule(app, settingsStore.current().checkIntervalHours)
    } else {
        ProposalChecks.cancel(app)
    }
}

fun newAlarm(snoozeMinutes: Int) = Alarm(
    id = 0, hour = 7, minute = 0, label = "", repeat = Repeat.Once, enabled = true,
    placeId = null, armedRing = null, skippedRing = null, ringtoneUri = null,
    vibrate = true, gradualVolume = false, snoozeMinutes = snoozeMinutes,
)
