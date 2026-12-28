package it.sveglialuoghi.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.VisibleForTesting
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.Stopwatch
import it.sveglialuoghi.domain.TimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** What the volume buttons do on the ringing screen. */
enum class VolumeButtons { VOLUME, SNOOZE, STOP }

/** How the ringing screen is dismissed. */
enum class StopControl { SLIDE, BUTTONS }

/** Options that must be readable before the first unlock, or that belong to the clock tabs. */
data class ClockOptions(
    /** Alarms stop by themselves after this long; 0: never. */
    val silenceAfterMinutes: Int = 10,
    val volumeButtons: VolumeButtons = VolumeButtons.VOLUME,
    val stopControl: StopControl = StopControl.SLIDE,
    /** Notification before an alarm rings, this long before; 0: none. */
    val upcomingMinutes: Int = 120,
    /** ISO day number (1 Monday to 7 Sunday); 0: as the phone's language wants. */
    val weekStart: Int = 0,
    val showSeconds: Boolean = false,
    /** City id of the home clock, or null. */
    val homeCity: String? = null,
    /** Null: the default alarm sound. */
    val timerSound: String? = null,
    val timerVibrate: Boolean = true,
    val timerGradual: Boolean = false,
    /** Hands instead of figures in the clock tab. */
    val analogClock: Boolean = false,
    val screensaverAnalog: Boolean = false,
    /** A very dim screensaver, for a dark room. */
    val screensaverNight: Boolean = true,
)

/**
 * Timers, stopwatch, world clock cities and [ClockOptions], in device-protected storage: timers must
 * ring after a reboot before the first unlock, as alarms do from [it.sveglialuoghi.alarm.RingCache].
 * One instance per process (see [it.sveglialuoghi.ServiceLocator]); unreadable data counts as empty.
 */
class ClockStore(context: Context) {
    private val prefs: SharedPreferences = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val mutableTimers = MutableStateFlow(read(KEY_TIMERS, emptyList()) { parseTimers(JSONArray(it)) })
    private val mutableStopwatch = MutableStateFlow(read(KEY_STOPWATCH, Stopwatch()) { parseStopwatch(JSONObject(it)) })
    private val mutableCities = MutableStateFlow(read(KEY_CITIES, emptyList()) { json -> JSONArray(json).let { a -> List(a.length(), a::getString) } })
    private val mutableOptions = MutableStateFlow(read(KEY_OPTIONS, ClockOptions()) { parseOptions(JSONObject(it)) })

    val timers: StateFlow<List<ClockTimer>> = mutableTimers.asStateFlow()
    val stopwatch: StateFlow<Stopwatch> = mutableStopwatch.asStateFlow()
    val cities: StateFlow<List<String>> = mutableCities.asStateFlow()
    val options: StateFlow<ClockOptions> = mutableOptions.asStateFlow()

    fun updateTimers(change: (List<ClockTimer>) -> List<ClockTimer>) =
        update(mutableTimers, KEY_TIMERS, change) { list -> JSONArray().apply { list.forEach { put(timerJson(it)) } } }

    fun updateStopwatch(change: (Stopwatch) -> Stopwatch) =
        update(mutableStopwatch, KEY_STOPWATCH, change) {
            JSONObject().put("total", it.total).put("since", momentJson(it.since)).put("laps", JSONArray(it.laps))
        }

    fun updateCities(change: (List<String>) -> List<String>) = update(mutableCities, KEY_CITIES, change) { JSONArray(it) }

    fun updateOptions(change: (ClockOptions) -> ClockOptions) = update(mutableOptions, KEY_OPTIONS, change) {
        JSONObject()
            .put("silenceAfterMinutes", it.silenceAfterMinutes)
            .put("volumeButtons", it.volumeButtons.name)
            .put("stopControl", it.stopControl.name)
            .put("upcomingMinutes", it.upcomingMinutes)
            .put("weekStart", it.weekStart)
            .put("showSeconds", it.showSeconds)
            .put("homeCity", it.homeCity)
            .put("timerSound", it.timerSound)
            .put("timerVibrate", it.timerVibrate)
            .put("timerGradual", it.timerGradual)
            .put("analogClock", it.analogClock)
            .put("screensaverAnalog", it.screensaverAnalog)
            .put("screensaverNight", it.screensaverNight)
    }

