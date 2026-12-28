package it.sveglialuoghi.domain

import java.util.Locale
import kotlin.math.abs

/** Countdown text: 1:02:03, 2:03, 0:05. Rounded up, so it shows 0:00 only at the end; -0:03 once expired. */
fun countdownText(millis: Long): String {
    val seconds = Math.floorDiv(millis + 999, 1000L)
    val s = abs(seconds)
    val sign = if (seconds < 0) "-" else ""
    return if (s >= 3600) String.format(Locale.ROOT, "%s%d:%02d:%02d", sign, s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%s%d:%02d", sign, s / 60, s % 60)
}

/** Stopwatch text with hundredths: 00:05.37, 1:02:03.04. */
fun stopwatchText(millis: Long): String {
    val s = millis / 1000
    val c = millis % 1000 / 10
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d.%02d", s / 3600, s / 60 % 60, s % 60, c)
    else String.format(Locale.ROOT, "%02d:%02d.%02d", s / 60, s % 60, c)
}
