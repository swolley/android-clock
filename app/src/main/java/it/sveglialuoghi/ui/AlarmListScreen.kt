package it.sveglialuoghi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import android.content.Context
import it.sveglialuoghi.R
import it.sveglialuoghi.location.CheckOutcome
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.canSkipNext
import it.sveglialuoghi.domain.displayName
import it.sveglialuoghi.domain.pendingSkip
import java.time.ZonedDateTime
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmListScreen(
    viewModel: AlarmListViewModel,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onPlaces: () -> Unit,
    onSettings: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deletedText = stringResource(R.string.alarm_deleted)
    val undoText = stringResource(R.string.undo)
    var menuOpen by remember { mutableStateOf(false) }
    val checking by viewModel.checking.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.checkResults.collect { outcome ->
            val (message, action) = checkMessage(context, outcome)
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = action?.first, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) action?.second?.invoke()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.menu_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_places)) },
                            onClick = { menuOpen = false; onPlaces() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_settings)) },
                            onClick = { menuOpen = false; onSettings() },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_alarm))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val s = state ?: return@Scaffold
        Column(Modifier.fillMaxSize().padding(padding)) {
        ReliabilityBanner(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { NextAlarmHeader(s) }
            item {
                ProposalsRow(
                    on = s.settings.proposalsOn,
                    hasPlaces = s.places.isNotEmpty(),
                    onPlaces = onPlaces,
                    snackbar = snackbar,
                    onToggle = viewModel::onProposalsToggled,
                    checking = checking,
                    onProposeNow = viewModel::onProposeNow,
                    onResumed = viewModel::onListResumed,
                )
            }
            items(s.alarms, key = { it.id }) { alarm ->
                val dismiss = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.Settled) return@rememberSwipeToDismissBoxState true
                        viewModel.delete(alarm)
                        scope.launch {
                            snackbar.currentSnackbarData?.dismiss()
                            val result = snackbar.showSnackbar(
                                deletedText, undoText, duration = SnackbarDuration.Long,
                            )
                            if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(alarm)
                        }
                        true
                    },
                )
                SwipeToDismissBox(
                    state = dismiss,
                    backgroundContent = {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DeleteIcon()
                            DeleteIcon()
                        }
                    },
                ) {
                    AlarmCard(
                        alarm = alarm,
                        place = s.places.firstOrNull { it.id == alarm.placeId },
                        on = isAlarmOn(alarm),
                        skipped = alarm.pendingSkip(s.now)?.takeIf { alarm.enabled }?.atZone(s.now.zone),
                        canSkip = alarm.canSkipNext(),
                        onToggle = { viewModel.toggle(alarm, it) },
                        onSkipNext = { viewModel.skipNext(alarm) },
                        onCancelSkip = { viewModel.cancelSkip(alarm) },
                        onClick = { onEdit(alarm.id) },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun DeleteIcon() {
    Icon(
        Icons.Default.Delete,
        contentDescription = stringResource(R.string.delete),
        tint = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun NextAlarmHeader(s: ListState) {
    val context = LocalContext.current
    val next = s.nextRing
    Text(
        text = if (next == null) {
            stringResource(R.string.no_active_alarm)
        } else {
            stringResource(
                R.string.next_alarm,
                dayShortName(context, next.dayOfWeek),
                formatTime(context, next.hour, next.minute),
            )
        },
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/**
 * One alarm. [skipped] is its skipped next ring, if any: the card says so and offers "Cancel
 * skip"; otherwise, with [canSkip], its menu offers "Skip next alarm".
 */
@Composable
private fun AlarmCard(
    alarm: Alarm,
    place: Place?,
    on: Boolean,
    skipped: ZonedDateTime?,
    canSkip: Boolean,
    onToggle: (Boolean) -> Unit,
    onSkipNext: () -> Unit,
    onCancelSkip: () -> Unit,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val alpha = if (on) 1f else 0.6f
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    formatTime(context, alarm.hour, alarm.minute),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                )
                val label = alarm.label.takeIf { it.isNotBlank() }
                val summary = repeatSummary(context, alarm.repeat)
                Text(
                    if (label == null) summary else stringResource(R.string.label_and_repeat, label, summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (place != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(
                            Icons.Default.Place, contentDescription = null,
                            modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(place.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (skipped != null) {
                    Text(
                        stringResource(
                            R.string.skipped_ring,
                            dayShortName(context, skipped.dayOfWeek),
                            formatTime(context, skipped.hour, skipped.minute),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (skipped != null || canSkip) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.alarm_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (skipped != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.cancel_skip)) },
                                onClick = { menuOpen = false; onCancelSkip() },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.skip_next)) },
                                onClick = { menuOpen = false; onSkipNext() },
                            )
                        }
                    }
                }
            }
            val switchLabel = stringResource(R.string.alarm_switch)
            Switch(
                checked = on, onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = switchLabel },
            )
        }
    }
}

/** The text of a manual check's result, with an optional action (label and what it does). */
private fun checkMessage(context: Context, outcome: CheckOutcome): Pair<String, Pair<String, () -> Unit>?> {
    val settings = context.getString(R.string.open_settings)
    return when (outcome) {
        CheckOutcome.ProposalsOff -> context.getString(R.string.check_off) to null
        CheckOutcome.NoPermission -> context.getString(R.string.check_no_permission) to (settings to { openAppSettings(context) })
        CheckOutcome.LocationOff -> context.getString(R.string.check_location_off) to (settings to { openLocationSettings(context) })
        CheckOutcome.NoFix -> context.getString(R.string.check_no_fix) to null
        CheckOutcome.NoPlaces -> context.getString(R.string.check_no_places) to null
        is CheckOutcome.NotInPlace -> context.getString(R.string.check_not_in_place, outcome.nearest, outcome.meters) to null
        is CheckOutcome.NoAlarmHere -> context.getString(R.string.check_no_alarm_here, outcome.place) to null
        is CheckOutcome.NothingDue -> context.getString(R.string.check_nothing_due, outcome.place, outcome.leadHours) to null
        CheckOutcome.AlreadyDone -> context.getString(R.string.check_already_done) to null
        is CheckOutcome.Proposed -> context.getString(R.string.check_proposed, outcome.count) to null
    }
}
