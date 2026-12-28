package it.sveglialuoghi.ui

import it.sveglialuoghi.BuildConfig
import it.sveglialuoghi.clock.ScreensaverActivity
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.TextButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import it.sveglialuoghi.clock.Cities
import it.sveglialuoghi.data.ClockOptions
import it.sveglialuoghi.data.StopControl
import it.sveglialuoghi.data.VolumeButtons
import java.time.DayOfWeek
import java.time.format.TextStyle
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
private val SILENCE_CHOICES = listOf(1, 5, 10, 15, 20, 25, 0)
private val UPCOMING_CHOICES = listOf(0, 30, 60, 120)
private val WEEK_STARTS = listOf(0, 6, 7, 1)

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

    /** The notification before an alarm: set again for every alarm at once. */
    fun setUpcoming(minutes: Int) {
        val app = getApplication<Application>()
        ServiceLocator.clockStore(app).updateOptions { it.copy(upcomingMinutes = minutes) }
        ServiceLocator.appScope().launch { ServiceLocator.scheduler(app).rescheduleAll() }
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
fun SettingsScreen(onBack: () -> Unit, onHomeCity: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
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
            val options by ServiceLocator.clockStore(context).options.collectAsStateWithLifecycle()
            SectionTitle(R.string.settings_alarms)
            AlarmOptions(options, viewModel::setUpcoming)
            ChoiceRow(R.string.settings_default_snooze, settings.defaultSnoozeMinutes, SNOOZE_CHOICES, viewModel::setDefaultSnooze)
            SectionTitle(R.string.settings_clock)
            ClockSection(options, onHomeCity)
            SectionTitle(R.string.screensaver)
            ScreensaverSection(options)
            SectionTitle(R.string.settings_timers)
            RingtoneRow(R.string.timer_sound, options.timerSound) { uri -> changeOptions(context) { it.copy(timerSound = uri) } }
            SwitchRow(stringResource(R.string.alarm_vibration), options.timerVibrate) { on -> changeOptions(context) { it.copy(timerVibrate = on) } }
            SwitchRow(stringResource(R.string.alarm_gradual_volume), options.timerGradual) { on -> changeOptions(context) { it.copy(timerGradual = on) } }
            SectionTitle(R.string.settings_places)
            LeadHoursSlider(settings.leadHours, viewModel::setLeadHours)
            ChoiceRow(R.string.settings_check_interval, settings.checkIntervalHours, CHECK_INTERVALS, viewModel::setCheckInterval)
            PermissionsSection()
            Button(
                onClick = {
                    viewModel.scheduleTestAlarm(testLabel) { h, m ->
                        Toast.makeText(context, resources.getString(toastText, formatTime(context, h, m)), Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.settings_test_alarm)) }
            Text(
                stringResource(R.string.app_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun AlarmOptions(options: ClockOptions, onUpcoming: (Int) -> Unit) {
    val context = LocalContext.current
    AlarmVolumeSlider()
    MenuRow(
        R.string.settings_silence_after, options.silenceAfterMinutes, SILENCE_CHOICES,
        label = { if (it == 0) stringResource(R.string.settings_never_silence) else stringResource(R.string.minutes_short, it) },
    ) { minutes -> changeOptions(context) { it.copy(silenceAfterMinutes = minutes) } }
    MenuRow(
        R.string.settings_upcoming, options.upcomingMinutes, UPCOMING_CHOICES,
        label = {
            when {
                it == 0 -> stringResource(R.string.upcoming_off)
                it < 60 -> stringResource(R.string.upcoming_minutes, it)
                else -> stringResource(R.string.upcoming_hours, it / 60)
            }
        },
        onPick = onUpcoming,
    )
    MenuRow(
        R.string.settings_stop_control, options.stopControl, StopControl.entries,
        label = { stringResource(if (it == StopControl.SLIDE) R.string.stop_control_slide else R.string.stop_control_buttons) },
    ) { control -> changeOptions(context) { it.copy(stopControl = control) } }
    MenuRow(
        R.string.settings_volume_buttons, options.volumeButtons, VolumeButtons.entries,
        label = {
            stringResource(
                when (it) {
                    VolumeButtons.VOLUME -> R.string.volume_buttons_volume
                    VolumeButtons.SNOOZE -> R.string.volume_buttons_snooze
                    VolumeButtons.STOP -> R.string.volume_buttons_stop
                },
            )
        },
    ) { action -> changeOptions(context) { it.copy(volumeButtons = action) } }
    MenuRow(
        R.string.settings_week_start, options.weekStart, WEEK_STARTS,
        label = {
            if (it == 0) stringResource(R.string.automatic)
            else DayOfWeek.of(it).getDisplayName(TextStyle.FULL_STANDALONE, context.appLocale())
        },
    ) { day -> changeOptions(context) { it.copy(weekStart = day) } }
}

/** The system's alarm volume, shared by alarms and timers. */
@Composable
private fun AlarmVolumeSlider() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_ALARM)) }
    // It may be changed elsewhere meanwhile.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { volume = audio.getStreamVolume(AudioManager.STREAM_ALARM) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_ALARM).coerceAtLeast(1) }
    Column {
        Text(stringResource(R.string.settings_alarm_volume), style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = volume.toFloat(),
            onValueChange = { v ->
                try {
                    audio.setStreamVolume(AudioManager.STREAM_ALARM, v.roundToInt(), 0)
                } catch (e: SecurityException) {
                    Log.w("SettingsScreen", "Alarm volume locked by Do Not Disturb", e)
                }
                // The system may keep it above zero.
                volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            },
            valueRange = 0f..max.toFloat(),
        )
    }
}

@Composable
private fun ClockSection(options: ClockOptions, onHomeCity: () -> Unit) {
    val context = LocalContext.current
    ClockStyleRow(options.analogClock) { analog -> changeOptions(context) { it.copy(analogClock = analog) } }
    SwitchRow(stringResource(R.string.settings_show_seconds), options.showSeconds) { on -> changeOptions(context) { it.copy(showSeconds = on) } }
    val home by produceState<String?>(null, options.homeCity) {
        value = withContext(Dispatchers.Default) { Cities.find(context, listOfNotNull(options.homeCity)).firstOrNull()?.name }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { ValueRow(stringResource(R.string.home_clock), home ?: stringResource(R.string.none), onHomeCity) }
        if (options.homeCity != null) {
            TextButton(onClick = { changeOptions(context) { it.copy(homeCity = null) } }) { Text(stringResource(R.string.remove)) }
        }
    }
    ValueRow(stringResource(R.string.settings_date_time), null) { startSettings(context, Intent(android.provider.Settings.ACTION_DATE_SETTINGS)) }
}

@Composable
private fun ClockStyleRow(analog: Boolean, onPick: (Boolean) -> Unit) = MenuRow(
    R.string.settings_clock_style, analog, listOf(false, true),
    label = { stringResource(if (it) R.string.style_analog else R.string.style_digital) },
    onPick = onPick,
)

@Composable
private fun ScreensaverSection(options: ClockOptions) {
    val context = LocalContext.current
    ClockStyleRow(options.screensaverAnalog) { analog -> changeOptions(context) { it.copy(screensaverAnalog = analog) } }
    SwitchRow(stringResource(R.string.screensaver_night), options.screensaverNight) { on -> changeOptions(context) { it.copy(screensaverNight = on) } }
    ValueRow(stringResource(R.string.screensaver_show), null) { context.startActivity(Intent(context, ScreensaverActivity::class.java)) }
    ValueRow(stringResource(R.string.screensaver_enable), stringResource(R.string.screensaver_enable_hint)) {
        startSettings(context, Intent(android.provider.Settings.ACTION_DREAM_SETTINGS))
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
