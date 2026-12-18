package it.sveglialuoghi.ui

import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Repeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun normalAlarmTogglesEnabledAndClearsSkip() {
        val off = toggleAlarm(alarm(), on = false, now = now, proposalsOn = false)
        assertFalse(off.enabled)
        assertNull(off.skippedRing)
        val on = toggleAlarm(off, on = true, now = now, proposalsOn = false)
        assertTrue(on.enabled)
        assertNull(on.armedRing)
    }

    @Test
    fun placeAlarmWithProposalsOffActsNormal() {
        val off = toggleAlarm(alarm(placeId = 5), on = false, now = now, proposalsOn = false)
        assertFalse(off.enabled)
        assertNull(off.armedRing)
    }

    @Test
    fun placeAlarmWithProposalsOnArmsNextRingAndLeavesEnabled() {
        val next = ZonedDateTime.of(2026, 12, 19, 7, 30, 0, 0, zone).toInstant()
        val on = toggleAlarm(alarm(placeId = 5), on = true, now = now, proposalsOn = true)
        assertEquals(next, on.armedRing)
        assertTrue(on.enabled)
        assertNull(on.skippedRing)
        val off = toggleAlarm(on, on = false, now = now, proposalsOn = true)
        assertNull(off.armedRing)
        assertTrue(off.enabled)
    }

    @Test
    fun onDemandArmsNextHourMinute() {
        val later = now.withHour(6).withMinute(0)
        val on = toggleAlarm(alarm(Repeat.OnDemand), on = true, now = later, proposalsOn = false)
        assertEquals(ZonedDateTime.of(2026, 12, 18, 7, 30, 0, 0, zone).toInstant(), on.armedRing)
        val afterTime = toggleAlarm(alarm(Repeat.OnDemand), on = true, now = now, proposalsOn = false)
        assertEquals(ZonedDateTime.of(2026, 12, 19, 7, 30, 0, 0, zone).toInstant(), afterTime.armedRing)
    }

    @Test
    fun isOnReflectsArmedOrEnabled() {
        assertTrue(isAlarmOn(alarm(), now, proposalsOn = false))
        assertFalse(isAlarmOn(alarm(enabled = false), now, proposalsOn = false))
        val place = alarm(placeId = 5)
        assertFalse(isAlarmOn(place, now, proposalsOn = true))
        assertTrue(isAlarmOn(place.copy(armedRing = now.plusHours(3).toInstant()), now, proposalsOn = true))
        assertFalse(isAlarmOn(place.copy(armedRing = now.minusHours(3).toInstant()), now, proposalsOn = true))
    }

    @Test
    fun switchingOffNormalAlarmAlsoClearsPendingArmedRing() {
        val pending = alarm().copy(armedRing = now.plusHours(2).toInstant())
        val off = toggleAlarm(pending, on = false, now = now, proposalsOn = false)
        assertFalse(off.enabled)
        assertNull(off.armedRing)
    }

    @Test
    fun normalAlarmWithFutureArmedRingIsOn() {
        val a = alarm(enabled = false).copy(armedRing = now.plusHours(2).toInstant())
        assertTrue(isAlarmOn(a, now, proposalsOn = false))
        assertFalse(isAlarmOn(a.copy(armedRing = now.minusHours(1).toInstant()), now, proposalsOn = false))
    }

    @Test
    fun editingArmedOnDemandTimeKeepsItArmedAtNewTime() {
        val original = alarm(Repeat.OnDemand).copy(armedRing = now.plusHours(21).toInstant())
        val edited = original.copy(hour = 9, minute = 0)
        val saved = alarmToSave(original, edited, now, proposalsOn = false)
        assertEquals(ZonedDateTime.of(2026, 12, 19, 9, 0, 0, 0, zone).toInstant(), saved.armedRing)
        assertNull(saved.skippedRing)
    }

    @Test
    fun editingOnDemandWithPastArmedRingDoesNotRearmIt() {
        // The armed ring has already rung (or passed): editing must not arm it again.
        val original = alarm(Repeat.OnDemand).copy(armedRing = now.minusHours(3).toInstant())
        assertNull(alarmToSave(original, original.copy(hour = 9), now, proposalsOn = false).armedRing)
    }

    @Test
    fun editingUnarmedOnDemandStaysUnarmed() {
        val original = alarm(Repeat.OnDemand)
        assertNull(alarmToSave(original, original.copy(hour = 9), now, proposalsOn = false).armedRing)
    }

    @Test
    fun editingDisabledOnceAlarmEnablesIt() {
        val original = alarm(Repeat.Once, enabled = false)
        val saved = alarmToSave(original, original.copy(hour = 9), now, proposalsOn = false)
        assertTrue(saved.enabled)
    }

    @Test
    fun newAlarmIsEnabledAndUnarmed() {
        val saved = alarmToSave(null, alarm(enabled = false).copy(id = 0), now, proposalsOn = false)
        assertTrue(saved.enabled)
        assertNull(saved.armedRing)
    }

    @Test
    fun placeAlarmMovedToNoPlaceBecomesNormalAndClearsArmedRing() {
        val original = alarm(placeId = 5, enabled = false).copy(armedRing = now.plusHours(21).toInstant())
        val saved = alarmToSave(original, original.copy(placeId = null), now, proposalsOn = true)
        assertNull(saved.armedRing)
        assertTrue(saved.enabled) // its switch was on
    }

    @Test
    fun placeAlarmWithSwitchOffMovedToNoPlaceStaysOff() {
        val original = alarm(placeId = 5, enabled = false)
        val saved = alarmToSave(original, original.copy(placeId = null), now, proposalsOn = true)
        assertNull(saved.armedRing)
        assertFalse(saved.enabled)
    }

    @Test
    fun unlinkingUnarmedPlaceAlarmWithProposalsOnKeepsItOff() {
        // Its switch showed the armed ring (none), not `enabled`: it must not start ringing on its days.
        val unlinked = unlinkedFromPlace(alarm(placeId = 5), now, proposalsOn = true)
        assertNull(unlinked.placeId)
        assertFalse(unlinked.enabled)
        assertFalse(isAlarmOn(unlinked, now, proposalsOn = false))
    }

    @Test
    fun unlinkingArmedPlaceAlarmWithProposalsOnKeepsItOn() {
        val armed = alarm(placeId = 5).copy(armedRing = now.plusHours(21).toInstant())
        val unlinked = unlinkedFromPlace(armed, now, proposalsOn = true)
        assertNull(unlinked.placeId)
        assertTrue(unlinked.enabled)
        assertNull(unlinked.armedRing)
    }

    @Test
    fun unlinkingPlaceAlarmWithProposalsOffKeepsEnabled() {
        assertTrue(unlinkedFromPlace(alarm(placeId = 5), now, proposalsOn = false).enabled)
        assertFalse(unlinkedFromPlace(alarm(placeId = 5, enabled = false), now, proposalsOn = false).enabled)
    }

    @Test
    fun unlinkingOnDemandPlaceAlarmKeepsItsArmedRing() {
        val armed = alarm(Repeat.OnDemand, placeId = 5).copy(armedRing = now.plusHours(21).toInstant())
        assertEquals(armed.copy(placeId = null), unlinkedFromPlace(armed, now, proposalsOn = true))
    }
}
