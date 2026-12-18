package it.sveglialuoghi.data

import it.sveglialuoghi.domain.Repeat
import java.time.DayOfWeek

private const val DAYS_PREFIX = "DAYS:"

private val DAY_CODES = mapOf(
    DayOfWeek.MONDAY to "MON", DayOfWeek.TUESDAY to "TUE", DayOfWeek.WEDNESDAY to "WED",
    DayOfWeek.THURSDAY to "THU", DayOfWeek.FRIDAY to "FRI", DayOfWeek.SATURDAY to "SAT",
    DayOfWeek.SUNDAY to "SUN",
)

/** `ONCE`, `DAILY`, `WEEKDAYS`, `ON_DEMAND` or `DAYS:MON,WED` (Monday first). */
fun Repeat.asString(): String = when (this) {
    Repeat.Once -> "ONCE"
    Repeat.Daily -> "DAILY"
    Repeat.Weekdays -> "WEEKDAYS"
    Repeat.OnDemand -> "ON_DEMAND"
    is Repeat.Days -> DAYS_PREFIX + DayOfWeek.entries
        .filter { it in days }.joinToString(",") { DAY_CODES.getValue(it) }
}

fun repeatFromString(s: String): Repeat = when {
    s == "ONCE" -> Repeat.Once
    s == "DAILY" -> Repeat.Daily
    s == "WEEKDAYS" -> Repeat.Weekdays
    s == "ON_DEMAND" -> Repeat.OnDemand
    s.startsWith(DAYS_PREFIX) -> {
        val byCode = DAY_CODES.entries.associate { it.value to it.key }
        Repeat.Days(
            s.removePrefix(DAYS_PREFIX).split(",").filter { it.isNotEmpty() }
                .map { byCode[it] ?: error("Unknown day code: $it") }.toSet(),
        )
    }
    else -> error("Unknown repeat: $s")
}
