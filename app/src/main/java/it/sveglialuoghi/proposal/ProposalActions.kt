package it.sveglialuoghi.proposal

import android.content.Context
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.nextRing
import it.sveglialuoghi.domain.scheduledRings
import java.time.Instant
import java.time.ZonedDateTime

/** What the buttons of a proposal do. Every action checks that the proposal is still current. */
object ProposalActions {
    /**
     * Arms [ring] of [alarmId] so it rings once, then reschedules. Returns false and changes
     * nothing if the alarm is gone or [ring] is no longer one of its future scheduled rings
     * (the alarm was edited after the proposal, or the ring has passed).
     */
    suspend fun arm(context: Context, alarmId: Long, ring: Instant): Boolean {
        val repo = ServiceLocator.repository(context)
        val now = ZonedDateTime.now(ServiceLocator.clock())
        var armed = false
        repo.update(alarmId) { alarm ->
            val current = scheduledRings(alarm, now, ring.atZone(now.zone).plusMinutes(1)).any { it.toInstant() == ring }
            if (!current) return@update alarm
            armed = true
            alarm.copy(armedRing = ring, skippedRing = alarm.skippedRing.takeUnless { it == ring })
        }
        if (armed) ServiceLocator.scheduler(context).rescheduleAll()
        return armed
    }

    /** "Skip today": the ring is closed and never proposed again. Nothing is scheduled. */
    suspend fun dismiss(context: Context, alarmId: Long, ring: Instant) {
        // The check already logged it; logging again keeps this true whatever cleared the log.
        ServiceLocator.repository(context).markProposed(ProposalKey(alarmId, ring))
    }

    /**
     * Switches off the conflicting ring of another of our alarms: an armed ring is cleared, a
     * `Once` alarm is disabled, a repeating alarm skips that single ring. Returns false and
     * changes nothing if the alarm is gone or its next ring is no longer [Conflict.OwnAlarm.ring].
     */
    suspend fun disableOther(context: Context, conflict: Conflict.OwnAlarm): Boolean {
        val repo = ServiceLocator.repository(context)
        val proposalsOn = ServiceLocator.settings(context).current().proposalsOn
        val now = ZonedDateTime.now(ServiceLocator.clock())
        val ring = conflict.ring.toInstant()
        var changed = false
        repo.update(conflict.alarm.id) { alarm ->
            if (nextRing(alarm, now, proposalsOn)?.toInstant() != ring) return@update alarm
            changed = true
            when {
                alarm.armedRing == ring -> alarm.copy(armedRing = null)
                alarm.repeat == Repeat.Once -> alarm.copy(enabled = false)
                else -> alarm.copy(skippedRing = ring)
            }
        }
        if (changed) ServiceLocator.scheduler(context).rescheduleAll()
        return changed
    }
}
