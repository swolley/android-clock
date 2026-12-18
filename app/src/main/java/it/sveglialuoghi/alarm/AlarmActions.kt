package it.sveglialuoghi.alarm

import android.content.Context
import android.content.Intent
import android.util.Log
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.afterRing
import java.time.Duration
import java.time.Instant

object AlarmActions {
    private val PENDING_MAX_AGE: Duration = Duration.ofDays(1)

    /**
     * Updates the alarm after its regular [ring] fired (not a snoozed ring), then reschedules
     * everything. A `Once` alarm acting as a normal alarm switches itself off; a place alarm
     * with proposals on only consumes its armed ring.
     */
    suspend fun onRang(context: Context, alarmId: Long, ring: Instant) {
        val repo = ServiceLocator.repository(context)
        val scheduler = ServiceLocator.scheduler(context)
        val proposalsOn = ServiceLocator.settings(context).current().proposalsOn
        val now = scheduler.clock.instant()
        // A deleted alarm (null) has nothing to update; the others are still rescheduled.
        repo.update(alarmId) { alarm ->
            alarm.afterRing(ring, proposalsOn).copy(skippedRing = alarm.skippedRing?.takeIf { it.isAfter(now) })
        }
        scheduler.rescheduleAll()
    }

    /**
     * Rings [alarmId] again in [minutes] and stops the current ringing. Before the first unlock
     * the snooze is built from [RingCache] alone; nothing in Room changes for a snooze.
     */
    suspend fun snooze(context: Context, alarmId: Long, minutes: Int) {
        val current = RingingService.current.value
        // A stale Snooze for another alarm must neither schedule nor silence anything.
        if (current != null && current.alarmId != alarmId) return
        val at = ServiceLocator.clock().instant().plus(Duration.ofMinutes(minutes.toLong()))
        if (context.isUserUnlocked()) {
            ServiceLocator.scheduler(context).scheduleSnooze(alarmId, at, minutes)
        } else {
            AlarmScheduler.scheduleSnoozeFromCache(context, alarmId, at, minutes)
        }
        stop(context, alarmId)
    }

    /**
     * Stops the ringing of [alarmId]; the ringing screen closes with the service. A cached
     * snooze of [alarmId] that is already due has rung, and is removed from [RingCache].
     */
    @Suppress("RedundantSuspendModifier") // Part of the suspend API shared with snooze and onRang.
    suspend fun stop(context: Context, alarmId: Long) {
        val current = RingingService.current.value
        // A stale button for another alarm must not silence the one ringing now.
        if (current == null || current.alarmId == alarmId) {
            context.stopService(Intent(context, RingingService::class.java))
            RingCache(context).removeSnooze(alarmId, dueBy = ServiceLocator.clock().millis())
        }
    }

    /**
     * Applies to Room the regular rings that rang before the first unlock, through [onRang].
     * Needs the user unlocked. [onRang] is idempotent, so a replay that runs twice is harmless.
     * Pending rings older than [PENDING_MAX_AGE] are dropped without replay.
     */
    suspend fun replayPending(context: Context) {
        val cache = RingCache(context)
        val done = mutableListOf<PendingRing>()
        val staleBefore = ServiceLocator.clock().instant().minus(PENDING_MAX_AGE).toEpochMilli()
        for (pending in cache.pending()) {
            if (pending.ringMillis < staleBefore) {
                // Too old to still mean anything (a replay that kept failing): dropped.
                done += pending
                continue
            }
            try {
                onRang(context, pending.alarmId, Instant.ofEpochMilli(pending.ringMillis))
                done += pending
            } catch (e: Exception) {
                Log.e("AlarmActions", "Could not apply the locked ring of alarm ${pending.alarmId}", e)
            }
        }
        cache.removePending(done)
    }
}
