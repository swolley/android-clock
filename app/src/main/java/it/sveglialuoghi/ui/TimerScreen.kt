package it.sveglialuoghi.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.clock.TimerController
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.TimerInput
import it.sveglialuoghi.domain.TimerState
import it.sveglialuoghi.domain.countdownText

private val KEYS = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))

/** The timers, or the keypad when there is none or a new one is being added. */
@Composable
fun TimerScreen(onPlaces: () -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    val controller = remember { ServiceLocator.timers(context) }
    val timers by ServiceLocator.clockStore(context).timers.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    val keypad = adding || timers.isEmpty()
    BackHandler(enabled = adding && timers.isNotEmpty()) { adding = false }

    Scaffold(
        topBar = { HomeTopBar(R.string.tab_timer, onPlaces, onSettings) },
        floatingActionButton = {
            if (!keypad) {
                FloatingActionButton(onClick = { adding = true }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_timer))
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // A timer needs the same permissions and volume as an alarm.
            ReliabilityBanner(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            if (keypad) {
                Keypad(
                    onStart = { controller.create(it); adding = false },
                    onCancel = if (timers.isEmpty()) null else ({ adding = false }),
                )
            } else {
                TimerList(timers, controller)
            }
        }
    }
}

@Composable
private fun Keypad(onStart: (Long) -> Unit, onCancel: (() -> Unit)?) {
    var digits by rememberSaveable { mutableStateOf("") }
    val input = TimerInput(digits)
    fun press(key: String) { digits = TimerInput(digits).plus(key).digits }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "%02d%s %02d%s %02d%s".format(
                input.hours, stringResource(R.string.timer_hours),
                input.minutes, stringResource(R.string.timer_minutes),
                input.seconds, stringResource(R.string.timer_seconds),
            ),
            style = MaterialTheme.typography.displayMedium,
            color = if (digits.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        Column(Modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KEYS.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { Key(Modifier.weight(1f), onClick = { press(it) }) { Text(it, style = MaterialTheme.typography.headlineMedium) } }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Key(Modifier.weight(1f), onClick = { press("00") }) { Text("00", style = MaterialTheme.typography.headlineMedium) }
                Key(Modifier.weight(1f), onClick = { press("0") }) { Text("0", style = MaterialTheme.typography.headlineMedium) }
                Key(Modifier.weight(1f), onClick = { digits = TimerInput(digits).backspace().digits }) {
                    Icon(painterResource(R.drawable.ic_backspace), contentDescription = stringResource(R.string.backspace))
                }
            }
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            onCancel?.let { TextButton(onClick = it, modifier = Modifier.height(56.dp)) { Text(stringResource(R.string.cancel)) } }
            Button(onClick = { onStart(input.millis) }, enabled = input.millis > 0, modifier = Modifier.height(56.dp)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.start), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Key(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(64.dp), contentPadding = PaddingValues(0.dp)) { content() }
}

@Composable
private fun TimerList(timers: List<ClockTimer>, controller: TimerController) {
    val now by rememberMoment(everyMillis = 200, ticking = timers.any { it.since != null })
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(timers, key = { it.id }) { TimerCard(it, now, controller, onRename = { renaming = it.id }) }
    }
    timers.firstOrNull { it.id == renaming }?.let { timer ->
        var text by rememberSaveable(timer.id) { mutableStateOf(timer.label) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.timer_label)) },
            text = { OutlinedTextField(text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { controller.rename(timer.id, text); renaming = null }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun TimerCard(timer: ClockTimer, now: Moment, controller: TimerController, onRename: () -> Unit) {
    val left = timer.remaining(now)
    val expired = timer.state == TimerState.EXPIRED
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    timer.label.ifBlank { stringResource(R.string.timer_add_label) },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).clickable(onClick = onRename).padding(vertical = 8.dp),
                )
                IconButton(onClick = { controller.delete(timer.id) }) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.timer_delete))
                }
            }
            Text(
                countdownText(if (timer.state == TimerState.RUNNING) left.coerceAtLeast(0) else left),
                style = MaterialTheme.typography.displayMedium,
                color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            // Lengthened timers can have more left than their length.
            val whole = maxOf(timer.length, timer.left, 1L)
            LinearProgressIndicator(
                progress = { (left.toFloat() / whole).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (timer.state) {
                    TimerState.RUNNING -> Button(onClick = { controller.pause(timer.id) }) {
                        Icon(painterResource(R.drawable.ic_pause), contentDescription = null, Modifier.size(20.dp))
                        Text(stringResource(R.string.pause), Modifier.padding(start = 4.dp))
                    }
                    TimerState.EXPIRED -> Button(onClick = { controller.reset(timer.id) }) { Text(stringResource(R.string.ringing_stop)) }
                    else -> Button(onClick = { controller.start(timer.id) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, Modifier.size(20.dp))
                        Text(
                            stringResource(if (timer.state == TimerState.PAUSED) R.string.resume else R.string.start),
                            Modifier.padding(start = 4.dp),
                        )
                    }
                }
                if (timer.state != TimerState.RESET) {
                    FilledTonalButton(onClick = { controller.plusMinute(timer.id) }) { Text(stringResource(R.string.plus_minute)) }
                }
                if (timer.state == TimerState.PAUSED) {
                    TextButton(onClick = { controller.reset(timer.id) }) { Text(stringResource(R.string.reset)) }
                }
            }
        }
    }
}
