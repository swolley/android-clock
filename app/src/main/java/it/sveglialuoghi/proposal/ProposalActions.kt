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
     * Arms [ring] of [alarmId] so it rings once, then reschedules. Returns false and changes
     * nothing if the proposal is stale: the alarm is gone, is no longer linked to [placeId],
     * proposals are off, or [ring] is no longer one of its future scheduled rings (the alarm
     * was edited after the proposal, or the ring has passed). `enabled` is not checked: with
     * proposals on, a place alarm's days define when to propose.
     */
    suspend fun arm(context: Context, alarmId: Long, placeId: Long, ring: Instant): Boolean {
        if (!ServiceLocator.settings(context).current().proposalsOn) return false
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        // Not cancellable: a time limit must never leave the update without its reschedule.
        return withContext(NonCancellable) {
            var armed = false
            repo.update(alarmId) { alarm ->
                if (alarm.placeId != placeId || !alarm.isScheduledRing(ring, now)) return@update alarm
                armed = true
                alarm.copy(armedRing = ring, skippedRing = alarm.skippedRing.takeUnless { it == ring })
            }
            if (armed) ServiceLocator.scheduler(context).rescheduleAll()
            armed
        }
    }

    /**
     * "Skip today": the ring is closed and never proposed again. Nothing is scheduled. A
     * deleted alarm leaves nothing to record.
     */
    suspend fun dismiss(context: Context, alarmId: Long, ring: Instant) {
        val repo = ServiceLocator.repository(context)
        if (repo.get(alarmId) == null) return
        // The check already logged it; logging again keeps this true whatever cleared the log.
        repo.markProposed(ProposalKey(alarmId, ring))
    }

    /**
     * Switches off the conflicting ring of another of our alarms: an armed ring is cleared, a
     * `Once` alarm is disabled, a repeating alarm skips that single ring. Returns false and
     * changes nothing if the alarm is gone or will no longer ring at [Conflict.OwnAlarm.ring]:
     * the ring must be its armed ring or, for an alarm acting as a normal enabled alarm, one of
     * its scheduled rings that is not skipped.
     */
    suspend fun disableOther(context: Context, conflict: Conflict.OwnAlarm): Boolean {
        val repo = ServiceLocator.repository(context)
        val proposalsOn = ServiceLocator.settings(context).current().proposalsOn
        val now = ZonedDateTime.now(ServiceLocator.clock())
        val ring = conflict.ring.toInstant()
        // Not cancellable: a closed screen must never leave the update without its reschedule.
        return withContext(NonCancellable) {
            var changed = false
            repo.update(conflict.alarm.id) { alarm ->
                val actsAsNormal = (alarm.placeId == null || !proposalsOn) && alarm.repeat != Repeat.OnDemand
                val stillRings = alarm.armedRing == ring ||
                    (actsAsNormal && alarm.enabled && alarm.skippedRing != ring && alarm.isScheduledRing(ring, now))
                if (!stillRings) return@update alarm
                changed = true
                when {
                    alarm.armedRing == ring -> alarm.copy(armedRing = null)
                    alarm.repeat == Repeat.Once -> alarm.copy(enabled = false)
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
