package it.sveglialuoghi.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import it.sveglialuoghi.R
import it.sveglialuoghi.location.LocationPermissions
import it.sveglialuoghi.location.ProposalCheck
import kotlinx.coroutines.launch

private data class PermissionState(val fine: Boolean, val background: Boolean, val notifications: Boolean, val locationOn: Boolean)

private fun readPermissions(context: Context) = PermissionState(
    fine = LocationPermissions.hasFine(context),
    background = LocationPermissions.hasBackground(context),
    notifications = LocationPermissions.hasNotifications(context),
    locationOn = ProposalCheck.isLocationEnabled(context),
)

internal fun openAppSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

internal fun openLocationSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

private fun openNotificationSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

/**
 * The "Place suggestions" switch. Switching on first asks for precise location (without it the
 * switch stays off), then notifications (Android 13+), then explains and asks for background
 * location (Android 10+; on 11+ the system opens the app's settings). Proposals are switched on
 * whatever the answer to the last two: a persistent hint says what is missing. With no place
 * saved there is nothing to propose: the switch cannot be switched on, no permission is asked,
 * and a hint leads to the places screen.
 */
@Composable
fun ProposalsRow(
    on: Boolean,
    hasPlaces: Boolean,
    onPlaces: () -> Unit,
    snackbar: SnackbarHostState,
    onToggle: (Boolean) -> Unit,
    checking: Boolean,
    onProposeNow: () -> Unit,
    onResumed: (permissionsChanged: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf(readPermissions(context)) }
    var explainBackground by rememberSaveable { mutableStateOf(false) }
    val deniedText = stringResource(R.string.proposals_location_denied)
    val settingsText = stringResource(R.string.open_settings)

    // Back to the list (e.g. from the system settings): refresh the hints and the geofences.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = readPermissions(context)
        val locationChanged = now.fine != permissions.fine || now.background != permissions.background || now.locationOn != permissions.locationOn
        permissions = now
        if (on) onResumed(locationChanged)
    }

    fun switchOn() {
        permissions = readPermissions(context)
        onToggle(true)
    }

    val backgroundLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { switchOn() }

    fun askBackground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !LocationPermissions.hasBackground(context)) {
            explainBackground = true
        } else {
            switchOn()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askBackground() }

    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !LocationPermissions.hasNotifications(context)) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            askBackground()
        }
    }

    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            askNotifications()
        } else {
            permissions = readPermissions(context)
            val activity = context.findActivity()
            val permanent = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
            scope.launch {
                if (permanent) {
                    if (snackbar.showSnackbar(deniedText, actionLabel = settingsText) == SnackbarResult.ActionPerformed) {
                        openAppSettings(context)
                    }
                } else {
                    snackbar.showSnackbar(deniedText)
                }
            }
        }
    }

    fun toggle(target: Boolean) {
        when {
            !target -> onToggle(false)
            LocationPermissions.hasFine(context) -> askNotifications()
            else -> locationLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    if (explainBackground) {
        AlertDialog(
            onDismissRequest = { explainBackground = false; switchOn() },
            title = { Text(stringResource(R.string.background_location_title)) },
            text = { Text(stringResource(R.string.background_location_text)) },
            confirmButton = {
                TextButton(onClick = {
                    explainBackground = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        switchOn()
                    }
                }) { Text(stringResource(R.string.continue_action)) }
            },
            dismissButton = {
                TextButton(onClick = { explainBackground = false; switchOn() }) { Text(stringResource(R.string.not_now)) }
            },
        )
    }

    // Switching off is always allowed, e.g. after the last place was deleted.
    val canToggle = on || hasPlaces
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = canToggle) { toggle(!on) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.proposals_switch),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = on, onCheckedChange = ::toggle, enabled = canToggle)
        }
        if (!hasPlaces) Hint(R.string.proposals_hint_no_places, onClick = onPlaces)
        if (on) {
            when {
                !permissions.fine -> Hint(R.string.proposals_hint_no_location) { openAppSettings(context) }
                !permissions.background -> Hint(R.string.proposals_hint_no_background) { openAppSettings(context) }
            }
            if (permissions.fine && !permissions.locationOn) Hint(R.string.proposals_hint_location_off) { openLocationSettings(context) }
            if (!permissions.notifications) Hint(R.string.proposals_hint_no_notifications) { openNotificationSettings(context) }
            Button(onClick = onProposeNow, enabled = !checking, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(if (checking) R.string.propose_checking else R.string.propose_now))
            }
        }
    }
}

@Composable
private fun Hint(@StringRes text: Int, onClick: () -> Unit) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
    )
}
