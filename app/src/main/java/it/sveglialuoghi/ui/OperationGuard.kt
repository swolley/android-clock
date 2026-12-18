package it.sveglialuoghi.ui

import java.util.concurrent.atomic.AtomicBoolean

/** Lets one operation run at a time: a second start is refused until [reset]. */
class OperationGuard {
    private val running = AtomicBoolean(false)

    fun tryStart(): Boolean = running.compareAndSet(false, true)
    fun reset() = running.set(false)
}
