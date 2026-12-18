package it.sveglialuoghi.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.Settings
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.nextRing
import it.sveglialuoghi.domain.scheduledRings
import it.sveglialuoghi.location.GeofenceRegistrar
import it.sveglialuoghi.location.ProposalChecks
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** Whether the alarm rings only when armed (place alarm with proposals on, or on demand). */
private fun usesArmedRing(alarm: Alarm, proposalsOn: Boolean) =
    (alarm.placeId != null && proposalsOn) || alarm.repeat == Repeat.OnDemand

/**
 * The alarm after its switch is flipped. Armed-type alarms arm their next scheduled ring (within
 * 8 days) or clear it; the others set `enabled`, and switching off also drops a pending armed
 * ring (left from when proposals were on). A pending skip is always cleared.
 */
fun toggleAlarm(alarm: Alarm, on: Boolean, now: ZonedDateTime, proposalsOn: Boolean): Alarm =
    if (usesArmedRing(alarm, proposalsOn)) {
        alarm.copy(armedRing = if (on) firstRingWithinWeek(alarm, now) else null, skippedRing = null)
    } else {
        alarm.copy(enabled = on, armedRing = if (on) alarm.armedRing else null, skippedRing = null)
    }

private fun firstRingWithinWeek(alarm: Alarm, now: ZonedDateTime) =
    scheduledRings(alarm, now, now.plusDays(8)).firstOrNull()?.toInstant()

/** State of the switch on the list. */
fun isAlarmOn(alarm: Alarm, now: ZonedDateTime, proposalsOn: Boolean): Boolean {
    val armed = alarm.armedRing?.isAfter(now.toInstant()) == true
    return if (usesArmedRing(alarm, proposalsOn)) armed else alarm.enabled || armed
}

/**
 * The alarm to store when [edited] is saved over [original] (null for a new alarm). An armed
 * alarm that still uses armed rings is re-armed at its new time; one that no longer does becomes
 * a normal alarm, on if its switch was on.
 */
fun alarmToSave(original: Alarm?, edited: Alarm, now: ZonedDateTime, proposalsOn: Boolean): Alarm {
    val base = edited.copy(skippedRing = null)
    if (usesArmedRing(base, proposalsOn)) {
        val rearm = original?.armedRing != null
        return base.copy(enabled = true, armedRing = if (rearm) firstRingWithinWeek(base, now) else null)
    }
    val switchWasOn = original == null || !usesArmedRing(original, proposalsOn) || isAlarmOn(original, now, proposalsOn)
    return base.copy(enabled = switchWasOn, armedRing = null)
}

data class ListState(
    val alarms: List<Alarm>,
    val places: List<Place>,
    val settings: Settings,
    val now: ZonedDateTime,
) {
    val nextRing: ZonedDateTime? get() =
        alarms.mapNotNull { nextRing(it, now, settings.proposalsOn) }.minOrNull()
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

    private suspend fun reschedule() = ServiceLocator.scheduler(getApplication()).rescheduleAll()

    fun toggle(alarm: Alarm, on: Boolean, proposalsOn: Boolean) = viewModelScope.launch {
        val now = ZonedDateTime.now(ServiceLocator.clock())
        repo.update(alarm.id) { toggleAlarm(it, on, now, proposalsOn) }
        reschedule()
    }

    fun delete(alarm: Alarm) = viewModelScope.launch {
        ServiceLocator.scheduler(getApplication()).cancel(alarm.id)
        repo.delete(alarm.id)
        reschedule()
    }

    fun undoDelete(alarm: Alarm) = viewModelScope.launch {
        repo.upsert(alarm)
        reschedule()
    }

    /** Loads [id], or a new alarm at 07:00 with the default snooze when [id] is 0. */
    suspend fun load(id: Long): Alarm? =
        if (id == 0L) newAlarm(settingsStore.current().defaultSnoozeMinutes) else repo.get(id)

    fun save(original: Alarm?, edited: Alarm, onDone: () -> Unit = {}) = viewModelScope.launch {
        val proposalsOn = settingsStore.current().proposalsOn
        repo.upsert(alarmToSave(original, edited, ZonedDateTime.now(ServiceLocator.clock()), proposalsOn))
        reschedule()
        onDone()
    }

    /**
     * The single entry point of the "Place suggestions" switch. The screen asks for the location
     * permissions before switching on; without background location the checks still run and find
     * no position unless the app is open. Runs in the app scope so it completes if the screen closes.
     */
    fun onProposalsToggled(on: Boolean) {
        val app = getApplication<Application>()
        ServiceLocator.appScope().launch {
            settingsStore.update { it.copy(proposalsOn = on) }
            GeofenceRegistrar.sync(app) // registers the places, or removes them all when off
            if (on) {
                ProposalChecks.schedule(app, settingsStore.current().checkIntervalHours)
            } else {
                ProposalChecks.cancel(app)
            }
            ServiceLocator.scheduler(app).rescheduleAll()
        }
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

    /** A proposal check right now. */
    fun onProposeNow() = ProposalChecks.runNow(getApplication())
}

fun newAlarm(snoozeMinutes: Int) = Alarm(
    id = 0, hour = 7, minute = 0, label = "", repeat = Repeat.Once, enabled = true,
    placeId = null, armedRing = null, skippedRing = null, ringtoneUri = null,
    vibrate = true, gradualVolume = false, snoozeMinutes = snoozeMinutes,
)
