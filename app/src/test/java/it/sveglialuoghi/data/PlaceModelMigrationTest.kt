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
    fun unlinked_alarms_keep_their_switch_and_lose_armed_ring() = runTest {
        oldVersion()
        val on = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        val off = env.repo.upsert(env.alarm(8, 0, Repeat.Weekdays).copy(enabled = false, armedRing = past))
        val armedOff = env.repo.upsert(env.alarm(9, 0, Repeat.Weekdays).copy(enabled = false, armedRing = future))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertEquals(env.alarm(7, 0, Repeat.Daily).copy(id = on), env.repo.get(on))
        assertEquals(env.alarm(8, 0, Repeat.Weekdays).copy(id = off, enabled = false), env.repo.get(off))
        // Its switch showed on through the armed ring still to come.
        assertEquals(env.alarm(9, 0, Repeat.Weekdays).copy(id = armedOff, enabled = true), env.repo.get(armedOff))
    }

    @Test
    fun on_demand_becomes_daily_on_only_if_armed_ahead() = runTest {
        oldVersion()
        val armed = env.repo.upsert(env.alarm(7, 0, Repeat.OnDemand).copy(armedRing = future))
        val rang = env.repo.upsert(env.alarm(8, 0, Repeat.OnDemand).copy(armedRing = past))
        val never = env.repo.upsert(env.alarm(9, 0, Repeat.OnDemand))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        for (id in listOf(armed, rang, never)) {
            assertEquals(Repeat.Daily, env.repo.get(id)!!.repeat)
            assertNull(env.repo.get(id)!!.armedRing)
        }
        assertTrue(env.repo.get(armed)!!.enabled)
        assertFalse(env.repo.get(rang)!!.enabled)
        assertFalse(env.repo.get(never)!!.enabled)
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
    fun flag_is_set_before_the_rows_so_a_failure_never_runs_it_twice() = runTest {
        oldVersion()
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1, armedRing = future))
        env.close() // The database is closed: the transaction fails, as a whole.
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant()) // does not throw
        // Never retried: a second run would switch off alarms turned on since.
        assertTrue(env.settings.current().placeModelV2Done)
    }

    @Test
    fun rerun_after_the_user_turned_alarms_on_changes_nothing() = runTest {
        oldVersion()
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = 1))
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertFalse(env.repo.get(id)!!.enabled)
        env.repo.update(id) { it.copy(enabled = true) } // the user turns it on
        PlaceModelMigration.ensure(env.repo, env.settings, env.clock.instant())
        assertTrue(env.repo.get(id)!!.enabled)
    }
}
