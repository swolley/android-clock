package it.sveglialuoghi.alarm

import android.content.Intent
import android.os.UserManager
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DirectBootTest {
    private val env = AlarmTestEnv()
    private val cache = RingCache(env.context)
    private val userManager = shadowOf(env.context.getSystemService(UserManager::class.java))
    private val nowMillis = env.now.toInstant().toEpochMilli()

    @After
    fun tearDown() {
        userManager.setUserUnlocked(true)
        env.close()
    }

    private fun cached(id: Long, millis: Long, label: String = "Treno", snoozeMinutes: Int = 10) = CachedRing(
        alarmId = id, ringMillis = millis, label = label, ringtoneUri = null,
        vibrate = true, gradualVolume = false, snoozeMinutes = snoozeMinutes,
    )

    /** What a reboot does to AlarmManager: every registered alarm is gone. */
    private fun simulateReboot() {
        env.shadowAlarmManager.scheduledAlarms.toList().forEach { env.alarmManager.cancel(it.operation!!) }
        assertTrue(env.shadowAlarmManager.scheduledAlarms.isEmpty())
    }

    private fun scheduledByRequestCode() =
        env.shadowAlarmManager.scheduledAlarms.associate { shadowOf(it.operation).requestCode to it.triggerAtTime }

    @Test
    fun rescheduleAll_writes_cache() = runTest {
        val id = env.repo.upsert(
            env.alarm(7, 30, Repeat.Daily).copy(label = "Palestra", ringtoneUri = "content://x", vibrate = true, snoozeMinutes = 5),
        )
        env.repo.upsert(env.alarm(8, 0, Repeat.Daily).copy(enabled = false))
        env.scheduler().rescheduleAll()

        val expected = CachedRing(
            alarmId = id, ringMillis = env.now.plusDays(1).withHour(7).withMinute(30).toInstant().toEpochMilli(),
            label = "Palestra", ringtoneUri = "content://x", vibrate = true, gradualVolume = false, snoozeMinutes = 5,
        )
        assertEquals(listOf(expected), cache.read())

        // Switching it off removes it from the cache at the next reschedule.
        env.repo.upsert(env.repo.get(id)!!.copy(enabled = false))
        env.scheduler().rescheduleAll()
        assertTrue(cache.read().isEmpty())
    }

    @Test
    fun locked_boot_schedules_from_cache() = runTest {
        userManager.setUserUnlocked(false)
        val ring = env.now.plusHours(8).toInstant().toEpochMilli()
        cache.write(listOf(cached(42, ring)))
        // Room holds something else: while locked it must not be read.
        env.repo.upsert(env.alarm(11, 0, Repeat.Daily))

        RescheduleReceiver.handle(env.context, Intent.ACTION_LOCKED_BOOT_COMPLETED)

        assertEquals(ring, env.alarmManager.nextAlarmClock.triggerTime)
        val op = env.shadowAlarmManager.scheduledAlarms.single().operation
        assertEquals(42, shadowOf(op).requestCode)
        assertEquals(42L, shadowOf(op).savedIntent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1))
        assertEquals(ring, shadowOf(op).savedIntent.getLongExtra(AlarmReceiver.EXTRA_RING_AT, -1))
    }

    @Test
    fun past_cached_rings_ignored() = runTest {
        userManager.setUserUnlocked(false)
        val future = env.now.plusHours(2).toInstant().toEpochMilli()
        cache.write(listOf(cached(1, nowMillis - 60_000L), cached(2, future)))
        cache.writeSnooze(cached(3, nowMillis - 1L))

        RescheduleReceiver.handle(env.context, Intent.ACTION_LOCKED_BOOT_COMPLETED)

        assertEquals(mapOf(2 to future), scheduledByRequestCode())
    }

    @Test
    fun cached_snooze_rescheduled_after_boot() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once).copy(enabled = false, label = "Medicina"))
        AlarmActions.snooze(env.context, id, 5)
        val snoozeAt = env.now.plusMinutes(5).toInstant().toEpochMilli()
        assertEquals(snoozeAt, cache.snoozes().single().ringMillis)
        assertEquals("Medicina", cache.snoozes().single().label)

        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            simulateReboot()
            RescheduleReceiver.handle(env.context, action)
            assertEquals(action, mapOf(-id.toInt() to snoozeAt), scheduledByRequestCode())
        }

        // Before the first unlock too, from the cache alone.
        simulateReboot()
        userManager.setUserUnlocked(false)
        RescheduleReceiver.handle(env.context, Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(mapOf(-id.toInt() to snoozeAt), scheduledByRequestCode())
        val op = env.shadowAlarmManager.scheduledAlarms.single().operation
        assertTrue(shadowOf(op).savedIntent.getBooleanExtra(AlarmReceiver.EXTRA_SNOOZED, false))
    }

    @Test
    fun locked_ring_defers_onRang_until_boot_completed() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Once))
        val ring = env.now.withHour(9).toInstant()
        userManager.setUserUnlocked(false)

        AlarmReceiver.handleAsync(env.context, AlarmReceiver.ringIntent(env.context, id, ring))

        assertTrue(env.repo.get(id)!!.enabled)
        assertEquals(listOf(PendingRing(id, ring.toEpochMilli())), cache.pending())

        userManager.setUserUnlocked(true)
        RescheduleReceiver.handle(env.context, Intent.ACTION_BOOT_COMPLETED)
        assertFalse(env.repo.get(id)!!.enabled)
        assertTrue(cache.pending().isEmpty())
    }

    @Test
    fun locked_snooze_uses_cache_only() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Daily).copy(snoozeMinutes = 3))
        cache.write(listOf(cached(id, env.now.plusDays(1).toInstant().toEpochMilli(), label = "Cache", snoozeMinutes = 7)))
        userManager.setUserUnlocked(false)

        AlarmReceiver.handleAsync(env.context, AlarmReceiver.buttonIntent(env.context, AlarmReceiver.ACTION_SNOOZE, id))

        val snoozeAt = env.now.plusMinutes(7).toInstant().toEpochMilli()
        assertEquals(snoozeAt, scheduledByRequestCode()[-id.toInt()])
        assertEquals(cached(id, snoozeAt, label = "Cache", snoozeMinutes = 7), cache.snoozes().single())
    }

    @Test
    fun snooze_removed_from_cache_when_alarm_deleted() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Daily))
        env.scheduler().rescheduleAll()
        AlarmActions.snooze(env.context, id, 5)
        assertEquals(1, cache.snoozes().size)

        env.scheduler().cancel(id)

        assertTrue(cache.snoozes().isEmpty())
        assertTrue(cache.read().isEmpty())
    }

    @Test
    fun snooze_removed_from_cache_when_stopped_after_ringing() = runTest {
        // A snooze that is due has rung; stopping it removes it. A future snooze stays.
        cache.writeSnooze(cached(5, nowMillis))
        cache.writeSnooze(cached(6, nowMillis + 300_000L))
        AlarmActions.stop(env.context, 5)
        AlarmActions.stop(env.context, 6)
        assertEquals(listOf(6L), cache.snoozes().map { it.alarmId })
    }

    @Test
    fun ringing_reads_settings_from_cache_while_locked() = runTest {
        val id = env.repo.upsert(env.alarm(9, 0, Repeat.Daily).copy(label = "Room"))
        cache.write(listOf(cached(id, nowMillis + 60_000L, label = "Cache")))
        userManager.setUserUnlocked(false)

        val loaded = RingingService.loadRing(env.context, id)
        assertEquals(RingSettings(label = "Cache", ringtoneUri = null, vibrate = true, gradualVolume = false), loaded)

        // Nothing cached: ring with the defaults rather than treating the alarm as deleted.
        assertEquals(RingSettings.DEFAULT, RingingService.loadRing(env.context, id + 100))
    }

    @Test
    fun ringing_snooze_removed_from_cache_once_loaded() = runTest {
        cache.writeSnooze(cached(8, nowMillis, label = "Snooze"))
        userManager.setUserUnlocked(false)
        assertEquals("Snooze", RingingService.loadRing(env.context, 8)?.label)
        assertTrue(cache.snoozes().isEmpty())
    }
}
