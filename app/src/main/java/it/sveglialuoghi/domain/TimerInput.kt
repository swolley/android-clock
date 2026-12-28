package it.sveglialuoghi.domain

/** Keypad entry: up to six digits read as hhmmss, filled from the right. */
@JvmInline
value class TimerInput(val digits: String = "") {
    val hours: Int get() = padded.substring(0, 2).toInt()
    val minutes: Int get() = padded.substring(2, 4).toInt()
    val seconds: Int get() = padded.substring(4, 6).toInt()
    val millis: Long get() = (hours * 3600L + minutes * 60L + seconds) * 1000L

    private val padded: String get() = digits.padStart(6, '0')

    /** Leading zeros and digits past the sixth are ignored. */
    fun plus(key: String): TimerInput = key.fold(this) { acc, c ->
        if (acc.digits.length >= 6 || (acc.digits.isEmpty() && c == '0')) acc else TimerInput(acc.digits + c)
    }

    fun backspace(): TimerInput = TimerInput(digits.dropLast(1))
}
