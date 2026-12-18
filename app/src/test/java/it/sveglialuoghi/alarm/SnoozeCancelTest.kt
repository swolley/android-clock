package it.sveglialuoghi.alarm

import android.app.Application
import android.app.NotificationManager
import android.os.Looper
import android.os.UserManager
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.ui.AlarmListViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SnoozeCancelTest {
    private val env = AlarmTestEnv()
    private val cache = RingCache(env.context)
    private val notifications = shadowOf(env.context.getSystemService(NotificationManager::class.java))
    private val userManager = shadowOf(env.context.getSystemService(UserManager::class.java))

    @After
    fun tearDown() {
        userManager.setUserUnlocked(true)
        env.close()
    }

    private fun snoozeRequests(id: Long) =
        env.shadowAlarmManager.scheduledAlarms.filter { shadowOf(it.operation).requestCode == -id.toInt() }

    private fun snoozeNotification(id: Long) = notifications.getNotification(SnoozeNotification.TAG, SnoozeNotification.id(id))

    private fun snoozed(): Long = runBlocking {
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(label = "Gym"))
        env.scheduler().rescheduleAll()
        AlarmActions.snooze(env.context, id, 5)
        assertEquals(1, snoozeRequests(id).size)
        assertEquals(1, cache.snoozes().size)
        id
    }

    private fun assertNoSnooze(id: Long) {
        assertTrue(snoozeRequests(id).isEmpty())
        assertTrue(cache.snoozes().isEmpty())
        assertNull(snoozeNotification(id))
    }

    @Test
    fun snooze_posts_notification_with_time_and_dismiss_action() {
        val id = snoozed()
        val n = snoozeNotification(id)
        assertNotNull(n)
        val text = n!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString()
        assertTrue(text, text.contains("10:05") || text.contains("10.05"))
        assertEquals("Gym", n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        val action = n.actions.single()
        assertEquals(env.context.getString(R.string.action_dismiss_snooze), action.title.toString())
        assertEquals(AlarmReceiver.ACTION_DISMISS_SNOOZE, shadowOf(action.actionIntent).savedIntent.action)
    }

    @Test
    fun cancelSnooze_removes_alarm_cache_and_notification_but_keeps_regular_ring() = runBlocking {
        val id = snoozed()
        env.scheduler().cancelSnooze(id)
        assertNoSnooze(id)
        assertEquals(1, env.shadowAlarmManager.scheduledAlarms.size)
        assertTrue(cache.read().any { it.alarmId == id })
    }

    @Test
    fun dismiss_button_cancels_the_snooze_while_locked() = runBlocking {
        val id = snoozed()
        userManager.setUserUnlocked(false)
        AlarmReceiver.handleAsync(env.context, AlarmReceiver.buttonIntent(env.context, AlarmReceiver.ACTION_DISMISS_SNOOZE, id))
        assertNoSnooze(id)
    }

    @Test
    fun locked_snooze_posts_notification() = runBlocking {
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        userManager.setUserUnlocked(false)
        AlarmActions.snooze(env.context, id, 5)
        assertNotNull(snoozeNotification(id))
    }

    @Test
    fun snoozed_ring_removes_notification() = runBlocking {
        val id = snoozed()
        val at = env.now.plusMinutes(5).toInstant()
        AlarmReceiver.handleAsync(env.context, AlarmReceiver.ringIntent(env.context, id, at, snoozed = true))
        assertNull(snoozeNotification(id))
    }

    @Test
    fun switching_off_in_list_cancels_snooze() = runBlocking {
        val id = snoozed()
        val vm = AlarmListViewModel(env.context as Application)
        vm.toggle(env.repo.get(id)!!, on = false, proposalsOn = false).join()
        assertNoSnooze(id)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    @Test
    fun saving_an_edit_cancels_snooze() = runBlocking {
        val id = snoozed()
        val vm = AlarmListViewModel(env.context as Application)
        val original = env.repo.get(id)!!
        val job = vm.save(original, original.copy(hour = 8))
        // save resumes on the main thread to call onDone: run the looper while it works.
        val deadline = System.currentTimeMillis() + 10_000
        while (!job.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(job.isCompleted)
        assertNoSnooze(id)
        assertEquals(8, env.repo.get(id)!!.hour)
    }

    @Test
    fun deleting_in_list_removes_alarm_then_cancels() = runBlocking {
        val id = snoozed()
        val vm = AlarmListViewModel(env.context as Application)
        vm.delete(env.repo.get(id)!!).join()
        assertNull(env.repo.get(id))
        assertNoSnooze(id)
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
        assertTrue(cache.read().isEmpty())
    }
}
