package it.sveglialuoghi.alarm

import android.app.NotificationManager
import android.content.Intent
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
class ReceiversTest {
    private val env = AlarmTestEnv()
    private val started = mutableListOf<Intent>()

    init {
        AlarmReceiver.serviceStarter = { _, intent -> started += intent }
    }

    @After
    fun tearDown() {
        AlarmReceiver.serviceStarter = AlarmReceiver.DEFAULT_STARTER
        env.close()
    }

    private val ring = env.now.withHour(9).toInstant()

    @Test
    fun ring_starts_the_ringing_service() {
        AlarmReceiver.startRinging(env.context, 7, ring)
        assertEquals(7L, started.single().getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1))
        assertEquals(RingingService::class.java.name, started.single().component!!.className)
    }

    @Test
    fun service_start_failure_posts_full_screen_notification() {
        AlarmReceiver.serviceStarter = { _, _ -> throw IllegalStateException("FGS start not allowed") }
        AlarmReceiver.startRinging(env.context, 7, ring)

        val nm = env.context.getSystemService(NotificationManager::class.java)
        val posted = shadowOf(nm).allNotifications.single()
        assertEquals(RingingService.CHANNEL_ID, posted.channelId)
        assertNotNull(posted.fullScreenIntent)
        val target = shadowOf(posted.fullScreenIntent).savedIntent
        assertEquals(RingingActivity::class.java.name, target.component!!.className)
        assertEquals(7L, target.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1))
        assertTrue(target.getBooleanExtra(RingingActivity.EXTRA_START_SERVICE, false))
    }

    @Test
    fun invalid_alarm_id_does_nothing() {
        AlarmReceiver().onReceive(env.context, Intent(env.context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_RING))
        assertTrue(started.isEmpty())
    }

    @Test
    fun regular_ring_runs_onRang() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once))
        AlarmReceiver.handleAsync(env.context, AlarmReceiver.ringIntent(env.context, id, ring))
        assertFalse(env.repo.get(id)!!.enabled)
    }

    @Test
    fun snoozed_ring_skips_onRang() = runTest {
        // The user re-enabled a Once alarm after snoozing it: the snoozed ring must not switch it off.
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once))
        AlarmReceiver.handleAsync(env.context, AlarmReceiver.ringIntent(env.context, id, ring, snoozed = true))
        assertTrue(env.repo.get(id)!!.enabled)
    }

    @Test
    fun reschedule_receiver_reschedules_on_system_actions_only() = runTest {
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        RescheduleReceiver.handle(env.context, "some.other.ACTION")
        assertNull(env.alarmManager.nextAlarmClock)
        RescheduleReceiver.handle(env.context, Intent.ACTION_BOOT_COMPLETED)
        assertEquals(env.now.plusDays(1).withHour(7).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }
}
