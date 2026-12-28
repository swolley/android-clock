package it.sveglialuoghi.domain

enum class TimerState { RESET, RUNNING, PAUSED, EXPIRED }

const val MINUTE_MILLIS = 60_000L

/** The most the keypad can enter: 99h 99m 99s. */
const val MAX_TIMER_MILLIS = (99L * 3600 + 99 * 60 + 99) * 1000

/**
 * One countdown. [left] is what remained at [since]; [since] is set only while time passes
 * ([TimerState.RUNNING] and [TimerState.EXPIRED]).
 */
data class ClockTimer(
    val id: Long,
    val label: String,
    val length: Long,
    val state: TimerState = TimerState.RESET,
    val left: Long = length,
    val since: Moment? = null,
) {
    /** Milliseconds left at [now]; negative once expired. */
    fun remaining(now: Moment): Long = if (since == null) left else left - since.until(now)

    fun started(now: Moment): ClockTimer = when (state) {
        TimerState.RESET, TimerState.PAUSED -> copy(state = TimerState.RUNNING, since = now)
        else -> this
    }

    fun paused(now: Moment): ClockTimer = if (state != TimerState.RUNNING) this else {
        copy(state = TimerState.PAUSED, left = remaining(now).coerceAtLeast(0L), since = null)
    }

    fun reset(): ClockTimer = copy(state = TimerState.RESET, left = length, since = null)

    /** An expired timer starts again with one minute. */
    fun plusMinute(now: Moment): ClockTimer = when (state) {
        TimerState.RESET -> this
        TimerState.EXPIRED -> copy(state = TimerState.RUNNING, left = MINUTE_MILLIS, since = now)
        else -> copy(left = remaining(now).coerceAtLeast(0L).plus(MINUTE_MILLIS).coerceAtMost(MAX_TIMER_MILLIS), since = since?.let { now })
    }

    /** Expired if its time is over, otherwise unchanged. */
    fun expiredIfDue(now: Moment): ClockTimer =
        if (state == TimerState.RUNNING && remaining(now) <= 0) rebased(now).copy(state = TimerState.EXPIRED) else this

    /** The same countdown counted from [now]: after a boot or a change of the phone's time. */
    fun rebased(now: Moment): ClockTimer = if (since == null) this else copy(left = remaining(now), since = now)
}
