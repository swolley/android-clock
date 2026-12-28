package it.sveglialuoghi.domain

/**
 * A point in time on both clocks. [elapsed] never jumps but restarts at every boot; [wall] survives
 * a reboot but can be changed by the user or the network. [boot] tells which boot [elapsed] is of.
 */
data class Moment(val elapsed: Long, val wall: Long, val boot: Int) {
    /** Milliseconds from this moment to [now], never negative. */
    fun until(now: Moment): Long =
        (if (boot == now.boot) now.elapsed - elapsed else now.wall - wall).coerceAtLeast(0L)
}
