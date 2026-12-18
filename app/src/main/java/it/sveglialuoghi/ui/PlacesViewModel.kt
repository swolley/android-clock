package it.sveglialuoghi.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.location.GeofenceRegistrar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

data class PlaceRow(val place: Place, val linkedAlarms: Int)

class PlacesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServiceLocator.repository(app)

    /** Null until the first emission. */
    val rows: StateFlow<List<PlaceRow>?> = combine(repo.places(), repo.alarms()) { places, alarms ->
        places.map { p -> PlaceRow(p, alarms.count { it.placeId == p.id }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val guard = OperationGuard()
    private val _busy = MutableStateFlow(false)

    /** True from the moment save or delete starts until the edit screen is opened again (or it fails). */
    val busy: StateFlow<Boolean> = _busy

    /** Loads a place for the edit screen; opening the screen re-enables save and delete. */
    suspend fun load(id: Long): Place? {
        guard.reset()
        _busy.value = false
        return repo.allPlaces().firstOrNull { it.id == id }
    }

    private fun launchGuarded(block: suspend () -> Unit) {
        if (!guard.tryStart()) return
        _busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: Throwable) {
                guard.reset()
                _busy.value = false
                throw e
            }
        }
    }

    fun save(place: Place, onDone: () -> Unit) = launchGuarded {
        repo.upsertPlace(place)
        onPlacesChanged()
        onDone()
    }

    fun delete(id: Long, onDone: () -> Unit) = launchGuarded {
        val app = getApplication<Application>()
        // In the app scope: the unlinked alarms must be rescheduled even if the screen closes.
        ServiceLocator.appScope().launch {
            val proposalsOn = ServiceLocator.settings(app).current().proposalsOn
            val now = ZonedDateTime.now(ServiceLocator.clock())
            repo.deletePlace(id) { unlinkedFromPlace(it, now, proposalsOn) }
            ServiceLocator.scheduler(app).rescheduleAll()
        }.join()
        onPlacesChanged()
        onDone()
    }

    private suspend fun onPlacesChanged() = GeofenceRegistrar.sync(getApplication())
}
