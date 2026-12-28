package it.sveglialuoghi.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log
import it.sveglialuoghi.data.ClockStore
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.MAX_TIMER_MILLIS
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.TimerState

/**
 * Every change to the timers goes through here, so the saved state, the system alarm that ends
 * each timer and its notification always agree. Reads only [ClockStore]: works before the first unlock.
 */
class TimerController(
    private val context: Context,
    private val store: ClockStore,
    private val now: () -> Moment,
) {
    /** Creates a timer of [length] milliseconds and starts it. */
    fun create(length: Long, label: String = ""): Long = synchronized(LOCK) {
        val id = (store.timers.value.maxOfOrNull { it.id } ?: 0L) + 1
        store.updateTimers { it + ClockTimer(id, label.trim(), length.coerceIn(1_000L, MAX_TIMER_MILLIS)) }
        start(id)
        id
    }

    /** Starts or resumes. */
    fun start(id: Long) = change(id) { it.started(now()) }
    fun pause(id: Long) = change(id) { it.paused(now()) }
    fun reset(id: Long) = change(id) { it.reset() }
    fun plusMinute(id: Long) = change(id) { it.plusMinute(now()) }
    fun rename(id: Long, label: String) = change(id) { it.copy(label = label.trim()) }

    fun delete(id: Long) = synchronized(LOCK) {
        store.updateTimers { all -> all.filter { it.id != id } }
        cancelAlarm(id)
        TimerNotifications.cancel(context, id)
    }

    /** Stop on the ringing notification and screen: every expired timer goes back to its length. */
    fun stopExpired() = synchronized(LOCK) { expired().forEach { reset(it.id) } }

    fun expired(): List<ClockTimer> = store.timers.value.filter { it.state == TimerState.EXPIRED }

    /**
     * The system alarm of [id] fired. True if the timer is over and must ring; a timer paused or
     * lengthened at the last moment does not.
     */
    fun onAlarm(id: Long): Boolean = synchronized(LOCK) {
        val before = store.timers.value.firstOrNull { it.id == id } ?: return false
        if (before.state != TimerState.RUNNING) return false
        change(id) { it.expiredIfDue(now()) }
        store.timers.value.any { it.id == id && it.state == TimerState.EXPIRED }
    }

    /**
     * Counts every timer from now and registers its alarm and notification again: after a boot, an
     * update, a force stop or a change of the phone's time. A timer that ended more than
     * [MISSED_AFTER_MILLIS] ago with the phone off is only shown as expired; any other overdue one rings now.
     */
    fun sync() = synchronized(LOCK) {
        val moment = now()
        for (timer in store.timers.value) {
            if (timer.since == null) {
                if (timer.state == TimerState.PAUSED) TimerNotifications.show(context, timer, moment)
                continue
            }
            val wasOff = timer.since.boot != moment.boot
            val missed = wasOff && timer.state == TimerState.RUNNING && timer.remaining(moment) < -MISSED_AFTER_MILLIS
            change(timer.id) { t -> t.rebased(moment).let { if (missed) it.expiredIfDue(moment) else it } }
        }
    }

    /** The ringing stopped by itself: the expired timers stay visible. */
    fun showExpired() = synchronized(LOCK) { expired().forEach { TimerNotifications.show(context, it, now()) } }

    private fun change(id: Long, change: (ClockTimer) -> ClockTimer) = synchronized(LOCK) {
        store.updateTimers { all -> all.map { if (it.id == id) change(it) else it } }
        val timer = store.timers.value.firstOrNull { it.id == id } ?: return@synchronized
        if (timer.state == TimerState.RUNNING) setAlarm(timer) else cancelAlarm(id)
        TimerNotifications.show(context, timer, now())
    }

    private fun setAlarm(timer: ClockTimer) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val since = timer.since ?: return
        // The monotonic clock: changing the phone's time does not move the end.
        val at = since.elapsed + timer.left
        val operation = TimerReceiver.pendingIntent(context, TimerReceiver.ACTION_EXPIRE, timer.id)
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, operation)
                return
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Exact alarm refused for timer ${timer.id}", e)
        }
        // Late rather than never; the timer tab shows the red banner for the missing permission.
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, operation)
    }

    private fun cancelAlarm(id: Long) {
        val operation: PendingIntent = TimerReceiver.pendingIntent(context, TimerReceiver.ACTION_EXPIRE, id)
        context.getSystemService(AlarmManager::class.java).cancel(operation)
    }

    companion object {
        private const val TAG = "TimerController"
        const val MISSED_AFTER_MILLIS = 60_000L
        private val LOCK = Any()
    }
}
