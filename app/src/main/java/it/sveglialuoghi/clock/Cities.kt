package it.sveglialuoghi.clock

import android.content.Context
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import it.sveglialuoghi.R
import it.sveglialuoghi.ui.appLocale
import java.text.Collator
import java.text.Normalizer
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** [id] is what gets saved: a time zone id, or a key of the city_zones resource. */
data class City(val id: String, val name: String, val country: String, val zone: ZoneId)

/**
 * The cities of the world clock, all on the phone: one per time zone, named by Android in the
 * app's language, plus the large cities of res/values/cities.xml. Building the list takes a
 * moment: call it off the main thread.
 */
object Cities {
    private val COMBINING = Regex("\\p{M}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

    @Volatile private var cached: Pair<Locale, List<City>>? = null

    fun all(context: Context): List<City> {
        val locale = context.appLocale()
        cached?.let { (l, cities) -> if (l == locale) return cities }
        val collator = Collator.getInstance(locale)
        return (zoneCities(locale) + namedCities(context, locale))
            .sortedWith { a, b -> collator.compare(a.name, b.name) }
            .also { cached = locale to it }
    }

    private fun zoneCities(locale: Locale): List<City> {
        // VVV: the exemplar city of the time zone.
        val format = SimpleDateFormat("VVV", locale)
        val now = Date()
        return TimeZone.getAvailableIDs().filter { id ->
            // One id per place: no aliases, and no zones without a country such as Etc/GMT+5.
            TimeZone.getCanonicalID(id) == id && runCatching { TimeZone.getRegion(id) }.getOrNull() !in listOf(null, "001")
        }.mapNotNull { id ->
            runCatching {
                format.timeZone = TimeZone.getTimeZone(id)
                City(id, format.format(now), country(TimeZone.getRegion(id), locale), ZoneId.of(id))
            }.getOrNull()
        }
    }

    private fun namedCities(context: Context, locale: Locale): List<City> {
        val names = context.resources.getStringArray(R.array.city_names).associate { it.substringBefore('|') to it.substringAfter('|') }
        return context.resources.getStringArray(R.array.city_zones).mapNotNull { row ->
            val (key, zone, region) = row.split('|')
            runCatching { City(key, names.getValue(key), country(region, locale), ZoneId.of(zone)) }.getOrNull()
        }
    }

    private fun country(region: String, locale: Locale) = Locale("", region).getDisplayCountry(locale)

    /** The saved cities in their order; ids no longer known are left out. */
    fun find(context: Context, ids: List<String>): List<City> {
        val byId = all(context).associateBy { it.id }
        return ids.mapNotNull(byId::get)
    }

    /** Cities whose name or country has a word starting with [query], ignoring case and accents; names first. */
    fun search(cities: List<City>, query: String): List<City> {
        val q = normalize(query)
        if (q.isEmpty()) return cities
        fun matches(text: String) = (" " + normalize(text)).contains(" $q")
        val (byName, rest) = cities.partition { matches(it.name) }
        return byName + rest.filter { matches(it.country) }
    }

    private fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(COMBINING, "").lowercase(Locale.ROOT)
            .replace(SEPARATORS, " ").trim()
}
