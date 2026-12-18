package it.sveglialuoghi.domain

import java.time.DayOfWeek

sealed interface Repeat {
    object Once : Repeat
    object Daily : Repeat
    object Weekdays : Repeat
    data class Days(val days: Set<DayOfWeek>) : Repeat
    object OnDemand : Repeat
}
