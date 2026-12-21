package it.sveglialuoghi.ui

import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.nextRing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class AlarmToggleTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val now = ZonedDateTime.of(2026, 12, 18, 10, 0, 0, 0, zone)

    private fun alarm(repeat: Repeat = Repeat.Daily, placeId: Long? = null, enabled: Boolean = true) = Alarm(
        id = 1, hour = 7, minute = 30, label = "", repeat = repeat, enabled = enabled,
        placeId = placeId, armedRing = null, skippedRing = Instant.EPOCH, ringtoneUri = null,
        vibrate = true, gradualVolume = false, snoozeMinutes = 10,
    )

    private fun ring(day: Int) = ZonedDateTime.of(2026, 12, day, 7, 30, 0, 0, zone).toInstant()

    @Test
    fun normalAlarmTogglesEnabledAndClearsSkip() {
        val off = toggleAlarm(alarm(), on = false)
        assertFalse(off.enabled)
        assertNull(off.skippedRing)
        val on = toggleAlarm(off, on = true)
        assertTrue(on.enabled)
        assertNull(on.armedRing)
    }

    @Test
    fun placeAlarmTogglesEnabledLikeAnyAlarm() {
        val on = toggleAlarm(alarm(placeId = 5, enabled = false), on = true)
        assertTrue(on.enabled)
        assertNull(on.armedRing)
        assertNull(on.skippedRing)
        assertFalse(toggleAlarm(on, on = false).enabled)
    }

    @Test
    fun switchIsEnabled() {
        assertTrue(isAlarmOn(alarm()))
        assertTrue(isAlarmOn(alarm(placeId = 5)))
        assertFalse(isAlarmOn(alarm(enabled = false)))
        // An armed ring left by an older version means nothing any more.
        assertFalse(isAlarmOn(alarm(placeId = 5, enabled = false).copy(armedRing = now.plusHours(3).toInstant())))
    }

    @Test
    fun skipNextSkipsOnlyTheNextRing() {
        val skipped = skipNextRing(alarm().copy(skippedRing = null), now)
        assertEquals(ring(19), skipped.skippedRing)
        assertTrue(skipped.enabled)
        assertEquals(ring(20), nextRing(skipped, now)?.toInstant())
    }

    @Test
    fun skipNextWorksForPlaceAlarms() {
        assertEquals(ring(19), skipNextRing(alarm(placeId = 5).copy(skippedRing = null), now).skippedRing)
    }

    @Test
    fun skipNextNotForOnceOrOffAlarms() {
        val once = alarm(Repeat.Once).copy(skippedRing = null)
        assertSame(once, skipNextRing(once, now))
        val off = alarm(enabled = false).copy(skippedRing = null)
        assertSame(off, skipNextRing(off, now))
    }

    @Test
    fun cancelSkipRingsTheSkippedRingAgain() {
        val skipped = skipNextRing(alarm().copy(skippedRing = null), now)
        val cancelled = withoutSkip(skipped)
        assertNull(cancelled.skippedRing)
        assertEquals(ring(19), nextRing(cancelled, now)?.toInstant())
    }

    @Test
    fun editingDisabledNormalAlarmEnablesIt() {
        val original = alarm(Repeat.Once, enabled = false)
        assertTrue(alarmToSave(original, original.copy(hour = 9), proposalsOn = true).enabled)
        assertTrue(alarmToSave(original, original.copy(hour = 9), proposalsOn = false).enabled)
    }

    @Test
    fun editingPlaceAlarmWithProposalsOnKeepsItsSwitch() {
        val off = alarm(placeId = 5, enabled = false)
        assertFalse(alarmToSave(off, off.copy(hour = 9), proposalsOn = true).enabled)
        val on = alarm(placeId = 5)
        assertTrue(alarmToSave(on, on.copy(hour = 9), proposalsOn = true).enabled)
    }

    @Test
    fun editingPlaceAlarmWithProposalsOffEnablesItLikeANormalAlarm() {
        val off = alarm(placeId = 5, enabled = false)
        val saved = alarmToSave(off, off.copy(hour = 9), proposalsOn = false)
        assertTrue(saved.enabled)
        assertEquals(5L, saved.placeId)
    }

    @Test
    fun editingClearsSkipAndArmedRing() {
        val original = alarm().copy(armedRing = now.plusHours(21).toInstant())
        val saved = alarmToSave(original, original.copy(hour = 9), proposalsOn = false)
        assertNull(saved.skippedRing)
        assertNull(saved.armedRing)
    }

    @Test
    fun newAlarmIsEnabled() {
        assertTrue(alarmToSave(null, alarm(enabled = false).copy(id = 0), proposalsOn = true).enabled)
        assertTrue(alarmToSave(null, alarm(enabled = false).copy(id = 0), proposalsOn = false).enabled)
        assertTrue(alarmToSave(null, alarm(placeId = 5, enabled = false).copy(id = 0), proposalsOn = false).enabled)
    }

    @Test
    fun newPlaceAlarmWithProposalsOnStartsOff() {
        // A suggestion turns it on when the phone is at its place.
        assertFalse(alarmToSave(null, alarm(placeId = 5).copy(id = 0), proposalsOn = true).enabled)
    }

    @Test
    fun placeAlarmMovedToNoPlaceBecomesNormalAndOn() {
        val original = alarm(placeId = 5, enabled = false)
        val saved = alarmToSave(original, original.copy(placeId = null), proposalsOn = true)
        assertNull(saved.placeId)
        assertTrue(saved.enabled)
    }

    @Test
    fun unlinkingKeepsTheSwitch() {
        val on = unlinkedFromPlace(alarm(placeId = 5))
        assertNull(on.placeId)
        assertTrue(on.enabled)
        assertFalse(unlinkedFromPlace(alarm(placeId = 5, enabled = false)).enabled)
    }
}
