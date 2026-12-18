package it.sveglialuoghi.alarm

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RingCacheTest {
    private val cache = RingCache(ApplicationProvider.getApplicationContext())

    private fun ring(id: Long, millis: Long) = CachedRing(
        alarmId = id, ringMillis = millis, label = "Lavoro \"presto\"", ringtoneUri = "content://media/1",
        vibrate = true, gradualVolume = false, snoozeMinutes = 7,
    )

    @Test
    fun cache_round_trip() {
        val rings = listOf(ring(1, 1_000L), ring(2, 2_000L).copy(label = "", ringtoneUri = null, vibrate = false, gradualVolume = true))
        cache.write(rings)
        assertEquals(rings, cache.read())
        // A second instance reads the same file.
        assertEquals(rings, RingCache(ApplicationProvider.getApplicationContext()).read())
        assertEquals(rings[1], cache.get(2))
        assertNull(cache.get(3))

        cache.write(rings.take(1))
        assertEquals(rings.take(1), cache.read())
    }

    @Test
    fun snoozes_are_kept_apart_from_regular_rings() {
        cache.write(listOf(ring(1, 1_000L)))
        val snooze = ring(1, 5_000L)
        cache.writeSnooze(snooze)
        cache.write(emptyList()) // rescheduleAll rewriting regular rings keeps snoozes
        assertEquals(listOf(snooze), cache.snoozes())
        assertEquals(snooze, cache.get(1)) // falls back to the snooze entry

        cache.writeSnooze(snooze.copy(ringMillis = 9_000L)) // a new snooze replaces the old one
        assertEquals(listOf(snooze.copy(ringMillis = 9_000L)), cache.snoozes())

        cache.removeSnooze(1, dueBy = 8_000L) // not due yet: kept
        assertEquals(1, cache.snoozes().size)
        cache.removeSnooze(1)
        assertTrue(cache.snoozes().isEmpty())
    }

    @Test
    fun pending_rings_round_trip() {
        val a = PendingRing(1, 1_000L)
        val b = PendingRing(2, 2_000L)
        cache.addPending(a)
        cache.addPending(b)
        cache.addPending(a) // no duplicates
        assertEquals(listOf(a, b), cache.pending())
        cache.removePending(listOf(a))
        assertEquals(listOf(b), cache.pending())
    }

    @Test
    fun corrupt_data_reads_as_empty() {
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .createDeviceProtectedStorageContext()
            .getSharedPreferences(RingCache.FILE_NAME, 0).edit().putString("rings", "not json").commit()
        assertTrue(cache.read().isEmpty())
    }
}
