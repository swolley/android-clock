package it.sveglialuoghi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClockTimerTest {
    private val start = Moment(elapsed = 1_000_000, wall = 50_000_000, boot = 3)
    private fun after(ms: Long) = Moment(start.elapsed + ms, start.wall + ms, start.boot)
    private val running = ClockTimer(1, "", 120_000).started(start)

    @Test fun countsDownPausesAndResumes() {
        assertEquals(90_000, running.remaining(after(30_000)))
        val paused = running.paused(after(30_000))
        assertEquals(90_000, paused.remaining(after(80_000)))
        assertEquals(80_000, paused.started(after(80_000)).remaining(after(90_000)))
    }

    @Test fun expiresOnlyWhenDueAndThenGoesNegative() {
        assertEquals(TimerState.RUNNING, running.expiredIfDue(after(119_999)).state)
        val expired = running.expiredIfDue(after(120_000))
        assertEquals(TimerState.EXPIRED, expired.state)
        assertEquals(-5_000, expired.remaining(after(125_000)))
        assertEquals(120_000, expired.reset().remaining(after(125_000)))
    }

    @Test fun plusMinuteInEachState() {
        assertEquals(150_000, running.plusMinute(after(30_000)).remaining(after(30_000)))
        val paused = running.paused(after(30_000)).plusMinute(after(40_000))
        assertEquals(TimerState.PAUSED, paused.state)
        assertEquals(150_000, paused.remaining(after(99_000)))
        val again = running.expiredIfDue(after(130_000)).plusMinute(after(130_000))
        assertEquals(TimerState.RUNNING, again.state)
        assertEquals(60_000, again.remaining(after(130_000)))
        assertEquals(120_000, running.reset().plusMinute(start).left)
    }

    @Test fun changingThePhoneTimeDoesNotMoveTheEnd() {
        val changed = Moment(start.elapsed + 30_000, start.wall + 7_200_000, start.boot)
        assertEquals(90_000, running.remaining(changed))
        assertEquals(90_000, running.rebased(changed).remaining(changed))
    }

    @Test fun afterARebootTheWallClockCounts() {
        val rebooted = Moment(elapsed = 5_000, wall = start.wall + 60_000, boot = 4)
        assertEquals(60_000, running.remaining(rebooted))
        val rebased = running.rebased(rebooted)
        // Then a time change in the new boot changes nothing.
        assertEquals(50_000, rebased.remaining(Moment(15_000, 1, 4)))
    }

    @Test fun keypad() {
        assertEquals("", TimerInput().plus("00").digits)
        val input = TimerInput().plus("1").plus("3").plus("0").plus("00")
        assertEquals(1, input.hours); assertEquals(30, input.minutes); assertEquals(0, input.seconds)
        assertEquals(5_400_000, input.millis)
        assertEquals("1300", input.backspace().digits)
        assertEquals(90_000, TimerInput("90").millis)
        assertEquals(MAX_TIMER_MILLIS, TimerInput("999999").plus("9").millis)
    }

    @Test fun texts() {
        assertEquals("0:05", countdownText(5_000))
        assertEquals("0:01", countdownText(1))
        assertEquals("0:00", countdownText(0))
        assertEquals("-0:03", countdownText(-3_200))
        assertEquals("1:02:03", countdownText(3_723_000))
        assertEquals("00:05.37", stopwatchText(5_379))
        assertEquals("1:02:03.04", stopwatchText(3_723_045))
    }

    @Test fun stopwatchLapsAndReboot() {
        var w = Stopwatch().started(start).withLap(after(10_000)).withLap(after(15_000)).withLap(after(35_000))
        assertEquals(listOf(10_000L, 5_000L, 20_000L), w.lapTimes())
        assertEquals(1 to 2, lapExtremes(w.lapTimes()))
        assertNull(lapExtremes(listOf(5L)))
        assertNull(lapExtremes(listOf(5L, 5L)))
        w = w.paused(after(40_000))
        assertEquals(40_000, w.elapsed(after(90_000)))
        assertEquals(w, w.withLap(after(95_000)))
        val rebooted = Moment(1_000, start.wall + 100_000, 4)
        assertEquals(50_000, w.started(after(90_000)).rebased(rebooted).elapsed(rebooted))
    }
}
