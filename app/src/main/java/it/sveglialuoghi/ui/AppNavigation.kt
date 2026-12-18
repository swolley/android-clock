package it.sveglialuoghi.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place

private const val LIST = "list"
private const val EDIT = "edit/{id}"
private const val PLACES = "places"
private const val PLACE_EDIT = "place/{id}"
private const val SETTINGS = "settings"

private sealed interface PlaceLoad {
    data object Loading : PlaceLoad
    data object Missing : PlaceLoad
    data class Ready(val place: Place?) : PlaceLoad
}

/** [showListRequests]: each increase goes back to the alarm list, from wherever the user is. */
@Composable
fun AppNavigation(viewModel: AlarmListViewModel = viewModel(), showListRequests: Int = 0) {
    val nav = rememberNavController()
    LaunchedEffect(showListRequests) {
        if (showListRequests > 0) nav.popBackStack(LIST, inclusive = false)
    }
    val placesViewModel: PlacesViewModel = viewModel()
    NavHost(nav, startDestination = LIST) {
        composable(LIST) {
            AlarmListScreen(
                viewModel = viewModel,
                onAdd = { nav.navigate("edit/0") },
                onEdit = { nav.navigate("edit/$it") },
                onPlaces = { nav.navigate(PLACES) },
                onSettings = { nav.navigate(SETTINGS) },
            )
        }
        composable(EDIT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val loaded by produceState<Alarm?>(null, id) { value = viewModel.load(id) }
            val state by viewModel.state.collectAsStateWithLifecycle()
            val alarm = loaded
            if (alarm != null) {
                AlarmEditScreen(
                    initial = alarm,
                    places = state?.places.orEmpty(),
                    onSave = { edited -> viewModel.save(if (id == 0L) null else alarm, edited) { nav.popBackStack() } },
                    onCancel = { nav.popBackStack() },
                )
            }
        }
        composable(PLACES) {
            PlacesScreen(
                viewModel = placesViewModel,
                onAdd = { nav.navigate("place/0") },
                onEdit = { nav.navigate("place/$it") },
                onBack = { nav.popBackStack() },
            )
        }
        composable(PLACE_EDIT, arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
            val id = entry.arguments?.getLong("id") ?: 0L
            val loaded by produceState<PlaceLoad>(PlaceLoad.Loading, id) {
                value = if (id == 0L) PlaceLoad.Ready(null) else placesViewModel.load(id)?.let { PlaceLoad.Ready(it) } ?: PlaceLoad.Missing
            }
            val busy by placesViewModel.busy.collectAsStateWithLifecycle()
            when (val l = loaded) {
                PlaceLoad.Loading -> Unit
                PlaceLoad.Missing -> LaunchedEffect(Unit) { nav.popBackStack() }
                is PlaceLoad.Ready -> PlaceEditScreen(
                    initial = l.place,
                    busy = busy,
                    onSave = { placesViewModel.save(it) { nav.popBackStack() } },
                    onDelete = { placesViewModel.delete(id) { nav.popBackStack() } },
                    onBack = { nav.popBackStack() },
                )
            }
        }
        // Placeholder: Task 10 (settings) replaces this.
        composable(SETTINGS) { PlaceholderScreen(R.string.settings_title) { nav.popBackStack() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaceholderScreen(title: Int, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(padding)) }
}
