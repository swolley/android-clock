package it.sveglialuoghi.alarm

import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
class AlarmSchedulerTest {
    private val env = AlarmTestEnv()

    @After
    fun tearDown() = env.close()

    @Test
    fun rescheduleAll_sets_next_alarm_clock() = runTest {
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()

        val expected = env.now.plusDays(1).withHour(7).toInstant().toEpochMilli()
        val info = env.alarmManager.nextAlarmClock
        assertEquals(expected, info.triggerTime)
        assertEquals(
            MainActivity::class.java.name,
            shadowOf(info.showIntent).savedIntent.component!!.className,
        )
        val op = env.shadowAlarmManager.scheduledAlarms.single().operation
        assertEquals(id.toInt(), shadowOf(op).requestCode)
        assertEquals(id, shadowOf(op).savedIntent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1))
        assertEquals(expected, shadowOf(op).savedIntent.getLongExtra(AlarmReceiver.EXTRA_RING_AT, -1))
    }

    @Test
    fun disabled_alarm_not_scheduled() = runTest {
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(enabled = false))
        env.scheduler().rescheduleAll()
        assertNull(env.alarmManager.nextAlarmClock)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())

        // An alarm scheduled earlier is cancelled once it is disabled.
        env.repo.upsert(env.repo.get(id)!!.copy(enabled = true))
        env.scheduler().rescheduleAll()
        assertEquals(1, env.shadowAlarmManager.scheduledAlarms.size)
        env.repo.upsert(env.repo.get(id)!!.copy(enabled = false))
        env.scheduler().rescheduleAll()
        assertNull(env.alarmManager.nextAlarmClock)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun one_alarm_clock_per_alarm_and_earliest_is_next() = runTest {
        env.repo.upsert(env.alarm(8, 0, Repeat.Daily))
        env.repo.upsert(env.alarm(11, 30, Repeat.Once))
        env.scheduler().rescheduleAll()
        assertEquals(2, env.shadowAlarmManager.scheduledAlarms.size)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.all { it.alarmClockInfo != null })
        assertEquals(env.now.withHour(11).withMinute(30).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun one_failing_alarm_does_not_stop_the_others() = runTest {
        // A corrupt row (hour 25) makes nextRing throw; the valid alarm must still be scheduled.
        env.repo.upsert(env.alarm(25, 0, Repeat.Daily))
        env.repo.upsert(env.alarm(8, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        assertEquals(env.now.plusDays(1).withHour(8).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun without_exact_alarm_permission_does_not_crash_and_still_sets_an_alarm() = runTest {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        val alarm = env.shadowAlarmManager.scheduledAlarms.single()
        assertEquals(env.now.plusDays(1).withHour(7).toInstant().toEpochMilli(), alarm.triggerAtTime)
    }
}
