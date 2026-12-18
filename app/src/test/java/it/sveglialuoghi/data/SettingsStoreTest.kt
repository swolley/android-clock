package it.sveglialuoghi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    private fun store() = SettingsStore(
        ApplicationProvider.getApplicationContext<Context>(),
        fileName = "settings-test-${UUID.randomUUID()}",
    )

    @Test
    fun defaultsMatchDataClass() = runTest {
        val s = store()
        assertEquals(Settings(), s.current())
        assertEquals(Settings(), s.settings.first())
        assertEquals(false, Settings().proposalsOn)
        assertEquals(12, Settings().leadHours)
        assertEquals(1, Settings().checkIntervalHours)
        assertEquals(10, Settings().defaultSnoozeMinutes)
        assertEquals(false, Settings().onboardingDone)
    }

    @Test
    fun updatePersistsAndEmits() = runTest {
        val s = store()
        s.update { it.copy(proposalsOn = true, leadHours = 6, checkIntervalHours = 2, defaultSnoozeMinutes = 15, onboardingDone = true) }
        val expected = Settings(true, 6, 2, 15, true)
        assertEquals(expected, s.current())
        assertEquals(expected, s.settings.first())
        s.update { it.copy(leadHours = 24) }
        assertEquals(expected.copy(leadHours = 24), s.current())
    }
}
