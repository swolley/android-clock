package it.sveglialuoghi.alarm

import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AlarmActionsTest {
    private val env = AlarmTestEnv()

    @After
    fun tearDown() = env.close()

    @Test
    fun onRang_disables_once_alarm() = runTest {
        val ring = env.now.withHour(9).toInstant()
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once))
        AlarmActions.onRang(env.context, id, ring)
        assertFalse(env.repo.get(id)!!.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun onRang_keeps_place_once_alarm_enabled_when_proposals_on() = runTest {
        env.settings.update { it.copy(proposalsOn = true) }
        val ring = env.now.withHour(9).toInstant()
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once).copy(placeId = 1, armedRing = ring))
        AlarmActions.onRang(env.context, id, ring)
        val after = env.repo.get(id)!!
        assertTrue(after.enabled)
        assertNull(after.armedRing)
    }

    @Test
    fun onRang_disables_place_once_alarm_when_proposals_off() = runTest {
        val ring = env.now.withHour(9).toInstant()
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once).copy(placeId = 1))
        AlarmActions.onRang(env.context, id, ring)
        assertFalse(env.repo.get(id)!!.enabled)
    }

    @Test
    fun onRang_clears_armed_ring() = runTest {
        env.settings.update { it.copy(proposalsOn = true) }
        val ring = env.now.withHour(9).toInstant()
        val pastSkip = env.now.minusDays(1).withHour(9).toInstant()
        val id = env.repo.upsert(
            env.alarm(9, 0, Repeat.Daily).copy(placeId = 1, armedRing = ring, skippedRing = pastSkip),
        )
        AlarmActions.onRang(env.context, id, ring)
        val after = env.repo.get(id)!!
        assertNull(after.armedRing)
        assertNull(after.skippedRing)
        assertTrue(after.enabled)
        // Place alarm with proposals on and nothing armed: no ring left to schedule.
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun onRang_keeps_other_armed_ring_and_future_skip_and_reschedules_repeating() = runTest {
        val ring = env.now.withHour(9).toInstant()
        val futureSkip = env.now.plusDays(1).withHour(9).toInstant()
        val otherArmed = env.now.plusDays(3).withHour(6).toInstant()
        val id = env.repo.upsert(
            env.alarm(9, 0, Repeat.Daily).copy(armedRing = otherArmed, skippedRing = futureSkip),
        )
        AlarmActions.onRang(env.context, id, ring)
        val after = env.repo.get(id)!!
        assertEquals(otherArmed, after.armedRing)
        assertEquals(futureSkip, after.skippedRing)
        assertTrue(after.enabled)
        assertEquals(env.now.plusDays(2).withHour(9).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun snooze_schedules_in_minutes() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once).copy(enabled = false))
        AlarmActions.snooze(env.context, id, 5)

        val expected = env.now.plusMinutes(5).toInstant().toEpochMilli()
        val snoozed = env.shadowAlarmManager.scheduledAlarms.single()
        assertEquals(expected, snoozed.triggerAtTime)
        assertNotNull(snoozed.alarmClockInfo)
        assertEquals(expected, env.alarmManager.nextAlarmClock.triggerTime)
        assertEquals(-id.toInt(), shadowOf(snoozed.operation).requestCode)
        assertEquals(id, shadowOf(snoozed.operation).savedIntent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1))

        // A later full reschedule leaves the snooze alone.
        env.scheduler().rescheduleAll()
        assertEquals(expected, env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun snooze_is_ignored_while_another_alarm_rings() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Daily).copy(enabled = false))
        RingingService.setCurrentForTest(Ringing(alarmId = id + 1, title = "Other"))
        try {
            AlarmActions.snooze(env.context, id, 5)
            assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
        } finally {
            RingingService.setCurrentForTest(null)
        }
    }

    @Test
    fun onRang_on_deleted_alarm_still_reschedules_the_others() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        AlarmActions.onRang(env.context, other + 100, env.now.withHour(9).toInstant())
        assertEquals(env.now.plusDays(1).withHour(7).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun cancel_removes_alarm_and_snooze() = runTest {
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        AlarmActions.snooze(env.context, id, 5)
        assertEquals(2, env.shadowAlarmManager.scheduledAlarms.size)
        env.scheduler().cancel(id)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
    }
}
