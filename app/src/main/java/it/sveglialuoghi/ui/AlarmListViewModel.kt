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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** Whether the alarm rings only when armed (place alarm with proposals on, or on demand). */
private fun usesArmedRing(alarm: Alarm, proposalsOn: Boolean) =
    (alarm.placeId != null && proposalsOn) || alarm.repeat == Repeat.OnDemand

/**
 * The alarm after its switch is flipped. Armed-type alarms arm their next scheduled ring (within
 * 8 days) or clear it; the others set `enabled`. A pending skip is always cleared.
 */
fun toggleAlarm(alarm: Alarm, on: Boolean, now: ZonedDateTime, proposalsOn: Boolean): Alarm =
    if (usesArmedRing(alarm, proposalsOn)) {
        val ring = if (on) scheduledRings(alarm, now, now.plusDays(8)).firstOrNull()?.toInstant() else null
        alarm.copy(armedRing = ring, skippedRing = null)
    } else {
        alarm.copy(enabled = on, skippedRing = null)
    }

/** State of the switch on the list. */
fun isAlarmOn(alarm: Alarm, now: ZonedDateTime, proposalsOn: Boolean): Boolean =
    if (usesArmedRing(alarm, proposalsOn)) alarm.armedRing?.isAfter(now.toInstant()) == true else alarm.enabled

/** The alarm to store when [edited] is saved over [original] (null for a new alarm). */
fun alarmToSave(original: Alarm?, edited: Alarm): Alarm {
    val timeChanged = original != null && (original.hour != edited.hour || original.minute != edited.minute)
    val scheduleChanged = original != null && (timeChanged || original.repeat != edited.repeat || original.placeId != edited.placeId)
    return edited.copy(
        enabled = true,
        armedRing = if (scheduleChanged) null else original?.armedRing ?: edited.armedRing,
        skippedRing = null,
    )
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

    val state: StateFlow<ListState?> = combine(repo.alarms(), repo.places(), settingsStore.settings) { a, p, s ->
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
        repo.upsert(alarmToSave(original, edited))
        reschedule()
        onDone()
    }

    /** Task 8 extends this: permissions, geofences and background work. */
    fun onProposalsToggled(on: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(proposalsOn = on) }
            reschedule()
        }
    }

    /** Task 8 fills this in: run a proposal check now. */
    fun onProposeNow() = Unit
}

fun newAlarm(snoozeMinutes: Int) = Alarm(
    id = 0, hour = 7, minute = 0, label = "", repeat = Repeat.Once, enabled = true,
    placeId = null, armedRing = null, skippedRing = null, ringtoneUri = null,
    vibrate = true, gradualVolume = false, snoozeMinutes = snoozeMinutes,
)
