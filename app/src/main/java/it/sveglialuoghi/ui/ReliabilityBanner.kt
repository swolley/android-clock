package it.sveglialuoghi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import it.sveglialuoghi.R

/** Persistent red warning with the first problem; checked again on every resume. Tapping opens the fix. */
@Composable
fun ReliabilityBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readReliability(context)) }
    var volumeDialog by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = readReliability(context) }
    val problem = problems(state).firstOrNull() ?: return
    Surface(
        color = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.banner_fix_action), role = Role.Button) {
            if (problem == R.string.problem_volume_zero) volumeDialog = true else startSettings(context, fixIntent(context, problem))
        },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null)
            Text(stringResource(problem), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (volumeDialog) {
        AlertDialog(
            onDismissRequest = { volumeDialog = false },
            text = { Text(stringResource(R.string.volume_dialog_text)) },
            confirmButton = {
                TextButton(onClick = { volumeDialog = false; startSettings(context, soundSettingsIntent()) }) {
                    Text(stringResource(R.string.open_settings))
                }
            },
            dismissButton = { TextButton(onClick = { volumeDialog = false }) { Text(stringResource(R.string.not_now)) } },
        )
    }
}
