package it.sveglialuoghi.data

import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaceModelMigrationTest {
    private val env = AlarmTestEnv()

    @After
    fun tearDown() = env.close()

    private val future get() = env.now.plusHours(20).toInstant()
    private val past get() = env.now.minusHours(3).toInstant()

    /** Data as an older version left it: suggestions on, the migration not run. */
    private suspend fun oldVersion() = env.settings.update { it.copy(proposalsOn = true, placeModelV2Done = false) }

    @Test
    fun place_alarms_follow_their_armed_ring_and_lose_it() = runTest {
        oldVersion()
        val armed = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1, armedRing = future))
        val rang = env.repo.upsert(env.alarm(8, 0, Repeat.Daily).copy(placeId = 1, armedRing = past))
        val unarmed = env.repo.upsert(env.alarm(9, 0, Repeat.Daily).copy(placeId = 2))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertTrue(env.repo.get(armed)!!.enabled)
        assertFalse(env.repo.get(rang)!!.enabled)
        assertFalse(env.repo.get(unarmed)!!.enabled)
        assertTrue(env.repo.allAlarms().all { it.armedRing == null })
        assertTrue(env.settings.current().placeModelV2Done)
    }

    @Test
    fun unlinked_alarms_are_untouched_but_lose_armed_ring() = runTest {
        oldVersion()
        val on = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        val off = env.repo.upsert(env.alarm(8, 0, Repeat.Weekdays).copy(enabled = false, armedRing = past))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertEquals(env.alarm(7, 0, Repeat.Daily).copy(id = on), env.repo.get(on))
        assertEquals(env.alarm(8, 0, Repeat.Weekdays).copy(id = off, enabled = false), env.repo.get(off))
    }

    @Test
    fun on_demand_becomes_daily_and_off() = runTest {
        oldVersion()
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.OnDemand).copy(armedRing = future))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        val after = env.repo.get(id)!!
        assertEquals(Repeat.Daily, after.repeat)
        assertFalse(after.enabled)
        assertNull(after.armedRing)
    }

    @Test
    fun place_alarm_with_suggestions_off_keeps_its_switch() = runTest {
        // With suggestions off it worked as a normal alarm: its `enabled` was its switch.
        env.settings.update { it.copy(proposalsOn = false, placeModelV2Done = false) }
        val on = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1))
        val off = env.repo.upsert(env.alarm(8, 0, Repeat.Daily).copy(placeId = 1, enabled = false))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertTrue(env.repo.get(on)!!.enabled)
        assertFalse(env.repo.get(off)!!.enabled)
    }

    @Test
    fun runs_only_once() = runTest {
        oldVersion()
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1, armedRing = future))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertTrue(env.repo.get(id)!!.enabled)
        // A second run (next app start) must not switch it off again although it has no armed ring.
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertTrue(env.repo.get(id)!!.enabled)
        val later = env.repo.upsert(env.alarm(9, 0, Repeat.OnDemand).copy(placeId = 1))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertEquals(Repeat.OnDemand, env.repo.get(later)!!.repeat)
    }

    @Test
    fun runs_before_the_first_reschedule() = runTest {
        oldVersion()
        // Unarmed place alarm: with the new meaning of `enabled` it would ring; it must not.
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1))
        env.scheduler().rescheduleAll()
        assertNull(env.alarmManager.nextAlarmClock)
        assertTrue(env.settings.current().placeModelV2Done)
    }

    @Test
    fun failure_leaves_flag_unset_and_does_not_throw() = runTest {
        oldVersion()
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1, armedRing = future))
        env.close() // The database is closed: the transaction fails.
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertFalse(env.settings.current().placeModelV2Done)
    }
}
