package it.sveglialuoghi.ui

import it.sveglialuoghi.R
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ReliabilityTest {
    private val ok = ReliabilityState(
        notificationsAllowed = true, exactAlarmsAllowed = true, fullScreenAllowed = true,
        batteryUnrestricted = true, alarmVolumeZero = false,
    )

    @Test fun allGoodIsEmpty() = assertEquals(emptyList<Int>(), problems(ok))

    @Test fun notifications() =
        assertEquals(listOf(R.string.problem_notifications), problems(ok.copy(notificationsAllowed = false)))

    @Test fun exact() =
        assertEquals(listOf(R.string.problem_exact_alarms), problems(ok.copy(exactAlarmsAllowed = false)))

    @Test fun fullScreen() =
        assertEquals(listOf(R.string.problem_full_screen), problems(ok.copy(fullScreenAllowed = false)))

    @Test fun battery() =
        assertEquals(listOf(R.string.problem_battery), problems(ok.copy(batteryUnrestricted = false)))

    @Test fun volume() =
        assertEquals(listOf(R.string.problem_volume_zero), problems(ok.copy(alarmVolumeZero = true)))

    @Test fun priorityOrder() {
        val all = ReliabilityState(false, false, false, false, true)
        assertEquals(
            listOf(
                R.string.problem_notifications, R.string.problem_exact_alarms, R.string.problem_full_screen,
                R.string.problem_battery, R.string.problem_volume_zero,
            ),
            problems(all),
        )
        assertEquals(
            listOf(R.string.problem_exact_alarms, R.string.problem_volume_zero),
            problems(ok.copy(exactAlarmsAllowed = false, alarmVolumeZero = true)),
        )
    }

    @Test fun testAlarmIsOneMinuteAheadWithWholeMinutes() {
        val zone = ZoneId.of("Europe/Rome")
        fun at(h: Int, m: Int, s: Int) = ZonedDateTime.of(2026, 12, 18, h, m, s, 0, zone).toInstant()
        // 10:00:10 -> 10:01 would be 50 s away: fine.
        assertEquals(10 to 1, testAlarmTime(at(10, 0, 10), zone))
        // 10:00:45 -> 10:01 is 15 s away (< 30): use 10:02.
        assertEquals(10 to 2, testAlarmTime(at(10, 0, 45), zone))
        // Exactly on the minute: 10:01.
        assertEquals(10 to 1, testAlarmTime(at(10, 0, 0), zone))
        // Crosses midnight (00:00 would be 20 s away).
        assertEquals(0 to 1, testAlarmTime(at(23, 59, 40), zone))
    }
}
