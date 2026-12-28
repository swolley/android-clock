package it.sveglialuoghi.ui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import it.sveglialuoghi.R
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
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place

private const val LIST = "list"
private const val EDIT = "edit/{id}"
private const val PLACES = "places"
private const val PLACE_EDIT = "place/{id}"
private const val SETTINGS = "settings"
private const val ADD_CITY = "city/add"
private const val HOME_CITY = "city/home"

private sealed interface PlaceLoad {
    data object Loading : PlaceLoad
    data object Missing : PlaceLoad
    data class Ready(val place: Place?) : PlaceLoad
}

/** [showListRequests]: each increase goes back to [requestedTab], from wherever the user is. */
@Composable
fun AppNavigation(viewModel: AlarmListViewModel = viewModel(), showListRequests: Int = 0, requestedTab: HomeTab = HomeTab.ALARM) {
    val context = LocalContext.current
    val listState by viewModel.state.collectAsStateWithLifecycle()
    val settings = listState?.settings ?: return
    if (!settings.onboardingDone) {
        OnboardingScreen(onFinished = {
            ServiceLocator.appScope().launch { ServiceLocator.settings(context).update { it.copy(onboardingDone = true) } }
        })
        return
    }
    val nav = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(requestedTab) }
    var handledRequests by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(showListRequests) {
        // After a rotation the count starts from zero again.
        if (showListRequests > 0 && showListRequests != handledRequests) {
            nav.popBackStack(LIST, inclusive = false)
            tab = requestedTab
        }
        handledRequests = showListRequests
    }
    val placesViewModel: PlacesViewModel = viewModel()
    NavHost(nav, startDestination = LIST) {
        composable(LIST) {
            val onPlaces = { nav.navigate(PLACES) }
            val onSettings = { nav.navigate(SETTINGS) }
            HomeScreen(tab, onTab = { tab = it }) { shown ->
                when (shown) {
                    HomeTab.ALARM -> AlarmListScreen(
                        viewModel = viewModel,
                        onAdd = { nav.navigate("edit/0") },
                        onEdit = { nav.navigate("edit/$it") },
                        onPlaces = onPlaces,
                        onSettings = onSettings,
                    )
                    HomeTab.CLOCK -> WorldClockScreen(onAdd = { nav.navigate(ADD_CITY) }, onPlaces, onSettings)
                    HomeTab.TIMER -> TimerScreen(onPlaces, onSettings)
                    HomeTab.STOPWATCH -> StopwatchScreen(onPlaces, onSettings)
                }
            }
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
                    proposalsOn = state?.settings?.proposalsOn == true,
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
        composable(SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }, onHomeCity = { nav.navigate(HOME_CITY) }) }
        composable(ADD_CITY) {
            CityPickerScreen(R.string.add_city, onBack = { nav.popBackStack() }) { city ->
                changeCities(context) { if (city.id in it) it else it + city.id }
                nav.popBackStack()
            }
        }
        composable(HOME_CITY) {
            CityPickerScreen(R.string.home_clock, onBack = { nav.popBackStack() }) { city ->
                changeOptions(context) { it.copy(homeCity = city.id) }
                nav.popBackStack()
            }
        }
    }
}
