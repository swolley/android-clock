package it.sveglialuoghi.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Place
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

const val MIN_RADIUS = 100
const val MAX_RADIUS = 2000
const val DEFAULT_RADIUS = 300

/** The string resource of the first problem with the place, or null when it can be saved. */
@StringRes
fun validatePlace(name: String, lat: Double?, lon: Double?, radius: Int): Int? = when {
    name.isBlank() -> R.string.place_error_name
    lat == null || lon == null -> R.string.place_error_point
    radius !in MIN_RADIUS..MAX_RADIUS -> R.string.place_error_radius
    else -> null
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceEditScreen(
    initial: Place?,
    busy: Boolean,
    onSave: (Place) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var name by rememberSaveable(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var lat by rememberSaveable(initial?.id) { mutableStateOf(initial?.lat) }
    var lon by rememberSaveable(initial?.id) { mutableStateOf(initial?.lon) }
    var radius by rememberSaveable(initial?.id) { mutableFloatStateOf((initial?.radiusMeters ?: DEFAULT_RADIUS).toFloat()) }
    var showError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf<MapFocus?>(null) }
    var fallbackCenter by remember { mutableStateOf<MapFocus?>(null) }
    val radiusInt = radius.roundToInt()
    val error = validatePlace(name, lat, lon, radiusInt)

    val deniedText = stringResource(R.string.location_denied)
    val settingsText = stringResource(R.string.open_settings)
    val failedText = stringResource(R.string.location_failed)
    val fusedClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    val cancellation = remember { CancellationTokenSource() }
    DisposableEffect(Unit) { onDispose { cancellation.cancel() } }

    // Without a pin the map starts on the last known fix when permission is already granted.
    LaunchedEffect(Unit) {
        if (initial == null && hasLocationPermission(context)) {
            @SuppressLint("MissingPermission")
            fusedClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) fallbackCenter = MapFocus(loc.latitude, loc.longitude, 0)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchCurrent() {
        fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancellation.token)
            .addOnSuccessListener { loc ->
                if (loc == null) {
                    scope.launch { snackbar.showSnackbar(failedText) }
                } else {
                    lat = loc.latitude
                    lon = loc.longitude
                    focus = MapFocus(loc.latitude, loc.longitude, (focus?.token ?: 0) + 1)
                }
            }
            .addOnFailureListener { scope.launch { snackbar.showSnackbar(failedText) } }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) {
            fetchCurrent()
        } else {
            val activity = context.findActivity()
            val permanent = activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACCESS_FINE_LOCATION)
            scope.launch {
                if (permanent) {
                    val r = snackbar.showSnackbar(deniedText, actionLabel = settingsText)
                    if (r == SnackbarResult.ActionPerformed) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                } else {
                    snackbar.showSnackbar(deniedText)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (initial == null) R.string.place_new else R.string.place_edit)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (initial != null) {
                        IconButton(enabled = !busy, onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                    TextButton(enabled = !busy && error == null, onClick = {
                        if (error != null) {
                            showError = true
                        } else {
                            onSave(Place(initial?.id ?: 0L, name.trim(), lat!!, lon!!, radiusInt))
                        }
                    }) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.place_name)) },
                singleLine = true,
                isError = showError && error == R.string.place_error_name,
                modifier = Modifier.fillMaxWidth(),
            )
            MapPicker(
                lat = lat,
                lon = lon,
                radiusMeters = radiusInt,
                focus = focus,
                fallbackCenter = fallbackCenter,
                onPick = { la, lo -> lat = la; lon = lo },
                modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp),
            )
            OutlinedButton(
                onClick = {
                    if (hasLocationPermission(context)) {
                        fetchCurrent()
                    } else {
                        launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Place, contentDescription = null)
                Text(stringResource(R.string.place_use_current), modifier = Modifier.padding(start = 8.dp))
            }
            Text(
                stringResource(R.string.place_radius, stringResource(R.string.radius_meters, radiusInt)),
                modifier = Modifier.padding(top = 12.dp),
            )
            Slider(
                value = radius,
                onValueChange = { radius = it },
                valueRange = MIN_RADIUS.toFloat()..MAX_RADIUS.toFloat(),
            )
            if (error != null) {
                Text(
                    stringResource(error),
                    color = if (showError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (confirmDelete && initial != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.place_delete_title)) },
            text = { Text(stringResource(R.string.place_delete_message, initial.name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
