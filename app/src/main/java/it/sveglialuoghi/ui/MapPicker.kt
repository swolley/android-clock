package it.sveglialuoghi.ui

import android.content.Context
import android.view.MotionEvent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import it.sveglialuoghi.BuildConfig
import it.sveglialuoghi.R
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.io.File

/** A request to move the camera; a new [token] re-triggers it even for the same coordinates. */
data class MapFocus(val lat: Double, val lon: Double, val token: Int)

private val ITALY = GeoPoint(41.9, 12.5)
private const val ITALY_ZOOM = 6.0
private const val PLACE_ZOOM = 16.0

/** osmdroid keeps its tile cache in the app cache dir, so no storage permission is needed. */
private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    config.userAgentValue = BuildConfig.APPLICATION_ID
    val base = File(context.cacheDir, "osmdroid")
    config.osmdroidBasePath = base
    config.osmdroidTileCache = File(base, "tiles")
}

/**
 * Map where a tap places the pin. Draws the pin and a circle of [radiusMeters] around it.
 * [fallbackCenter] (last known fix) is used as the start view only while there is no pin.
 */
@Composable
fun MapPicker(
    lat: Double?,
    lon: Double?,
    radiusMeters: Int,
    focus: MapFocus?,
    fallbackCenter: MapFocus?,
    onPick: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onPickState by rememberUpdatedState(onPick)
    val primary = MaterialTheme.colorScheme.primary
    val description = stringResource(R.string.map_description)
    val map = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            contentDescription = description
            controller.setZoom(if (lat != null && lon != null) PLACE_ZOOM else ITALY_ZOOM)
            controller.setCenter(if (lat != null && lon != null) GeoPoint(lat, lon) else ITALY)
            // Inside a Compose column the map must keep the pan/zoom gestures to itself.
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
            overlays.add(
                MapEventsOverlay(object : MapEventsReceiver {
                    override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                        onPickState(p.latitude, p.longitude)
                        return true
                    }
                    override fun longPressHelper(p: GeoPoint) = false
                }),
            )
        }
    }
    var movedToFallback by remember { mutableStateOf(false) }
    var lastFocusToken by remember { mutableStateOf<Int?>(null) }

    DisposableEffect(lifecycle, map) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) map.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            map.onPause()
            map.onDetach()
        }
    }

    // osmdroid draws tiles and overlays past its own bounds; clip so it never covers the fields.
    AndroidView(
        modifier = modifier.clipToBounds(),
        factory = { map },
        update = { view ->
            // Keep the tap overlay (index 0) and rebuild the circle and pin.
            while (view.overlays.size > 1) view.overlays.removeAt(view.overlays.size - 1)
            if (lat != null && lon != null) {
                val center = GeoPoint(lat, lon)
                view.overlays.add(
                    Polygon(view).apply {
                        points = Polygon.pointsAsCircle(center, radiusMeters.toDouble())
                        fillPaint.color = primary.copy(alpha = 0.2f).toArgb()
                        outlinePaint.color = primary.toArgb()
                        outlinePaint.strokeWidth = 3f
                    },
                )
                view.overlays.add(
                    Marker(view).apply {
                        position = center
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        setInfoWindow(null)
                    },
                )
            }
            if (focus != null && focus.token != lastFocusToken) {
                lastFocusToken = focus.token
                view.controller.setZoom(PLACE_ZOOM)
                view.controller.animateTo(GeoPoint(focus.lat, focus.lon))
            } else if (fallbackCenter != null && lat == null && !movedToFallback) {
                movedToFallback = true
                view.controller.setZoom(PLACE_ZOOM)
                view.controller.setCenter(GeoPoint(fallbackCenter.lat, fallbackCenter.lon))
            }
            view.invalidate()
        },
    )
}
