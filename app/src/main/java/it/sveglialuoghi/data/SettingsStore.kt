package it.sveglialuoghi.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class Settings(
    val proposalsOn: Boolean = false,
    val leadHours: Int = 12,
    val checkIntervalHours: Int = 1,
    val defaultSnoozeMinutes: Int = 10,
    val onboardingDone: Boolean = false,
    /** The one-time [PlaceModelMigration] has run. */
    val placeModelV2Done: Boolean = false,
)

/** Only one instance per [fileName] may exist in a process; use [it.sveglialuoghi.ServiceLocator]. */
class SettingsStore(context: Context, fileName: String = "settings") {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        produceFile = { context.applicationContext.preferencesDataStoreFile(fileName) },
    )

    val settings: Flow<Settings> = store.data.map { it.toSettings() }

    suspend fun current(): Settings = settings.first()

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    private companion object {
        val PROPOSALS_ON = booleanPreferencesKey("proposals_on")
        val LEAD_HOURS = intPreferencesKey("lead_hours")
        val CHECK_INTERVAL_HOURS = intPreferencesKey("check_interval_hours")
        val DEFAULT_SNOOZE_MINUTES = intPreferencesKey("default_snooze_minutes")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val PLACE_MODEL_V2_DONE = booleanPreferencesKey("place_model_v2_done")

        fun Preferences.toSettings(): Settings {
            val d = Settings()
            return Settings(
                proposalsOn = this[PROPOSALS_ON] ?: d.proposalsOn,
                leadHours = this[LEAD_HOURS] ?: d.leadHours,
                checkIntervalHours = this[CHECK_INTERVAL_HOURS] ?: d.checkIntervalHours,
                defaultSnoozeMinutes = this[DEFAULT_SNOOZE_MINUTES] ?: d.defaultSnoozeMinutes,
                onboardingDone = this[ONBOARDING_DONE] ?: d.onboardingDone,
                placeModelV2Done = this[PLACE_MODEL_V2_DONE] ?: d.placeModelV2Done,
            )
        }

        fun androidx.datastore.preferences.core.MutablePreferences.write(s: Settings) {
            this[PROPOSALS_ON] = s.proposalsOn
            this[LEAD_HOURS] = s.leadHours
            this[CHECK_INTERVAL_HOURS] = s.checkIntervalHours
            this[DEFAULT_SNOOZE_MINUTES] = s.defaultSnoozeMinutes
            this[ONBOARDING_DONE] = s.onboardingDone
            this[PLACE_MODEL_V2_DONE] = s.placeModelV2Done
        }
    }
}
