package it.sveglialuoghi.proposal

import android.app.NotificationManager
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class ProposalActionsTest {
    private val env = AlarmTestEnv()
    private val nm = env.context.getSystemService(NotificationManager::class.java)

    @After
    fun tearDown() = env.close()

    /**
     * Proposals on, a place, and a daily 18:00 alarm linked to it, off unless [enabled]. Today's
     * 18:00 is the proposed ring.
     */
    private suspend fun placeAlarm(enabled: Boolean = false): Pair<Long, Place> {
        env.settings.update { it.copy(proposalsOn = true) }
        val place = Place(0, "Casa", 45.46, 9.19, 300).let { it.copy(id = env.repo.upsertPlace(it)) }
        return env.repo.upsert(env.alarm(18, 0, Repeat.Daily).copy(placeId = place.id, enabled = enabled)) to place
    }

    private val todayAt18 get() = env.now.withHour(18)

    @Test
    fun arm_turns_alarm_on_for_good_and_schedules() = runTest {
        val (id, place) = placeAlarm()
        env.repo.update(id) { it.copy(skippedRing = env.now.plusDays(1).withHour(18).toInstant()) }
        val ring = todayAt18.toInstant()
        assertTrue(ProposalActions.arm(env.context, id, place.id, ring))
        val after = env.repo.get(id)!!
        assertTrue(after.enabled)
        assertNull(after.armedRing)
        assertNull(after.skippedRing)
        assertEquals(ring.toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun accepted_alarm_still_on_after_it_rang_and_rings_next_day() = runTest {
        val (id, place) = placeAlarm()
        val ring = todayAt18.toInstant()
        assertTrue(ProposalActions.arm(env.context, id, place.id, ring))
        it.sveglialuoghi.alarm.AlarmActions.onRang(env.context, id, ring)
        assertTrue(env.repo.get(id)!!.enabled)
        // Nothing to confirm again: tomorrow's ring is scheduled by itself. (The fixed clock is
        // still before today's ring, so the next ring is computed from now.)
        assertEquals(ring.toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
        assertEquals(
            listOf(ring.toEpochMilli(), env.now.plusDays(1).withHour(18).toInstant().toEpochMilli()),
            it.sveglialuoghi.alarm.RingCache(env.context).read().filter { it.alarmId == id }.map { it.ringMillis }.take(2),
        )
    }

    @Test
    fun arm_already_enabled_returns_false() = runTest {
        val (id, place) = placeAlarm(enabled = true)
        assertFalse(ProposalActions.arm(env.context, id, place.id, todayAt18.toInstant()))
        assertTrue(env.repo.get(id)!!.enabled)
    }

    @Test
    fun arm_cancelled_after_the_update_still_reschedules() = runBlocking {
        val (id, place) = placeAlarm()
        val ring = todayAt18.toInstant()
        // As when the receiver's time limit cancels the work right after the database update.
        val job = launch(Dispatchers.IO) { ProposalActions.arm(env.context, id, place.id, ring) }
        val deadline = System.currentTimeMillis() + 10_000
        while (!env.repo.get(id)!!.enabled && System.currentTimeMillis() < deadline) Thread.sleep(1)
        job.cancelAndJoin()
        assertTrue(env.repo.get(id)!!.enabled)
        assertEquals(ring.toEpochMilli(), env.alarmManager.nextAlarmClock?.triggerTime)
    }

    @Test
    fun arm_stale_alarm_deleted_returns_false() = runTest {
        val (id, place) = placeAlarm()
        env.repo.delete(id)
        assertFalse(ProposalActions.arm(env.context, id, place.id, todayAt18.toInstant()))
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun arm_stale_time_changed_returns_false() = runTest {
        env.settings.update { it.copy(proposalsOn = true) }
        val placeId = env.repo.upsertPlace(Place(0, "Casa", 45.46, 9.19, 300))
        val id = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(placeId = placeId, enabled = false))
        val proposed = env.now.plusDays(1).withHour(7).toInstant()
        // Edited from 07:00 to 08:00 after the proposal was shown.
        env.repo.update(id) { it.copy(hour = 8) }
        assertFalse(ProposalActions.arm(env.context, id, placeId, proposed))
        assertFalse(env.repo.get(id)!!.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun arm_past_ring_returns_false() = runTest {
        val (id, place) = placeAlarm()
        assertFalse(ProposalActions.arm(env.context, id, place.id, env.now.withHour(9).toInstant().minusSeconds(3600 * 24)))
        assertFalse(env.repo.get(id)!!.enabled)
    }

    @Test
    fun dismiss_marks_ring_as_proposed_and_skipped_without_enabling() = runTest {
        val (id, _) = placeAlarm()
        val ring = todayAt18.toInstant()
        ProposalActions.dismiss(env.context, id, ring)
        assertTrue(ProposalKey(id, ring) in env.repo.proposedKeys())
        val after = env.repo.get(id)!!
        assertEquals(ring, after.skippedRing)
        assertFalse(after.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun stale_dismiss_does_not_skip_an_alarm_turned_on_meanwhile() = runTest {
        val (id, _) = placeAlarm(enabled = true)
        val ring = todayAt18.toInstant()
        ProposalActions.dismiss(env.context, id, ring)
        assertNull(env.repo.get(id)!!.skippedRing)
    }

    @Test
    fun disableOther_repeating_skips_one_ring() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        val ring = env.now.plusDays(1).withHour(7)
        assertTrue(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, ring)))
        val after = env.repo.get(other)!!
        assertEquals(ring.toInstant(), after.skippedRing)
        assertTrue(after.enabled)
        assertEquals(env.now.plusDays(2).withHour(7).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun disableOther_once_disables() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Once))
        val ring = env.now.plusDays(1).withHour(7)
        assertTrue(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, ring)))
        assertFalse(env.repo.get(other)!!.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun disableOther_place_alarm_turns_it_off_for_good() = runTest {
        val (other, _) = placeAlarm(enabled = true)
        val ring = todayAt18
        assertTrue(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, ring)))
        val after = env.repo.get(other)!!
        assertFalse(after.enabled)
        assertNull(after.skippedRing)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun disableOther_place_once_alarm_turns_it_off() = runTest {
        val (other, _) = placeAlarm(enabled = true)
        env.repo.update(other) { it.copy(repeat = Repeat.Once) }
        assertTrue(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, todayAt18)))
        assertFalse(env.repo.get(other)!!.enabled)
    }

    @Test
    fun disableOther_stale_ring_does_nothing() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Once))
        val conflict = Conflict.OwnAlarm(env.repo.get(other)!!, env.now.plusDays(1).withHour(7))
        env.repo.update(other) { it.copy(hour = 9) }
        assertFalse(ProposalActions.disableOther(env.context, conflict))
        assertTrue(env.repo.get(other)!!.enabled)
    }

    @Test
    fun stale_arm_button_does_nothing_and_removes_notification() = runTest {
        val (id, place) = placeAlarm()
        val ring = todayAt18
        AndroidProposalNotifier(env.context, env.clock).show(Proposal(env.repo.get(id)!!, place, ring, emptyList()))
        assertEquals(1, shadowOf(nm).allNotifications.size)
        env.repo.delete(id)

        ProposalActionReceiver.handle(env.context, ProposalActionReceiver.intent(env.context, ProposalActionReceiver.ACTION_ARM, id, place.id, ring.toInstant()))

        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun arm_button_arms_and_removes_notification() = runTest {
        val (id, place) = placeAlarm()
        val ring = todayAt18
        AndroidProposalNotifier(env.context, env.clock).show(Proposal(env.repo.get(id)!!, place, ring, emptyList()))

        ProposalActionReceiver.handle(env.context, ProposalActionReceiver.intent(env.context, ProposalActionReceiver.ACTION_ARM, id, place.id, ring.toInstant()))

        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertTrue(env.repo.get(id)!!.enabled)
    }

    @Test
    fun arm_stale_place_changed_returns_false() = runTest {
        val (id, place) = placeAlarm()
        val office = env.repo.upsertPlace(Place(0, "Ufficio", 45.0, 9.0, 300))
        env.repo.update(id) { it.copy(placeId = office) }
        assertFalse(ProposalActions.arm(env.context, id, place.id, todayAt18.toInstant()))
        assertFalse(env.repo.get(id)!!.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun arm_stale_place_unlinked_returns_false() = runTest {
        val (id, place) = placeAlarm()
        env.repo.update(id) { it.copy(placeId = null, enabled = false) }
        assertFalse(ProposalActions.arm(env.context, id, place.id, todayAt18.toInstant()))
        assertFalse(env.repo.get(id)!!.enabled)
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun arm_with_proposals_off_returns_false() = runTest {
        val (id, place) = placeAlarm()
        env.settings.update { it.copy(proposalsOn = false) }
        assertFalse(ProposalActions.arm(env.context, id, place.id, todayAt18.toInstant()))
        assertFalse(env.repo.get(id)!!.enabled)
    }

    @Test
    fun stale_dismiss_on_deleted_alarm_does_nothing_and_removes_notification() = runTest {
        val (id, place) = placeAlarm()
        val ring = todayAt18
        AndroidProposalNotifier(env.context, env.clock).show(Proposal(env.repo.get(id)!!, place, ring, emptyList()))
        env.repo.delete(id)

        ProposalActionReceiver.handle(env.context, ProposalActionReceiver.intent(env.context, ProposalActionReceiver.ACTION_DISMISS, id, place.id, ring.toInstant()))

        assertTrue(shadowOf(nm).allNotifications.isEmpty())
        assertTrue(env.repo.proposedKeys().isEmpty())
        assertNull(env.alarmManager.nextAlarmClock)
    }

    @Test
    fun disableOther_repeating_second_upcoming_ring() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Daily))
        // Next ring is tomorrow 07:00; the conflict is with the one after it.
        val ring = env.now.plusDays(2).withHour(7)
        assertTrue(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, ring)))
        assertEquals(ring.toInstant(), env.repo.get(other)!!.skippedRing)
        assertEquals(env.now.plusDays(1).withHour(7).toInstant().toEpochMilli(), env.alarmManager.nextAlarmClock.triggerTime)
    }

    @Test
    fun disableOther_place_alarm_already_off_does_nothing() = runTest {
        val (other, _) = placeAlarm()
        assertFalse(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, todayAt18)))
        assertNull(env.repo.get(other)!!.skippedRing)
        assertFalse(env.repo.get(other)!!.enabled)
    }

    @Test
    fun disableOther_disabled_alarm_does_nothing() = runTest {
        val other = env.repo.upsert(env.alarm(7, 0, Repeat.Daily).copy(enabled = false))
        assertFalse(ProposalActions.disableOther(env.context, Conflict.OwnAlarm(env.repo.get(other)!!, env.now.plusDays(1).withHour(7))))
        assertNull(env.repo.get(other)!!.skippedRing)
    }
}
