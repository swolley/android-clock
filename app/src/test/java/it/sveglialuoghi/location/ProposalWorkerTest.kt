package it.sveglialuoghi.location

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

    @After
    fun tearDown() = env.close()

    private fun runWorker(): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder<ProposalWorker>(env.context).build().doWork()
    }

    /** Proposals on, a place at [home], and a daily 18:00 alarm linked to it (today's ring is within the lead). */
    private fun seed(): Long = runBlocking {
        env.settings.update { it.copy(proposalsOn = true) }
        val placeId = env.repo.upsertPlace(Place(0, "Casa", home.lat, home.lon, 300))
        env.repo.upsert(env.alarm(18, 0, Repeat.Daily).copy(placeId = placeId))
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
}
