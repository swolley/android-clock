package it.sveglialuoghi.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import it.sveglialuoghi.domain.GeoPoint
import java.time.Instant

/** Entering a saved place starts a proposal check. */
class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w(TAG, "Geofence error: ${GeofenceStatusCodes.getStatusCodeString(event.errorCode)}")
            return
        }
        if (event.geofenceTransition != Geofence.GEOFENCE_TRANSITION_ENTER) return
        val fix = event.triggeringLocation
        if (fix == null) {
            ProposalChecks.runNow(context)
        } else {
            ProposalChecks.runNow(context, GeoPoint(fix.latitude, fix.longitude), Instant.ofEpochMilli(fix.time))
        }
    }

    private companion object {
        const val TAG = "GeofenceReceiver"
    }
}
