package it.sveglialuoghi.clock

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.data.ClockOptions
import it.sveglialuoghi.data.ClockStore
import it.sveglialuoghi.data.StopControl
import it.sveglialuoghi.data.VolumeButtons
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.Moment
import it.sveglialuoghi.domain.Stopwatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ClockStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val moment = Moment(1, 2, 3)

    @Test fun everythingSurvivesARestart() {
        val timers = listOf(ClockTimer(1, "Pasta", 60_000).started(moment), ClockTimer(2, "", 5_000))
        val watch = Stopwatch(10, moment, listOf(4, 9))
        val options = ClockOptions(0, VolumeButtons.STOP, StopControl.BUTTONS, 30, 7, true, "milan", "content://x", false, true)
        ClockStore(context).apply {
            updateTimers { timers }
            updateStopwatch { watch }
            updateCities { listOf("milan", "Asia/Tokyo") }
            updateOptions { options }
        }
        val again = ClockStore(context)
        assertEquals(timers, again.timers.value)
        assertEquals(watch, again.stopwatch.value)
        assertEquals(listOf("milan", "Asia/Tokyo"), again.cities.value)
        assertEquals(options, again.options.value)
    }

    @Test fun unreadableDataIsEmpty() {
        val prefs = context.createDeviceProtectedStorageContext().getSharedPreferences(ClockStore.FILE_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("timers", "[{\"id\":1}]").putString("stopwatch", "x").putString("options", "{\"weekStart\":\"?\"}").commit()
        val store = ClockStore(context)
        assertTrue(store.timers.value.isEmpty())
        assertEquals(Stopwatch(), store.stopwatch.value)
        assertEquals(ClockOptions(), store.options.value)
    }

    @Test @Config(qualifiers = "it") fun citiesInItalian() {
        val all = Cities.all(context)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertTrue("${all.size}", all.size > 400)
        assertEquals("Milano", Cities.find(context, listOf("gone", "milan")).single().name)
        assertEquals("Pechino", Cities.search(all, "pech").first().name)
        // Accents and case do not matter; a country finds its cities.
        assertEquals("Città del Capo", Cities.search(all, "CITTA DEL CAPO").first().name)
        assertTrue(Cities.search(all, "giappone").any { it.id == "Asia/Tokyo" })
        assertTrue(Cities.search(all, "zzz").isEmpty())
    }

    @Test @Config(qualifiers = "en") fun everyNamedCityIsUsable() {
        val rows = context.resources.getStringArray(it.sveglialuoghi.R.array.city_zones).map { it.substringBefore('|') }
        assertEquals(rows, Cities.find(context, rows).map { it.id })
        assertEquals("Milan", Cities.find(context, listOf("milan")).single().name)
    }

    @Test @Config(qualifiers = "it") fun italianNamesHaveTheSameKeys() {
        val keys = context.resources.getStringArray(it.sveglialuoghi.R.array.city_names).map { it.substringBefore('|') }
        assertEquals(context.resources.getStringArray(it.sveglialuoghi.R.array.city_zones).map { it.substringBefore('|') }, keys)
    }
}
