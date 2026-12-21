package it.sveglialuoghi.location

import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.GeoPoint
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.proposal.ProposalNotifier
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProposalWorkerTest {
    private val env = AlarmTestEnv()
    private val home = GeoPoint(45.4642, 9.19)
    private var location: suspend () -> GeoPoint? = { home }
    private val shown = mutableListOf<Proposal>()

    init {
        ServiceLocator.locationSourceOverride = object : LocationSource {
            override suspend fun current(): GeoPoint? = location()
        }
        ServiceLocator.proposalNotifierOverride = object : ProposalNotifier {
            override fun show(p: Proposal) {
                shown += p
            }
        }
    }

    private val synced = mutableListOf<Boolean>()

    init {
        ProposalWorker.geofenceSync = { _, initialTrigger -> synced += initialTrigger }
    }

    @After
    fun tearDown() {
        ProposalWorker.geofenceSync = ProposalWorker.DEFAULT_GEOFENCE_SYNC
        env.close()
    }

    private fun runWorker(input: Data = Data.EMPTY): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder<ProposalWorker>(env.context).setInputData(input).build().doWork()
    }

    /** Proposals on, a place at [home], and a daily 18:00 alarm linked to it, off (today's ring is within the lead). */
    private fun seed(): Long = runBlocking {
        env.settings.update { it.copy(proposalsOn = true) }
        val placeId = env.repo.upsertPlace(Place(0, "Casa", home.lat, home.lon, 300))
        env.repo.upsert(env.alarm(18, 0, Repeat.Daily).copy(placeId = placeId, enabled = false))
    }

    @Test
    fun null_location_no_proposals_success() {
        seed()
        location = { null }
        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertTrue(shown.isEmpty())
        assertTrue(runBlocking { env.repo.proposedKeys() }.isEmpty())
    }

    @Test
    fun location_source_throws_success() {
        seed()
        location = { throw SecurityException("permission revoked") }
        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertTrue(shown.isEmpty())
    }

    @Test
    fun proposals_off_does_nothing() {
        seed()
        runBlocking { env.settings.update { it.copy(proposalsOn = false) } }
        var asked = false
        location = { asked = true; home }
        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertTrue(shown.isEmpty())
        assertEquals(false, asked)
    }

    @Test
    fun shows_and_logs_proposal_once() {
        val id = seed()
        assertEquals(ListenableWorker.Result.success(), runWorker())
        assertEquals(ListenableWorker.Result.success(), runWorker())

        val p = shown.single()
        assertEquals(id, p.alarm.id)
        assertEquals(env.now.withHour(18), p.ring)
        assertEquals(setOf(ProposalKey(id, env.now.withHour(18).toInstant())), runBlocking { env.repo.proposedKeys() })
    }

    @Test
    fun away_from_place_no_proposal() {
        seed()
        location = { GeoPoint(41.9, 12.5) }
        runWorker()
        assertTrue(shown.isEmpty())
    }

    @Test
    fun prunes_log_entries_older_than_two_days() {
        seed()
        val old = ProposalKey(99, env.now.minusDays(2).minusMinutes(1).toInstant())
        val recent = ProposalKey(98, env.now.minusDays(1).toInstant())
        runBlocking {
            env.repo.markProposed(old)
            env.repo.markProposed(recent)
        }
        location = { null }
        runWorker()
        assertEquals(setOf(recent), runBlocking { env.repo.proposedKeys() })
    }

    @Test
    fun triggering_location_is_used_without_location_source() {
        val id = seed()
        var asked = false
        location = { asked = true; null }
        val fix = env.now.minusMinutes(5).toInstant()
        runWorker(ProposalWorker.triggeredInput(home, fix))
        assertEquals(id, shown.single().alarm.id)
        assertFalse(asked)
    }

    @Test
    fun stale_triggering_location_falls_back_to_location_source() {
        seed()
        var asked = false
        location = { asked = true; null }
        runWorker(ProposalWorker.triggeredInput(home, env.now.minusHours(3).toInstant()))
        assertTrue(shown.isEmpty())
        assertTrue(asked)
    }

    @Test
    fun periodic_run_resyncs_geofences_triggered_run_does_not() {
        seed()
        runWorker(ProposalWorker.periodicInput())
        assertEquals(listOf(false), synced)
        runWorker(ProposalWorker.triggeredInput(home, env.now.toInstant()))
        runWorker()
        assertEquals(listOf(false), synced)
    }

    @Test
    fun periodic_run_with_proposals_off_does_not_sync() {
        seed()
        runBlocking { env.settings.update { it.copy(proposalsOn = false) } }
        runWorker(ProposalWorker.periodicInput())
        assertTrue(synced.isEmpty())
    }

    @Test
    fun own_alarm_clock_is_not_a_system_conflict() {
        val id = seed()
        // Our own 17:00 alarm is registered with setAlarmClock: it is AlarmManager's next alarm clock,
        // but it must show up only as an own-alarm conflict.
        val other = runBlocking {
            env.repo.upsert(env.alarm(17, 0, Repeat.Daily)).also { env.scheduler().rescheduleAll() }
        }
        runWorker()
        val conflicts = shown.single { it.alarm.id == id }.conflicts
        assertEquals(listOf(other), conflicts.filterIsInstance<Conflict.OwnAlarm>().map { it.alarm.id })
        assertTrue(conflicts.none { it is Conflict.SystemClock })
    }

    @Test
    fun enabled_place_alarm_is_not_proposed_and_manual_check_says_already_on() {
        val id = seed()
        runBlocking { env.repo.update(id) { it.copy(enabled = true) } }
        runWorker()
        assertTrue(shown.isEmpty())
        assertEquals(CheckOutcome.AlreadyDone, runBlocking { ProposalCheck.run(env.context, manual = true) })
    }

    @Test
    fun manual_check_proposes_a_skipped_ring_again() {
        val id = seed()
        runWorker()
        val ring = shown.single().ring.toInstant()
        runBlocking { it.sveglialuoghi.proposal.ProposalActions.dismiss(env.context, id, ring) }
        shown.clear()
        runWorker()
        assertTrue(shown.isEmpty())
        assertEquals(CheckOutcome.Proposed(1), runBlocking { ProposalCheck.run(env.context, manual = true) })
    }
}