    @Synchronized
    private fun <T> update(flow: MutableStateFlow<T>, key: String, change: (T) -> T, toJson: (T) -> Any) {
        val value = change(flow.value)
        if (value == flow.value) return
        // commit, not apply: on disk before a reboot that may follow at once.
        if (!prefs.edit().putString(key, toJson(value).toString()).commit()) Log.e(TAG, "Could not save $key")
        flow.value = value
    }

    private fun <T> read(key: String, empty: T, parse: (String) -> T): T = try {
        prefs.getString(key, null)?.let(parse) ?: empty
    } catch (e: Exception) {
        Log.e(TAG, "Unreadable $key; treated as empty", e)
        empty
    }

    private fun parseTimers(array: JSONArray): List<ClockTimer> = List(array.length()) {
        val o = array.getJSONObject(it)
        ClockTimer(
            id = o.getLong("id"), label = o.getString("label"), length = o.getLong("length"),
            state = TimerState.valueOf(o.getString("state")), left = o.getLong("left"), since = parseMoment(o),
        )
    }

    private fun timerJson(t: ClockTimer) = JSONObject()
        .put("id", t.id).put("label", t.label).put("length", t.length)
        .put("state", t.state.name).put("left", t.left).put("since", momentJson(t.since))

    private fun parseStopwatch(o: JSONObject) = Stopwatch(
        total = o.getLong("total"), since = parseMoment(o),
        laps = o.getJSONArray("laps").let { a -> List(a.length(), a::getLong) },
    )

    private fun parseMoment(o: JSONObject): Moment? =
        o.optJSONObject("since")?.let { Moment(it.getLong("elapsed"), it.getLong("wall"), it.getInt("boot")) }

    private fun momentJson(m: Moment?): JSONObject? =
        m?.let { JSONObject().put("elapsed", it.elapsed).put("wall", it.wall).put("boot", it.boot) }

    private fun parseOptions(o: JSONObject): ClockOptions {
        val d = ClockOptions()
        fun text(key: String) = if (o.isNull(key)) null else o.getString(key)
        return ClockOptions(
            silenceAfterMinutes = o.optInt("silenceAfterMinutes", d.silenceAfterMinutes),
            volumeButtons = VolumeButtons.entries.firstOrNull { it.name == o.optString("volumeButtons") } ?: d.volumeButtons,
            stopControl = StopControl.entries.firstOrNull { it.name == o.optString("stopControl") } ?: d.stopControl,
            upcomingMinutes = o.optInt("upcomingMinutes", d.upcomingMinutes),
            weekStart = o.optInt("weekStart", d.weekStart),
            showSeconds = o.optBoolean("showSeconds", d.showSeconds),
            homeCity = text("homeCity"),
            timerSound = text("timerSound"),
            timerVibrate = o.optBoolean("timerVibrate", d.timerVibrate),
            timerGradual = o.optBoolean("timerGradual", d.timerGradual),
            analogClock = o.optBoolean("analogClock", d.analogClock),
            screensaverAnalog = o.optBoolean("screensaverAnalog", d.screensaverAnalog),
            screensaverNight = o.optBoolean("screensaverNight", d.screensaverNight),
        )
    }

    companion object {
        @VisibleForTesting
        const val FILE_NAME = "clock_store"
        private const val TAG = "ClockStore"
        const val KEY_TIMERS = "timers"
        private const val KEY_STOPWATCH = "stopwatch"
        private const val KEY_CITIES = "cities"
        private const val KEY_OPTIONS = "options"
    }
}
