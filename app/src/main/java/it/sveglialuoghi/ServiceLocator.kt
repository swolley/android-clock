package it.sveglialuoghi

import android.content.Context
import androidx.room.Room
import it.sveglialuoghi.data.AlarmRepository
import it.sveglialuoghi.data.AppDatabase
import it.sveglialuoghi.data.SettingsStore

/** Process-wide singletons. Task 5 adds `scheduler(context)`. */
object ServiceLocator {
    @Volatile private var repository: AlarmRepository? = null
    @Volatile private var settings: SettingsStore? = null

    fun repository(context: Context): AlarmRepository = repository ?: synchronized(this) {
        repository ?: AlarmRepository(
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "sveglia.db").build(),
        ).also { repository = it }
    }

    fun settings(context: Context): SettingsStore = settings ?: synchronized(this) {
        settings ?: SettingsStore(context.applicationContext).also { settings = it }
    }
}
