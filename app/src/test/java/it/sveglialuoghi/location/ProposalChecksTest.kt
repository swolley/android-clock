package it.sveglialuoghi.location

import android.content.Intent
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.alarm.RescheduleReceiver
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ProposalChecksTest {
    private val env = AlarmTestEnv()

    init {
        WorkManagerTestInitHelper.initializeTestWorkManager(env.context)
    }

    @After
    fun tearDown() = env.close()

    private fun infos(name: String): List<WorkInfo> =
        WorkManager.getInstance(env.context).getWorkInfosForUniqueWork(name).get()

    private fun periodHours(): Long =
        TimeUnit.MILLISECONDS.toHours(infos(ProposalChecks.PERIODIC_WORK).single { !it.state.isFinished }.periodicityInfo!!.repeatIntervalMillis)

    @Test
    fun schedule_keeps_existing_and_update_changes_interval() {
        ProposalChecks.schedule(env.context, 2)
        assertEquals(2L, periodHours())
        ProposalChecks.schedule(env.context, 5) // KEEP
        assertEquals(2L, periodHours())
        ProposalChecks.updateInterval(env.context, 5)
        assertEquals(5L, periodHours())
    }

    @Test
    fun cancel_stops_periodic_work() {
        ProposalChecks.schedule(env.context, 1)
        ProposalChecks.cancel(env.context)
        assertTrue(infos(ProposalChecks.PERIODIC_WORK).all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun runNow_enqueues_one_time_work() {
        ProposalChecks.runNow(env.context)
        assertEquals(1, infos(ProposalChecks.NOW_WORK).count { !it.state.isFinished || it.state == WorkInfo.State.SUCCEEDED })
    }

    @Test
    fun boot_schedules_checks_when_proposals_on() = runTest {
        env.settings.update { it.copy(proposalsOn = true, checkIntervalHours = 3) }
        RescheduleReceiver.handle(env.context, Intent.ACTION_BOOT_COMPLETED)
        assertEquals(3L, periodHours())
    }

    @Test
    fun boot_cancels_checks_when_proposals_off() = runTest {
        ProposalChecks.schedule(env.context, 1)
        RescheduleReceiver.handle(env.context, Intent.ACTION_BOOT_COMPLETED)
        assertTrue(infos(ProposalChecks.PERIODIC_WORK).all { it.state == WorkInfo.State.CANCELLED })
    }
}
