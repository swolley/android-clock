package it.sveglialuoghi.domain

import java.time.DayOfWeek

sealed interface Repeat {
    object Once : Repeat
    object Daily : Repeat
    object Weekdays : Repeat
    data class Days(val days: Set<DayOfWeek>) : Repeat

    /**
     * Legacy "on request only", read from data stored by older versions. The one-time
     * migration ([it.sveglialuoghi.data.PlaceModelMigration]) turns it into a `Daily` alarm
     * that is off; nothing creates it any more.
     */
    object OnDemand : Repeat
}
