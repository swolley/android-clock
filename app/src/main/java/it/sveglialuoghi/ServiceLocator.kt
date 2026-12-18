package it.sveglialuoghi

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Room
import it.sveglialuoghi.alarm.AlarmScheduler
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.AppDatabase
import it.sveglialuoghi.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.time.Clock

/** Process-wide singletons. */
object ServiceLocator {
    @Volatile private var repository: AlarmRepository? = null
    @Volatile private var settings: SettingsStore? = null
    @Volatile private var clockOverride: Clock? = null

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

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

    /**
     * A new scheduler per call: it holds no state, and a fresh system clock picks up the
     * current time zone after TIMEZONE_CHANGED.
     */
    fun scheduler(context: Context): AlarmScheduler = AlarmScheduler(
        context.applicationContext, repository(context), settings(context), clock(),
    )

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
        clockOverride = null
    }
}
