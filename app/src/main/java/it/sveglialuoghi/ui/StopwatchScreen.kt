package it.sveglialuoghi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.MAX_LAPS
import it.sveglialuoghi.domain.lapExtremes
import it.sveglialuoghi.domain.stopwatchText

/** Digits of equal width, so running figures do not shake. */
private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

@Composable
fun StopwatchScreen(onPlaces: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val controller = remember { ServiceLocator.stopwatch(context) }
    val watch by ServiceLocator.clockStore(context).stopwatch.collectAsStateWithLifecycle()
    val now by rememberMoment(everyMillis = 33, ticking = watch.running)
    val elapsed = watch.elapsed(now)
    Scaffold(topBar = { HomeTopBar(R.string.tab_stopwatch, onPlaces, onSettings) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stopwatchText(elapsed),
                style = MaterialTheme.typography.displayLarge.tabular(),
                maxLines = 1,
                modifier = Modifier.padding(vertical = 40.dp),
            )
            val lapTimes = watch.lapTimes()
            val extremes = lapExtremes(lapTimes)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 24.dp)) {
                if (lapTimes.isNotEmpty()) {
                    // The lap in progress.
                    item { LapRow(lapTimes.size + 1, elapsed - watch.laps.last(), elapsed, note = null) }
                }
                items(lapTimes.indices.reversed().toList(), key = { it }) { i ->
                    val note = when (i) {
                        extremes?.first -> R.string.lap_fastest
                        extremes?.second -> R.string.lap_slowest
                        else -> null
                    }
                    LapRow(i + 1, lapTimes[i], watch.laps[i], note)
                }
            }
            Row(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val big = Modifier.weight(1f).height(64.dp)
                if (watch.running) {
                    FilledTonalButton(onClick = controller::lap, enabled = watch.laps.size < MAX_LAPS, modifier = big) {
                        Icon(painterResource(R.drawable.ic_lap), contentDescription = null)
                        Text(stringResource(R.string.lap), Modifier.padding(start = 8.dp))
                    }
                    Button(onClick = controller::pause, modifier = big) {
                        Icon(painterResource(R.drawable.ic_pause), contentDescription = null)
                        Text(stringResource(R.string.pause), Modifier.padding(start = 8.dp))
                    }
                } else {
                    if (!watch.isZero) {
                        FilledTonalButton(onClick = controller::reset, modifier = big) { Text(stringResource(R.string.reset)) }
                    }
                    Button(onClick = controller::start, modifier = big) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(stringResource(if (watch.isZero) R.string.start else R.string.resume), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LapRow(number: Int, time: Long, total: Long, note: Int?) {
    val color = when (note) {
        R.string.lap_fastest -> MaterialTheme.colorScheme.primary
        R.string.lap_slowest -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.lap_number, number), style = MaterialTheme.typography.bodyLarge, color = color)
            note?.let { Text(stringResource(it), style = MaterialTheme.typography.labelMedium, color = color) }
        }
        Text(stopwatchText(time), style = MaterialTheme.typography.bodyLarge.tabular(), color = color, modifier = Modifier.weight(1f))
        Text(stopwatchText(total), style = MaterialTheme.typography.bodyLarge.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}
