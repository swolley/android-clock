package it.sveglialuoghi.alarm

import android.app.NotificationManager
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The clock is fixed at 10:00. */
@RunWith(RobolectricTestRunner::class)
class UpcomingAlarmsTest {
    private val env = AlarmTestEnv()
    private val notifications = shadowOf(env.context.getSystemService(NotificationManager::class.java))
    private fun shown(id: Long) = notifications.getNotification("upcoming", id.toInt())
    private fun times() = env.shadowAlarmManager.scheduledAlarms.map { it.triggerAtTime }

    @Before fun setUp() = ServiceLocator.clockStore(env.context).updateOptions { it.copy(upcomingMinutes = 120) }
    @After fun tearDown() = env.close()

    @Test fun shownInsideTheLeadTimeElsePlanned() = runTest {
        val near = env.repo.upsert(env.alarm(11, 30, Repeat.Daily))
        val far = env.repo.upsert(env.alarm(15, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        assertNotNull(shown(near))
        assertNull(shown(far))
        assertTrue(env.now.withHour(13).toInstant().toEpochMilli() in times())
    }

    @Test fun skipsOnlyTheNextRing() = runTest {
        val id = env.repo.upsert(env.alarm(11, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        val ring = env.now.withHour(11).toInstant()
        UpcomingAlarms.dismiss(env.context, id, ring)
        assertTrue(env.repo.get(id)!!.enabled)
        assertEquals(ring, env.repo.get(id)!!.skippedRing)
        assertNull(shown(id))
        assertTrue(ring.plusSeconds(86_400).toEpochMilli() in times())
        assertFalse(ring.toEpochMilli() in times())
        // The same button pressed again must not skip the day after.
        UpcomingAlarms.dismiss(env.context, id, ring)
        assertEquals(ring, env.repo.get(id)!!.skippedRing)
    }

    @Test fun aOneTimeAlarmIsTurnedOff() = runTest {
        val id = env.repo.upsert(env.alarm(11, 0, Repeat.Once))
        env.scheduler().rescheduleAll()
        UpcomingAlarms.dismiss(env.context, id, env.now.withHour(11).toInstant())
        assertFalse(env.repo.get(id)!!.enabled)
        assertNull(shown(id))
        assertTrue(times().isEmpty())
    }

    @Test fun deletedOrOffMeansNoNotification() = runTest {
        val id = env.repo.upsert(env.alarm(11, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        ServiceLocator.clockStore(env.context).updateOptions { it.copy(upcomingMinutes = 0) }
        env.scheduler().rescheduleAll()
        assertNull(shown(id))
        assertEquals(1, times().size)
    }
}
