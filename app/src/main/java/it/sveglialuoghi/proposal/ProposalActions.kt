package it.sveglialuoghi.proposal

import android.content.Context
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.scheduledRings
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZonedDateTime

/** What the buttons of a proposal do. Every action checks that the proposal is still current. */
object ProposalActions {
    /**
     * "Turn on": switches [alarmId] on for good, so it rings on its days from [ring] on, clears
     * its skip, then reschedules. Returns false and changes nothing if the proposal is stale:
     * the alarm is gone, is already on, is no longer linked to [placeId], proposals are off,
     * or [ring] is no longer one of its future scheduled rings (the alarm was edited after the
     * proposal, or the ring has passed).
     */
    suspend fun arm(context: Context, alarmId: Long, placeId: Long, ring: Instant): Boolean {
        if (!ServiceLocator.settings(context).current().proposalsOn) return false
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        // Not cancellable: a time limit must never leave the update without its reschedule.
        return withContext(NonCancellable) {
            var turnedOn = false
            repo.update(alarmId) { alarm ->
                if (alarm.enabled || alarm.placeId != placeId || !alarm.isScheduledRing(ring, now)) return@update alarm
                turnedOn = true
                alarm.copy(enabled = true, skippedRing = null)
            }
            if (turnedOn) ServiceLocator.scheduler(context).rescheduleAll()
            turnedOn
        }
    }

    /**
     * "Skip today": the ring is closed and never proposed again: it becomes the alarm's skipped
     * ring (the alarm is not switched on). A deleted alarm leaves nothing to record. An alarm
     * switched on meanwhile is left as it is (a stale button must not cancel a real ring), and so
     * is one whose [ring] is no longer one of its future scheduled rings.
     */
    suspend fun dismiss(context: Context, alarmId: Long, ring: Instant) {
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        if (repo.get(alarmId) == null) return
        // The check already logged it; logging again keeps this true whatever cleared the log.
        repo.markProposed(ProposalKey(alarmId, ring))
        withContext(NonCancellable) {
            var changed = false
            repo.update(alarmId) { alarm ->
                if (alarm.enabled || alarm.skippedRing == ring || !alarm.isScheduledRing(ring, now)) return@update alarm
                changed = true
                alarm.copy(skippedRing = ring)
            }
            if (changed) ServiceLocator.scheduler(context).rescheduleAll()
        }
    }

    /**
     * "Turn off" the other alarm of a conflict, so it does not ring at [Conflict.OwnAlarm.ring]:
     * an alarm linked to a place is switched off for good (a suggestion turns it on again when
     * the phone is back at its place), a `Once` alarm is switched off, an unlinked repeating
     * alarm skips that single ring only. Returns false and changes nothing if the alarm is gone
     * or will no longer ring then: it must be on, and the ring one of its future scheduled rings
     * that is not skipped.
     */
    suspend fun disableOther(context: Context, conflict: Conflict.OwnAlarm): Boolean {
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        val ring = conflict.ring.toInstant()
        // Not cancellable: a closed screen must never leave the update without its reschedule.
        return withContext(NonCancellable) {
            var changed = false
            repo.update(conflict.alarm.id) { alarm ->
                val stillRings = alarm.enabled && alarm.skippedRing != ring && alarm.isScheduledRing(ring, now)
                if (!stillRings) return@update alarm
                changed = true
                when {
                    alarm.placeId != null || alarm.repeat == Repeat.Once -> alarm.copy(enabled = false)
                    else -> alarm.copy(skippedRing = ring)
                }
            }
            if (changed) ServiceLocator.scheduler(context).rescheduleAll()
            changed
        }
    }

    /** True if [ring] is one of the alarm's scheduled rings after [now]. */
    private fun Alarm.isScheduledRing(ring: Instant, now: ZonedDateTime): Boolean =
        scheduledRings(this, now, ring.atZone(now.zone).plusMinutes(1)).any { it.toInstant() == ring }
}
