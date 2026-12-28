package it.sveglialuoghi.ui

import it.sveglialuoghi.ServiceLocator
import java.time.temporal.WeekFields
import android.content.Context
import android.text.format.DateFormat
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Repeat
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private val WEEKDAY_SET = setOf(
    DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
)

fun Context.appLocale(): Locale = resources.configuration.locales[0]

/** Time of day in the phone's 12 or 24 hour format. */
fun formatTime(context: Context, hour: Int, minute: Int): String {
    val formatter = if (DateFormat.is24HourFormat(context)) {
        DateTimeFormatter.ofPattern("HH:mm", context.appLocale())
    } else {
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(context.appLocale())
    }
    return LocalTime.of(hour, minute).format(formatter)
}

fun dayShortName(context: Context, day: DayOfWeek): String {
    val locale = context.appLocale()
    return day.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.titlecase(locale) }
}

/** The seven days from the first day of the week: the one in the options, else the phone's. */
fun weekDays(context: Context): List<DayOfWeek> {
    val chosen = ServiceLocator.clockStore(context).options.value.weekStart
    val first = if (chosen in 1..7) DayOfWeek.of(chosen) else WeekFields.of(context.appLocale()).firstDayOfWeek
    return List(7) { first.plus(it.toLong()) }
}

fun repeatSummary(context: Context, repeat: Repeat): String = when (repeat) {
    Repeat.Once -> context.getString(R.string.repeat_once)
    Repeat.Daily -> context.getString(R.string.repeat_daily)
    Repeat.OnDemand -> context.getString(R.string.repeat_on_demand)
    Repeat.Weekdays -> weekdaysText(context)
    is Repeat.Days -> when {
        repeat.days.size == 7 -> context.getString(R.string.repeat_daily)
        repeat.days == WEEKDAY_SET -> weekdaysText(context)
        else -> weekDays(context).filter { it in repeat.days }.joinToString(", ") { dayShortName(context, it) }
    }
}

private fun weekdaysText(context: Context) = context.getString(
    R.string.repeat_range, dayShortName(context, DayOfWeek.MONDAY), dayShortName(context, DayOfWeek.FRIDAY),
)
