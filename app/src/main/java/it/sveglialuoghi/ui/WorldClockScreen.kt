package it.sveglialuoghi.ui

import androidx.compose.foundation.layout.size
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.clock.Cities
import it.sveglialuoghi.clock.City
import it.sveglialuoghi.domain.zoneDifference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.Locale
import kotlin.math.abs

@Composable
fun WorldClockScreen(onAdd: () -> Unit, onPlaces: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val store = ServiceLocator.clockStore(context)
    val ids by store.cities.collectAsStateWithLifecycle()
    val options by store.options.collectAsStateWithLifecycle()
    val cities by produceState(emptyList<City>(), ids) { value = withContext(Dispatchers.Default) { Cities.find(context, ids) } }
    val home by produceState<City?>(null, options.homeCity) {
        value = withContext(Dispatchers.Default) { Cities.find(context, listOfNotNull(options.homeCity)).firstOrNull() }
    }
    val moment by rememberMoment(everyMillis = 250)
    val at = Instant.ofEpochMilli(moment.wall)
    // Read at every tick: the phone's zone may change while travelling.
    val here = ServiceLocator.clock().zone

    Scaffold(
        topBar = { HomeTopBar(R.string.tab_clock, onPlaces, onSettings) },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_city)) }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            // Room for the button under the last city.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { LocalTime(at.atZone(here), options.showSeconds, options.analogClock) }
            home?.let { city ->
                if (zoneDifference(at, here, city.zone).minutes != 0) {
                    item { CityCard(city, at, here, note = stringResource(R.string.home_clock), menu = {}) }
                }
            }
            itemsIndexed(cities, key = { _, city -> city.id }) { index, city ->
                CityCard(city, at, here, note = null) {
                    CityMenu(
                        city,
                        onUp = if (index > 0) ({ changeCities(context) { it.swapped(city.id, cities[index - 1].id) } }) else null,
                        onDown = if (index < cities.lastIndex) ({ changeCities(context) { it.swapped(city.id, cities[index + 1].id) } }) else null,
                        onRemove = { changeCities(context) { it - city.id } },
                    )
                }
            }
        }
    }
}

private fun List<String>.swapped(a: String, b: String): List<String> {
    if (a !in this || b !in this) return this
    return toMutableList().also { Collections.swap(it, indexOf(a), indexOf(b)) }
}

@Composable
private fun LocalTime(now: ZonedDateTime, seconds: Boolean, analog: Boolean) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (analog) {
            AnalogClock(now, seconds, Modifier.padding(bottom = 16.dp).size(220.dp))
        } else {
            Text(
                clockText(context, now, seconds),
                style = if (seconds) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displayLarge,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            dateText(context, now),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CityCard(city: City, at: Instant, here: ZoneId, note: String?, menu: @Composable () -> Unit) {
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(city.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(note, differenceText(context, at, here, city.zone)).joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                clockText(context, at.atZone(city.zone), seconds = false),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            menu()
        }
    }
}

@Composable
private fun CityMenu(city: City, onUp: (() -> Unit)?, onDown: (() -> Unit)?, onRemove: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.city_options, city.name))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            onUp?.let { DropdownMenuItem(text = { Text(stringResource(R.string.move_up)) }, onClick = { open = false; it() }) }
            onDown?.let { DropdownMenuItem(text = { Text(stringResource(R.string.move_down)) }, onClick = { open = false; it() }) }
            DropdownMenuItem(text = { Text(stringResource(R.string.remove)) }, onClick = { open = false; onRemove() })
        }
    }
}

/** Time of day in the phone's 12 or 24 hour format, with seconds if asked. */
internal fun clockText(context: Context, time: ZonedDateTime, seconds: Boolean): String {
    if (!seconds) return formatTime(context, time.hour, time.minute)
    val skeleton = if (DateFormat.is24HourFormat(context)) "Hms" else "hms"
    return time.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(context.appLocale(), skeleton).asJavaPattern(), context.appLocale()))
}

/** Weekday, day and month, in full. */
internal fun dateText(context: Context, time: ZonedDateTime): String =
    time.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(context.appLocale(), "EEEEdMMMM"), context.appLocale()))

/** Newer Android patterns may use "b" or "B" for the day period, which java.time before Android 14 rejects. */
private fun String.asJavaPattern() = replace('b', 'a').replace('B', 'a')

/** "+5:30 h, tomorrow". */
internal fun differenceText(context: Context, at: Instant, here: ZoneId, there: ZoneId): String {
    val difference = zoneDifference(at, here, there)
    if (difference.minutes == 0) return context.getString(R.string.same_time)
    val minutes = abs(difference.minutes)
    val amount = if (minutes % 60 == 0) "${minutes / 60}" else String.format(Locale.ROOT, "%d:%02d", minutes / 60, minutes % 60)
    val offset = context.getString(if (difference.minutes > 0) R.string.hours_ahead else R.string.hours_behind, amount)
    val day = when {
        difference.days > 0 -> R.string.tomorrow
        difference.days < 0 -> R.string.yesterday
        else -> null
    }
    return listOfNotNull(offset, day?.let(context::getString)).joinToString(", ")
}
