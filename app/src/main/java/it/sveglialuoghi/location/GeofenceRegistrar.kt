package it.sveglialuoghi.location

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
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

    /** Never throws (except cancellation): a failure leaves the periodic check as the safety net. */
    suspend fun sync(context: Context) {
        val app = context.applicationContext
        try {
            lock.withLock { syncLocked(app) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Geofence sync failed", e)
        }
    }

    /** Remove-then-add must not interleave with another sync. */
    private val lock = Mutex()

    @SuppressLint("MissingPermission") // checked in wanted()
    private suspend fun syncLocked(app: Context) {
        val client = LocationServices.getGeofencingClient(app)
        val intent = pendingIntent(app)
        client.removeGeofences(intent).await()
        if (!wanted(app)) return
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
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(geofences)
            .build()
        client.addGeofences(request, intent).await()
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
