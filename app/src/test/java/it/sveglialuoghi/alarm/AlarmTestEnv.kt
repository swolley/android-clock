package it.sveglialuoghi.alarm

import android.app.AlarmManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.AppDatabase
import it.sveglialuoghi.data.SettingsStore
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/** Shared Robolectric fixture: in-memory DB, fresh settings file, fixed clock in Europe/Rome. */
class AlarmTestEnv {
    val zone: ZoneId = ZoneId.of("Europe/Rome")
    val now: ZonedDateTime = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone)
    val clock: Clock = Clock.fixed(now.toInstant(), zone)
    val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    val repo = AlarmRepository(db)
    val settings = SettingsStore(context, fileName = "settings-test-${UUID.randomUUID()}")
    val alarmManager = context.getSystemService(AlarmManager::class.java)
    val shadowAlarmManager: ShadowAlarmManager = shadowOf(alarmManager)

    init {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        ServiceLocator.installForTest(repo, settings, clock)
        // No upcoming notifications, whose alarms would mix with the rings the tests look at.
        ServiceLocator.clockStore(context).updateOptions { it.copy(upcomingMinutes = 0) }
        runBlocking { settings.update { it.copy(onboardingDone = true, placeModelV2Done = true) } }
    }

    fun scheduler() = AlarmScheduler(context, repo, settings, clock)

    fun close() {
        ServiceLocator.resetForTest()
        db.close()
    }

    fun alarm(hour: Int, minute: Int, repeat: Repeat) = Alarm(
        id = 0, hour = hour, minute = minute, label = "", repeat = repeat, enabled = true,
        placeId = null, armedRing = null, skippedRing = null, ringtoneUri = null,
        vibrate = false, gradualVolume = false, snoozeMinutes = 10,
    )
}
