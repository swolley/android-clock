package it.sveglialuoghi.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private lateinit var env: AlarmTestEnv

    @Before fun setUp() { env = AlarmTestEnv() }
    @After fun tearDown() { env.close() }

    @Test
    fun testAlarmIsStoredAsOnceAlarmAndScheduled() {
        val vm = SettingsViewModel(ApplicationProvider.getApplicationContext<Application>())
        var done: Pair<Int, Int>? = null
        vm.scheduleTestAlarm("Prova") { h, m -> done = h to m }
        val deadline = System.currentTimeMillis() + 10_000
        while (done == null && System.currentTimeMillis() < deadline) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(20) }
        assertEquals(10 to 1, done) // clock is fixed at 10:00:00
        val alarms = runBlocking { env.repo.allAlarms() }
        assertEquals(1, alarms.size)
        assertEquals(Repeat.Once, alarms[0].repeat)
        assertEquals("Prova", alarms[0].label)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isNotEmpty())
    }
}
