package it.sveglialuoghi.clock

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.UserManager
import android.provider.AlarmClock
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.alarm.RescheduleReceiver
import it.sveglialuoghi.alarm.Ringing
import it.sveglialuoghi.alarm.RingingService
import it.sveglialuoghi.alarm.parseSetTimer
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.TimerState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class TimerControllerTest {
    private val env = AlarmTestEnv()
    private val store = ServiceLocator.clockStore(env.context)
    private var now = Moment(1_000_000, 50_000_000, 3)
    private val timers = TimerController(env.context, store) { now }
    private val notifications = shadowOf(env.context.getSystemService(NotificationManager::class.java))
    private val userManager = shadowOf(env.context.getSystemService(UserManager::class.java))

    @After fun tearDown() {
        TimerReceiver.serviceStarter = TimerReceiver.DEFAULT_STARTER
        RingingService.setCurrentForTest(null)
        userManager.setUserUnlocked(true)
        env.close()
    }

    private fun pass(ms: Long) { now = Moment(now.elapsed + ms, now.wall + ms, now.boot) }
    private fun alarmTimes() = env.shadowAlarmManager.scheduledAlarms.map { it.triggerAtTime }
    private fun timer(id: Long) = store.timers.value.single { it.id == id }
    private fun notification(id: Long): Notification? = notifications.getNotification("timer", id.toInt())

    @Test fun alarmFollowsTheTimer() {
        val id = timers.create(120_000)
        assertEquals(listOf(1_120_000L), alarmTimes())
        assertNotNull(notification(id))
        pass(30_000); timers.plusMinute(id)
        assertEquals(listOf(1_180_000L), alarmTimes())
        timers.pause(id)
        assertTrue(alarmTimes().isEmpty())
        pass(500_000); timers.start(id)
        assertEquals(listOf(now.elapsed + 150_000), alarmTimes())
        timers.delete(id)
        assertTrue(alarmTimes().isEmpty())
        assertNull(notification(id))
    }

    @Test fun severalTimersAtOnce() {
        val a = timers.create(60_000); val b = timers.create(90_000)
        assertEquals(setOf(1_060_000L, 1_090_000L), alarmTimes().toSet())
        timers.reset(a)
        assertEquals(listOf(1_090_000L), alarmTimes())
        assertEquals(TimerState.RUNNING, timer(b).state)
    }

    @Test fun anEarlyOrOldAlarmDoesNotRing() {
        val id = timers.create(60_000)
        assertFalse(timers.onAlarm(id))
        assertEquals(TimerState.RUNNING, timer(id).state)
        assertFalse(timers.onAlarm(99))
        pass(60_000)
        assertTrue(timers.onAlarm(id))
        assertFalse(timers.onAlarm(id))
        timers.stopExpired()
        assertEquals(TimerState.RESET, timer(id).state)
    }

    @Test fun rebootBeforeUnlockRegistersTheTimerAgain() = runTest {
        // The app's own clock here: only the boot count changes.
        val id = ServiceLocator.timers(env.context).create(120_000)
        env.shadowAlarmManager.scheduledAlarms.toList().forEach { env.alarmManager.cancel(it.operation!!) }
        userManager.setUserUnlocked(false)
        RescheduleReceiver.handle(env.context, Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(1, alarmTimes().size)
        assertEquals(TimerState.RUNNING, timer(id).state)
    }

    @Test fun endedWhileOffIsShownButSilent() {
        val old = timers.create(60_000); val recent = timers.create(600_000)
        now = Moment(20_000, now.wall + 610_000, 4)
        timers.sync()
        assertEquals(TimerState.EXPIRED, timer(old).state)
        assertNotNull(notification(old))
        // Ended ten seconds ago: its alarm is in the past, so it fires at once.
        assertEquals(TimerState.RUNNING, timer(recent).state)
        assertEquals(listOf(10_000L), alarmTimes())
    }

    @Test fun lateWithThePhoneOnStillRings() {
        val id = timers.create(60_000)
        pass(600_000)
        timers.sync()
        assertEquals(TimerState.RUNNING, timer(id).state)
        assertTrue(alarmTimes().single() < now.elapsed)
        assertTrue(timers.onAlarm(id))
    }

    @Test fun stoppedJustBeforeAnotherStartIsSilent() {
        val id = timers.create(1_000)
        pass(2_000); timers.onAlarm(id)
        val service = Robolectric.buildService(TimerRingingService::class.java, Intent()).create().startCommand(0, 1)
        timers.stopExpired()
        service.startCommand(0, 2)
        ShadowLooper.idleMainLooper()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertEquals(2, shadowOf(service.get()).stopSelfId)
        service.destroy()
    }

    @Test fun expiryStartsTheServiceAndARefusalPostsTheFallback() {
        val locator = ServiceLocator.timers(env.context)
        val id = locator.create(1_000)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(2))
        TimerReceiver.serviceStarter = { _, _ -> throw IllegalStateException("background") }
        TimerReceiver().onReceive(env.context, TimerReceiver.intent(env.context, TimerReceiver.ACTION_EXPIRE, id))
        assertEquals(TimerState.EXPIRED, timer(id).state)
        assertTrue(notifications.allNotifications.any { it.fullScreenIntent != null })
    }

    @Test fun anAlarmKeepsTheScreenWhileATimerRings() {
        val id = timers.create(1_000)
        pass(2_000); timers.onAlarm(id)
        RingingService.setCurrentForTest(Ringing(7, "Alarm"))
        val service = Robolectric.buildService(TimerRingingService::class.java, Intent()).create().startCommand(0, 1)
        ShadowLooper.idleMainLooper()
        val shadow = shadowOf(service.get())
        assertNull(shadow.lastForegroundNotification.fullScreenIntent)
        RingingService.setCurrentForTest(null)
        ShadowLooper.idleMainLooper()
        assertNotNull(shadow.lastForegroundNotification.fullScreenIntent)
        assertFalse(shadow.isStoppedBySelf)
        timers.stopExpired()
        ShadowLooper.idleMainLooper()
        assertTrue(shadow.isStoppedBySelf)
        service.destroy()
        assertFalse(TimerRingingService.ringing.value)
    }

    @Test fun ringingEndsByItselfAndStaysVisible() {
        val id = timers.create(1_000)
        pass(2_000); timers.onAlarm(id)
        val service = Robolectric.buildService(TimerRingingService::class.java, Intent()).create().startCommand(0, 1)
        ShadowLooper.idleMainLooper()
        assertNull(notification(id))
        ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.MINUTES)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        assertEquals(TimerState.EXPIRED, timer(id).state)
        assertNotNull(notification(id))
        service.destroy()
    }

    @Test fun stopwatchNotificationFollows() {
        val watch = StopwatchController(env.context, store) { now }
        watch.start(); pass(5_000); watch.lap(); watch.pause()
        assertEquals(5_000L, store.stopwatch.value.total)
        assertNotNull(notifications.getNotification(StopwatchController.NOTIFICATION_ID))
        watch.reset()
        assertNull(notifications.getNotification(StopwatchController.NOTIFICATION_ID))
    }

    @Test fun timerRequests() {
        fun length(seconds: Int) = parseSetTimer(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds))
        assertEquals(600_000L, length(600))
        assertNull(length(0)); assertNull(length(86_401)); assertNull(parseSetTimer(Intent(AlarmClock.ACTION_SET_TIMER)))
    }
}
