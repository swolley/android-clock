package it.sveglialuoghi.alarm

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import org.json.JSONArray
import org.json.JSONObject

/** One scheduled ring with what the ringing needs, readable before the first unlock. */
data class CachedRing(
    val alarmId: Long,
    val ringMillis: Long,
    val label: String,
    val ringtoneUri: String?,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val snoozeMinutes: Int,
)

/** A regular ring that rang before the first unlock; [AlarmActions.onRang] still has to run for it. */
data class PendingRing(val alarmId: Long, val ringMillis: Long)

/**
 * Copy of the scheduled rings in device-protected storage, the only storage readable after a
 * reboot before the user unlocks the phone (Room and DataStore are credential-encrypted).
 * Regular rings, snoozes and pending rings are kept apart: [write] replaces only the regular rings.
 */
class RingCache(context: Context) {
    private val prefs: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** Replaces the regular rings. Called by [AlarmScheduler.rescheduleAll]. */
    fun write(rings: List<CachedRing>) = synchronized(LOCK) { putRings(KEY_RINGS, rings) }

    /** The regular rings. */
    fun read(): List<CachedRing> = synchronized(LOCK) { rings(KEY_RINGS) }

    /** The regular ring of [alarmId], else its snooze: the ringing settings are the same. */
    fun get(alarmId: Long): CachedRing? = synchronized(LOCK) {
        rings(KEY_RINGS).firstOrNull { it.alarmId == alarmId } ?: rings(KEY_SNOOZES).firstOrNull { it.alarmId == alarmId }
    }

    /** Stores the snooze of [ring]'s alarm, replacing an earlier one. */
    fun writeSnooze(ring: CachedRing) = synchronized(LOCK) {
        putRings(KEY_SNOOZES, rings(KEY_SNOOZES).filter { it.alarmId != ring.alarmId } + ring)
    }

    fun snoozes(): List<CachedRing> = synchronized(LOCK) { rings(KEY_SNOOZES) }

    /** Removes the snooze of [alarmId] if it rings at or before [dueBy] (by default: whenever it rings). */
    fun removeSnooze(alarmId: Long, dueBy: Long = Long.MAX_VALUE) = synchronized(LOCK) {
        val all = rings(KEY_SNOOZES)
        val kept = all.filterNot { it.alarmId == alarmId && it.ringMillis <= dueBy }
        if (kept.size != all.size) putRings(KEY_SNOOZES, kept)
    }

    /** Removes the regular ring and the snooze of [alarmId]. */
    fun remove(alarmId: Long) = synchronized(LOCK) {
        putRings(KEY_RINGS, rings(KEY_RINGS).filter { it.alarmId != alarmId })
        removeSnooze(alarmId)
    }

    fun addPending(ring: PendingRing) = synchronized(LOCK) {
        val all = pending()
        if (ring !in all) putPending(all + ring)
    }

    fun pending(): List<PendingRing> = synchronized(LOCK) {
        parse(KEY_PENDING) { PendingRing(it.getLong("alarmId"), it.getLong("ringMillis")) }
    }

    fun removePending(done: Collection<PendingRing>) = synchronized(LOCK) { putPending(pending() - done.toSet()) }

    private fun rings(key: String) = parse(key) {
        CachedRing(
            alarmId = it.getLong("alarmId"),
            ringMillis = it.getLong("ringMillis"),
            label = it.getString("label"),
            ringtoneUri = if (it.isNull("ringtoneUri")) null else it.getString("ringtoneUri"),
            vibrate = it.getBoolean("vibrate"),
            gradualVolume = it.getBoolean("gradualVolume"),
            snoozeMinutes = it.getInt("snoozeMinutes"),
        )
    }

    private fun putRings(key: String, rings: List<CachedRing>) = put(key, rings) {
        JSONObject()
            .put("alarmId", it.alarmId)
            .put("ringMillis", it.ringMillis)
            .put("label", it.label)
            .put("ringtoneUri", it.ringtoneUri ?: JSONObject.NULL)
            .put("vibrate", it.vibrate)
            .put("gradualVolume", it.gradualVolume)
            .put("snoozeMinutes", it.snoozeMinutes)
    }

    private fun putPending(rings: List<PendingRing>) = put(KEY_PENDING, rings) {
        JSONObject().put("alarmId", it.alarmId).put("ringMillis", it.ringMillis)
    }

    private fun <T> parse(key: String, item: (JSONObject) -> T): List<T> = try {
        val array = JSONArray(prefs.getString(key, null) ?: return emptyList())
        List(array.length()) { item(array.getJSONObject(it)) }
    } catch (e: Exception) {
        Log.e(TAG, "Unreadable $key; treated as empty", e)
        emptyList()
    }

    private fun <T> put(key: String, items: List<T>, toJson: (T) -> JSONObject) {
        val array = JSONArray()
        items.forEach { array.put(toJson(it)) }
        // commit, not apply: the data must be on disk before a reboot that may follow at once.
        if (!prefs.edit().putString(key, array.toString()).commit()) Log.e(TAG, "Could not save $key")
    }

    companion object {
        @VisibleForTesting
        const val FILE_NAME = "ring_cache"
        private const val TAG = "RingCache"
        private const val KEY_RINGS = "rings"
        private const val KEY_SNOOZES = "snoozes"
        private const val KEY_PENDING = "pending"
        private val LOCK = Any()
    }
}

/** False after a reboot until the first unlock: Room and DataStore must not be touched then. */
fun Context.isUserUnlocked(): Boolean = getSystemService(UserManager::class.java).isUserUnlocked
