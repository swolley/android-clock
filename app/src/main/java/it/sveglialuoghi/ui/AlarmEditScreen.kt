package it.sveglialuoghi.ui

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Repeat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

private enum class RepeatKind { Once, Daily, Weekdays, Days, OnDemand }

private val SNOOZE_CHOICES = listOf(5, 10, 15, 20, 30)

private fun Repeat.kind() = when (this) {
    Repeat.Once -> RepeatKind.Once
    Repeat.Daily -> RepeatKind.Daily
    Repeat.Weekdays -> RepeatKind.Weekdays
    is Repeat.Days -> RepeatKind.Days
    Repeat.OnDemand -> RepeatKind.OnDemand
}

/** Edit form. [initial] may be a new alarm (id 0) or a prefilled one; [onSave] gets the edited alarm. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlarmEditScreen(
    initial: Alarm,
    places: List<Place>,
    onSave: (Alarm) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var label by remember { mutableStateOf(initial.label) }
    var kind by remember { mutableStateOf(initial.repeat.kind()) }
    var days by remember {
        mutableStateOf((initial.repeat as? Repeat.Days)?.days ?: setOf(LocalDate.now().dayOfWeek))
    }
    var ringtone by remember { mutableStateOf(initial.ringtoneUri) }
    var vibrate by remember { mutableStateOf(initial.vibrate) }
    var gradual by remember { mutableStateOf(initial.gradualVolume) }
    var snooze by remember { mutableIntStateOf(initial.snoozeMinutes) }
    var placeId by remember { mutableStateOf(initial.placeId) }
    var showTime by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val ringtoneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            ringtone = uri?.toString()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (initial.id == 0L) R.string.new_alarm else R.string.edit_alarm))
                },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(enabled = !saving, onClick = {
                        if (saving) return@TextButton
                        saving = true
                        val repeat = when (kind) {
                            RepeatKind.Once -> Repeat.Once
                            RepeatKind.Daily -> Repeat.Daily
                            RepeatKind.Weekdays -> Repeat.Weekdays
                            RepeatKind.Days -> Repeat.Days(days)
                            RepeatKind.OnDemand -> Repeat.OnDemand
                        }
                        onSave(
                            initial.copy(
                                hour = hour, minute = minute, label = label.trim(), repeat = repeat,
                                ringtoneUri = ringtone, vibrate = vibrate, gradualVolume = gradual,
                                snoozeMinutes = snooze, placeId = placeId,
                            ),
                        )
                    }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                formatTime(context, hour, minute),
                style = MaterialTheme.typography.displayLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable { showTime = true }.padding(vertical = 16.dp),
            )
            OutlinedTextField(
                value = label, onValueChange = { label = it }, singleLine = true,
                label = { Text(stringResource(R.string.alarm_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RepeatKind.entries.forEach { k ->
                    FilterChip(
                        selected = kind == k, onClick = { kind = k },
                        label = {
                            Text(
                                when (k) {
                                    RepeatKind.Once -> stringResource(R.string.repeat_once)
                                    RepeatKind.Daily -> stringResource(R.string.repeat_daily)
                                    RepeatKind.Weekdays -> repeatSummary(context, Repeat.Weekdays)
                                    RepeatKind.Days -> stringResource(R.string.repeat_days)
                                    RepeatKind.OnDemand -> stringResource(R.string.repeat_on_demand)
                                },
                            )
                        },
                    )
                }
            }
            if (kind == RepeatKind.Days) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DayOfWeek.entries.forEach { d ->
                        DayChip(d, selected = d in days) { on ->
                            // At least one day stays selected.
                            if (on) days = days + d else if (days.size > 1) days = days - d
                        }
                    }
                }
            }
            RingtoneRow(ringtone) {
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(
                        RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    )
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, ringtone?.let(Uri::parse))
                ringtoneLauncher.launch(intent)
            }
            SwitchRow(stringResource(R.string.alarm_vibration), vibrate) { vibrate = it }
            SwitchRow(stringResource(R.string.alarm_gradual_volume), gradual) { gradual = it }
            Text(stringResource(R.string.alarm_snooze), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SNOOZE_CHOICES.forEach { m ->
                    FilterChip(
                        selected = snooze == m, onClick = { snooze = m },
                        label = { Text(stringResource(R.string.minutes_short, m)) },
                    )
                }
            }
            PlaceDropdown(places, placeId) { placeId = it }
        }
    }

    if (showTime) {
        val pickerState = rememberTimePickerState(hour, minute, DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    hour = pickerState.hour
                    minute = pickerState.minute
                    showTime = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text(stringResource(R.string.cancel)) } },
            text = { TimePicker(state = pickerState) },
        )
    }
}

@Composable
private fun DayChip(day: DayOfWeek, selected: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val locale = context.appLocale()
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .size(40.dp)
            .semantics { contentDescription = day.getDisplayName(TextStyle.FULL, locale) }
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = onChange),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(day.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RingtoneRow(uri: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val defaultName = stringResource(R.string.ringtone_default)
    val name = remember(uri) {
        uri?.let { runCatching { RingtoneManager.getRingtone(context, Uri.parse(it))?.getTitle(context) }.getOrNull() }
            ?: defaultName
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Text(stringResource(R.string.alarm_ringtone), style = MaterialTheme.typography.labelLarge)
        Text(name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun PlaceDropdown(places: List<Place>, selected: Long?, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val noPlace = stringResource(R.string.no_place)
    val current = places.firstOrNull { it.id == selected }?.name ?: noPlace
    Column {
        Text(stringResource(R.string.alarm_place), style = MaterialTheme.typography.labelLarge)
        Box {
            Text(
                current,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { open = true }.padding(vertical = 8.dp),
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(noPlace) }, onClick = { open = false; onSelect(null) })
                places.forEach { p ->
                    DropdownMenuItem(text = { Text(p.name) }, onClick = { open = false; onSelect(p.id) })
                }
            }
        }
    }
}
