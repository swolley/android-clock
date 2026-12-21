package it.sveglialuoghi.ui

import android.app.Application
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import it.sveglialuoghi.R
import it.sveglialuoghi.location.LocationPermissions
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.OutlinedButton
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.Settings
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.location.ProposalChecks
import kotlinx.coroutines.launch

val CHECK_INTERVALS = listOf(1, 2, 3, 4)
val LEAD_RANGE = 6..24

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ServiceLocator.settings(app)
    val settings: kotlinx.coroutines.flow.Flow<Settings> = store.settings

    fun setLeadHours(hours: Int) {
        ServiceLocator.appScope().launch { store.update { it.copy(leadHours = hours.coerceIn(LEAD_RANGE)) } }
    }

    fun setCheckInterval(hours: Int) {
        val app = getApplication<Application>()
        ServiceLocator.appScope().launch {
            store.update { it.copy(checkIntervalHours = hours) }
            if (store.current().proposalsOn) ProposalChecks.updateInterval(app, hours)
        }
    }

    fun setDefaultSnooze(minutes: Int) {
        ServiceLocator.appScope().launch { store.update { it.copy(defaultSnoozeMinutes = minutes) } }
    }

    /** A normal one-time alarm about a minute from now, saved and scheduled like any other. */
    fun scheduleTestAlarm(label: String, onDone: (hour: Int, minute: Int) -> Unit) {
        val app = getApplication<Application>()
        val clock = ServiceLocator.clock()
        ServiceLocator.appScope().launch {
            val (hour, minute) = testAlarmTime(clock.instant(), clock.zone)
            ServiceLocator.repository(app).upsert(
                newAlarm(store.current().defaultSnoozeMinutes).copy(hour = hour, minute = minute, label = label, repeat = Repeat.Once),
            )
            ServiceLocator.scheduler(app).rescheduleAll()
            withContext(Dispatchers.Main) { onDone(hour, minute) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val settings by viewModel.settings.collectAsStateWithLifecycle(Settings())
    val testLabel = stringResource(R.string.test_alarm_label)
    val toastText = R.string.test_alarm_toast
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LeadHoursSlider(settings.leadHours, viewModel::setLeadHours)
            ChoiceRow(R.string.settings_check_interval, settings.checkIntervalHours, CHECK_INTERVALS, viewModel::setCheckInterval)
            ChoiceRow(R.string.settings_default_snooze, settings.defaultSnoozeMinutes, SNOOZE_CHOICES, viewModel::setDefaultSnooze)
            PermissionsSection()
            Button(
                onClick = {
                    viewModel.scheduleTestAlarm(testLabel) { h, m ->
                        Toast.makeText(context, resources.getString(toastText, formatTime(context, h, m)), Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.settings_test_alarm)) }
        }
    }
}

@Composable
private fun LeadHoursSlider(value: Int, onChange: (Int) -> Unit) {
    var drag by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Text(stringResource(R.string.settings_lead_hours, drag.roundToInt()), style = MaterialTheme.typography.titleMedium)
        Slider(
            value = drag,
            onValueChange = { drag = it },
            onValueChangeFinished = { onChange(drag.roundToInt()) },
            valueRange = LEAD_RANGE.first.toFloat()..LEAD_RANGE.last.toFloat(),
            steps = LEAD_RANGE.last - LEAD_RANGE.first - 1,
        )
    }
}

@Composable
private fun ChoiceRow(titleRes: Int, current: Int, choices: List<Int>, onPick: (Int) -> Unit) {
    Column {
        Text(stringResource(titleRes, current), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { c ->
                FilterChip(selected = c == current, onClick = { onPick(c) }, label = { Text(c.toString()) })
            }
        }
    }
}

/** What location the app may use, and a way to the system page where it can be changed. */
@Composable
private fun PermissionsSection() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    val status = remember(refresh) {
        when {
            LocationPermissions.hasBackground(context) && LocationPermissions.hasFine(context) -> R.string.settings_location_always
            LocationPermissions.hasFine(context) -> R.string.settings_location_foreground
            LocationPermissions.hasAny(context) -> R.string.settings_location_approximate
            else -> R.string.settings_location_none
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_location_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(status), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { openAppSettings(context) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.settings_app_permissions))
        }
    }
}
