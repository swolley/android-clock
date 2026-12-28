package it.sveglialuoghi.ui

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.clock.DualClockWidget
import it.sveglialuoghi.data.ClockOptions
import it.sveglialuoghi.domain.Moment
import kotlinx.coroutines.delay

enum class HomeTab(@StringRes val title: Int, @DrawableRes val icon: Int) {
    ALARM(R.string.tab_alarm, R.drawable.ic_stat_alarm),
    CLOCK(R.string.tab_clock, R.drawable.ic_tab_clock),
    TIMER(R.string.tab_timer, R.drawable.ic_tab_timer),
    STOPWATCH(R.string.tab_stopwatch, R.drawable.ic_tab_stopwatch),
}

/** The four tabs with the bar at the bottom. */
@Composable
fun HomeScreen(tab: HomeTab, onTab: (HomeTab) -> Unit, content: @Composable (HomeTab) -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar {
                HomeTab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { onTab(t) },
                        icon = { Icon(painterResource(t.icon), contentDescription = null) },
                        label = { Text(stringResource(t.title)) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) { content(tab) }
    }
}

/** Title and menu, the same on every tab. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeTopBar(@StringRes title: Int, onPlaces: () -> Unit, onSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(stringResource(title)) },
        actions = {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu_more))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_places)) }, onClick = { open = false; onPlaces() })
                DropdownMenuItem(text = { Text(stringResource(R.string.menu_settings)) }, onClick = { open = false; onSettings() })
            }
        },
    )
}

/** The current moment, read again every [everyMillis] while [ticking] and on screen. */
@Composable
fun rememberMoment(everyMillis: Long, ticking: Boolean = true): State<Moment> {
    val context = LocalContext.current
    val moment = remember { mutableStateOf(ServiceLocator.moment(context)) }
    LaunchedEffect(everyMillis, ticking) {
        moment.value = ServiceLocator.moment(context)
        while (ticking) {
            delay(everyMillis)
            moment.value = ServiceLocator.moment(context)
        }
    }
    return moment
}

fun changeOptions(context: Context, change: (ClockOptions) -> ClockOptions) {
    ServiceLocator.clockStore(context).updateOptions(change)
    DualClockWidget.refresh(context)
}

fun changeCities(context: Context, change: (List<String>) -> List<String>) {
    ServiceLocator.clockStore(context).updateCities(change)
    DualClockWidget.refresh(context)
}
