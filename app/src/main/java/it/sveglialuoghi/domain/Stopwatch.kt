package it.sveglialuoghi.domain

const val MAX_LAPS = 99

/** [total] was on the watch at [since]; [since] is set only while it runs. [laps] are the totals at each lap. */
data class Stopwatch(val total: Long = 0, val since: Moment? = null, val laps: List<Long> = emptyList()) {
    val running: Boolean get() = since != null
    val isZero: Boolean get() = !running && total == 0L

    fun elapsed(now: Moment): Long = total + (since?.until(now) ?: 0L)

    fun started(now: Moment): Stopwatch = if (running) this else copy(since = now)

    fun paused(now: Moment): Stopwatch = copy(total = elapsed(now), since = null)

    fun withLap(now: Moment): Stopwatch = if (!running || laps.size >= MAX_LAPS) this else copy(laps = laps + elapsed(now))

    fun rebased(now: Moment): Stopwatch = if (!running) this else copy(total = elapsed(now), since = now)

    /** How long each recorded lap took. */
    fun lapTimes(): List<Long> = laps.mapIndexed { i, end -> end - (laps.getOrNull(i - 1) ?: 0L) }
}

/** Indexes of the fastest and slowest lap; null with fewer than two laps or when all are equal. */
fun lapExtremes(lapTimes: List<Long>): Pair<Int, Int>? {
    if (lapTimes.size < 2) return null
    val min = lapTimes.min()
    val max = lapTimes.max()
    return if (min == max) null else lapTimes.indexOf(min) to lapTimes.indexOf(max)
}
