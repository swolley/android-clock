package it.sveglialuoghi.location

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import androidx.core.content.edit
import com.google.android.gms.location.LocationServices
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * Keeps one ENTER geofence per saved place while proposals are on and background location is
 * allowed; otherwise none. Geofences are lost on reboot and when app data is cleared, so this
 * runs again from [it.sveglialuoghi.alarm.RescheduleReceiver].
 */
object GeofenceRegistrar {
    private const val TAG = "GeofenceRegistrar"

    /** Play services' per-app limit. */
    private const val MAX_GEOFENCES = 100

    private const val PREFS = "geofences"
    private const val KEY_REGISTERED = "registered"

    /**
     * Never throws (except cancellation): a failure leaves the periodic check as the safety net.
     * [initialTrigger]: a check right away if the phone is already inside a place.
     */
    suspend fun sync(context: Context, initialTrigger: Boolean = true) {
        val app = context.applicationContext
        try {
            lock.withLock { syncLocked(app, initialTrigger) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Geofence sync failed", e)
        }
    }

    /** Remove-then-add must not interleave with another sync. */
    private val lock = Mutex()

    @SuppressLint("MissingPermission") // checked in wanted()
    private suspend fun syncLocked(app: Context, initialTrigger: Boolean) {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wanted = wanted(app)
        // Proposals off and nothing registered: no need to wake Play services.
        if (!wanted && !prefs.getBoolean(KEY_REGISTERED, true)) return
        val client = LocationServices.getGeofencingClient(app)
        val intent = pendingIntent(app)
        client.removeGeofences(intent).await()
        prefs.edit { putBoolean(KEY_REGISTERED, false) }
        if (!wanted) return
        val geofences = ServiceLocator.repository(app).allPlaces().take(MAX_GEOFENCES).map { place ->
            Geofence.Builder()
                .setRequestId(place.id.toString())
                .setCircularRegion(place.lat, place.lon, place.radiusMeters.toFloat())
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                .build()
        }
        if (geofences.isEmpty()) return
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(if (initialTrigger) GeofencingRequest.INITIAL_TRIGGER_ENTER else 0)
            .addGeofences(geofences)
            .build()
        client.addGeofences(request, intent).await()
        prefs.edit { putBoolean(KEY_REGISTERED, true) }
    }

    private suspend fun wanted(context: Context): Boolean =
        ServiceLocator.settings(context).current().proposalsOn &&
            LocationPermissions.hasFine(context) && LocationPermissions.hasBackground(context)

    /** Mutable because Play services adds the geofencing event as extras; explicit, so only our receiver gets it. */
    private fun pendingIntent(context: Context): PendingIntent {
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context, 0, Intent(context, GeofenceReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }
}
