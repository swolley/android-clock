package it.sveglialuoghi.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Place
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PlaceRow(val place: Place, val linkedAlarms: Int)

class PlacesViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = ServiceLocator.repository(app)

    /** Null until the first emission. */
    val rows: StateFlow<List<PlaceRow>?> = combine(repo.places(), repo.alarms()) { places, alarms ->
        places.map { p -> PlaceRow(p, alarms.count { it.placeId == p.id }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun load(id: Long): Place? = repo.allPlaces().firstOrNull { it.id == id }

    fun save(place: Place, onDone: () -> Unit) = viewModelScope.launch {
        repo.upsertPlace(place)
        onPlacesChanged()
        onDone()
    }

    fun delete(id: Long, onDone: () -> Unit) = viewModelScope.launch {
        repo.deletePlace(id) // unlinks the alarms of this place
        ServiceLocator.scheduler(getApplication()).rescheduleAll()
        onPlacesChanged()
        onDone()
    }

    private fun onPlacesChanged() {
        // Task 8: GeofenceRegistrar.sync(getApplication())
    }
}
