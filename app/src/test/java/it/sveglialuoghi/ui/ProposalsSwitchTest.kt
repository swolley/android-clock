package it.sveglialuoghi.ui

import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.location.ProposalChecks
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProposalsSwitchTest {
    private val env = AlarmTestEnv()

    init {
        WorkManagerTestInitHelper.initializeTestWorkManager(env.context)
    }

    @After
    fun tearDown() = env.close()

    @Test
    fun alarms_are_rescheduled_before_geofences_and_a_stuck_sync_does_not_block() = runTest {
        val place = env.repo.upsertPlace(Place(0, "Office", 45.0, 9.0, 300))
        env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = place))
        // Not scheduled yet: the switch must schedule it, before the geofence sync.
        assertEquals(0, env.shadowAlarmManager.scheduledAlarms.size)

        var scheduledWhenSyncStarted = -1
        // Play services never answers.
        applyProposalsSwitch(env.context, on = true) {
            scheduledWhenSyncStarted = env.shadowAlarmManager.scheduledAlarms.size
            awaitCancellation()
        }

        // An enabled place alarm keeps ringing with proposals on, like a normal alarm.
        assertEquals(1, scheduledWhenSyncStarted)
        assertEquals(env.now.plusDays(1).withHour(7).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
        assertTrue(env.settings.current().proposalsOn)
        val periodic = WorkManager.getInstance(env.context).getWorkInfosForUniqueWork(ProposalChecks.PERIODIC_WORK).get()
        assertTrue(periodic.any { !it.state.isFinished })
    }
}
