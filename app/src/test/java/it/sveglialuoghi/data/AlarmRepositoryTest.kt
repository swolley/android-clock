package it.sveglialuoghi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.domain.Alarm
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.ProposalKey
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class AlarmRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: AlarmRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = AlarmRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private fun alarm(repeat: Repeat, placeId: Long? = null, id: Long = 0) = Alarm(
        id = id, hour = 7, minute = 30, label = "Work", repeat = repeat, enabled = true,
        placeId = placeId, armedRing = Instant.ofEpochMilli(1_700_000_000_000),
        skippedRing = Instant.ofEpochMilli(1_700_100_000_000), ringtoneUri = "content://x",
        vibrate = true, gradualVolume = false, snoozeMinutes = 5,
    )

    @Test
    fun everyRepeatVariantRoundTrips() = runTest {
        val variants = listOf(
            Repeat.Once, Repeat.Daily, Repeat.Weekdays, Repeat.OnDemand,
            Repeat.Days(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY)),
            Repeat.Days(setOf(DayOfWeek.SUNDAY)),
        )
        for (r in variants) {
            val id = repo.upsert(alarm(r))
            assertEquals(alarm(r, id = id), repo.get(id))
        }
        assertEquals(variants.size, repo.allAlarms().size)
        assertEquals(variants.size, repo.alarms().first().size)
    }

    @Test
    fun nullablesRoundTrip() = runTest {
        val a = alarm(Repeat.Once).copy(armedRing = null, skippedRing = null, ringtoneUri = null)
        val id = repo.upsert(a)
        assertEquals(a.copy(id = id), repo.get(id))
    }

    @Test
    fun upsertExistingUpdatesAndDeleteRemoves() = runTest {
        val id = repo.upsert(alarm(Repeat.Daily))
        assertEquals(id, repo.upsert(alarm(Repeat.Daily, id = id).copy(label = "New")))
        assertEquals("New", repo.get(id)!!.label)
        assertEquals(1, repo.allAlarms().size)
        repo.delete(id)
        assertNull(repo.get(id))
    }

    @Test
    fun updateTransformsInTransactionAndReturnsNullForMissing() = runTest {
        assertNull(repo.update(42) { it.copy(label = "x") })
        val id = repo.upsert(alarm(Repeat.Daily))
        val updated = repo.update(id) { it.copy(label = "Changed", enabled = false) }
        assertEquals(alarm(Repeat.Daily, id = id).copy(label = "Changed", enabled = false), updated)
        assertEquals(updated, repo.get(id))
    }

    @Test
    fun deletingPlaceUnlinksItsAlarms() = runTest {
        val pid = repo.upsertPlace(Place(0, "Office", 45.0, 9.0, 300))
        val other = repo.upsertPlace(Place(0, "Gym", 45.1, 9.1, 200))
        val a = repo.upsert(alarm(Repeat.Daily, placeId = pid))
        val b = repo.upsert(alarm(Repeat.Daily, placeId = other))
        repo.deletePlace(pid)
        assertNull(repo.get(a)!!.placeId)
        assertEquals(other, repo.get(b)!!.placeId)
        assertEquals(listOf("Gym"), repo.allPlaces().map { it.name })
        assertEquals(listOf("Gym"), repo.places().first().map { it.name })
    }

    @Test
    fun deletingPlaceAppliesUnlinkToItsAlarmsOnly() = runTest {
        val pid = repo.upsertPlace(Place(0, "Office", 45.0, 9.0, 300))
        val other = repo.upsertPlace(Place(0, "Gym", 45.1, 9.1, 200))
        val a = repo.upsert(alarm(Repeat.Daily, placeId = pid))
        val b = repo.upsert(alarm(Repeat.Daily, placeId = other))
        repo.deletePlace(pid) { it.copy(enabled = false, label = "Unlinked") }
        assertEquals(alarm(Repeat.Daily, id = a).copy(enabled = false, label = "Unlinked"), repo.get(a))
        assertEquals(alarm(Repeat.Daily, placeId = other, id = b), repo.get(b))
    }

    @Test
    fun proposalsMarkAndPrune() = runTest {
        val old = ProposalKey(1, Instant.ofEpochMilli(1000))
        val new = ProposalKey(2, Instant.ofEpochMilli(9000))
        repo.markProposed(old)
        repo.markProposed(new)
        repo.markProposed(new)
        assertEquals(setOf(old, new), repo.proposedKeys())
        repo.pruneProposals(Instant.ofEpochMilli(5000))
        assertEquals(setOf(new), repo.proposedKeys())
        assertTrue(repo.proposedKeys().contains(new))
    }
}
