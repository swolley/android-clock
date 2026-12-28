package it.sveglialuoghi

import android.content.Context
import android.os.SystemClock
import android.provider.Settings.Global
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.room.Room
import it.sveglialuoghi.alarm.AlarmScheduler
import it.sveglialuoghi.clock.StopwatchController
import it.sveglialuoghi.clock.TimerController
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.AppDatabase
import it.sveglialuoghi.data.ClockStore
import it.sveglialuoghi.data.SettingsStore
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.location.FusedLocationSource
import it.sveglialuoghi.location.LocationSource
import it.sveglialuoghi.proposal.AndroidProposalNotifier
import it.sveglialuoghi.proposal.ProposalNotifier
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock

/** Process-wide singletons. */
object ServiceLocator {
    @Volatile private var repository: AlarmRepository? = null
    @Volatile private var settings: SettingsStore? = null
    @Volatile private var clockStore: ClockStore? = null
    @Volatile private var clockOverride: Clock? = null

    private val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("ServiceLocator", "Background work failed", e) },
    )

    /** Scope that outlives any activity, for work that must finish even if the screen closes. */
    fun appScope(): CoroutineScope = appScope

    fun repository(context: Context): AlarmRepository = repository ?: synchronized(this) {
        repository ?: AlarmRepository(
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "sveglia.db").build(),
        ).also { repository = it }
    }

    fun settings(context: Context): SettingsStore = settings ?: synchronized(this) {
        settings ?: SettingsStore(context.applicationContext).also { settings = it }
    }

    /** Timers, stopwatch, cities and options. Safe before the first unlock. */
    fun clockStore(context: Context): ClockStore = clockStore ?: synchronized(this) {
        clockStore ?: ClockStore(context.applicationContext).also { clockStore = it }
    }

    fun timers(context: Context) = TimerController(context.applicationContext, clockStore(context)) { moment(context) }

    fun stopwatch(context: Context) = StopwatchController(context.applicationContext, clockStore(context)) { moment(context) }

    /** Now, on both clocks. */
    fun moment(context: Context) = Moment(
        elapsed = SystemClock.elapsedRealtime(),
        wall = clock().millis(),
        boot = Global.getInt(context.contentResolver, Global.BOOT_COUNT, 0),
    )

    /**
     * A new scheduler per call: it holds no state, and a fresh system clock picks up the
     * current time zone after TIMEZONE_CHANGED.
     */
    fun scheduler(context: Context): AlarmScheduler = AlarmScheduler(
        context.applicationContext, repository(context), settings(context), clock(),
    )

    /** Test seam for [locationSource]. */
    @VisibleForTesting
    @Volatile
    var locationSourceOverride: LocationSource? = null

    /** Test seam for [proposalNotifier]. */
    @VisibleForTesting
    @Volatile
    var proposalNotifierOverride: ProposalNotifier? = null

    fun locationSource(context: Context): LocationSource =
        locationSourceOverride ?: FusedLocationSource(context.applicationContext)

    fun proposalNotifier(context: Context): ProposalNotifier =
        proposalNotifierOverride ?: AndroidProposalNotifier(context, clock())

    /** The system clock in the current time zone, or the test clock. Safe before the first unlock. */
    fun clock(): Clock = clockOverride ?: Clock.systemDefaultZone()

    @VisibleForTesting
    fun installForTest(repository: AlarmRepository, settings: SettingsStore, clock: Clock) = synchronized(this) {
        this.repository = repository
        this.settings = settings
        this.clockOverride = clock
    }

    @VisibleForTesting
    fun resetForTest() = synchronized(this) {
        repository = null
        settings = null
        clockStore = null
        clockOverride = null
        locationSourceOverride = null
        proposalNotifierOverride = null
    }
}
