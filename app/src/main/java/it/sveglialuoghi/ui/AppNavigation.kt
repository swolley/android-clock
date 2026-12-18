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

private const val LIST = "list"
private const val EDIT = "edit/{id}"
private const val PLACES = "places"
private const val SETTINGS = "settings"

@Composable
fun AppNavigation(viewModel: AlarmListViewModel = viewModel()) {
    val nav = rememberNavController()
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
        // Placeholders: Task 7 (places) and Task 10 (settings) replace these.
        composable(PLACES) { PlaceholderScreen(R.string.places_title) { nav.popBackStack() } }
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
