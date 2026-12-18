package it.sveglialuoghi.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import it.sveglialuoghi.domain.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

interface LocationSource {
    /** The phone's position, or null when it is not available. */
    suspend fun current(): GeoPoint?
}

/**
 * Fused location: a fresh high-accuracy fix within [TIMEOUT], else the last known location if at
 * most [MAX_LAST_AGE] old. Null on missing permission, timeout or any error.
 */
class FusedLocationSource(context: Context) : LocationSource {
    private val context = context.applicationContext

    @SuppressLint("MissingPermission") // checked first; a later revocation is caught as an exception
    override suspend fun current(): GeoPoint? {
        if (!LocationPermissions.hasAny(context)) return null
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val fresh = attempt("current location") {
                val cancel = CancellationTokenSource()
                try {
                    withTimeoutOrNull(TIMEOUT.toMillis()) {
                        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).await(cancel)
                    }
                } finally {
                    cancel.cancel()
                }
            }
            (fresh ?: attempt("last location") { client.lastLocation.await()?.takeIf { it.age() <= MAX_LAST_AGE } })
                ?.let { GeoPoint(it.latitude, it.longitude) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Location unavailable", e)
            null
        }
    }

    private suspend fun attempt(what: String, block: suspend () -> Location?): Location? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No $what", e)
        null
    }

    private fun Location.age(): Duration =
        Duration.ofNanos(SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos)

    private companion object {
        const val TAG = "FusedLocationSource"
        val TIMEOUT: Duration = Duration.ofSeconds(30)
        val MAX_LAST_AGE: Duration = Duration.ofHours(2)
    }
}
