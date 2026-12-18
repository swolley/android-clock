package it.sveglialuoghi.ui

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.app.NotificationManagerCompat
import it.sveglialuoghi.R
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What could stop an alarm from ringing right now. */
data class ReliabilityState(
    val notificationsAllowed: Boolean,
    val exactAlarmsAllowed: Boolean,
    val fullScreenAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val alarmVolumeZero: Boolean,
)

/** Messages for the current problems, most important first. */
fun problems(s: ReliabilityState): List<Int> = buildList {
    if (!s.notificationsAllowed) add(R.string.problem_notifications)
    if (!s.exactAlarmsAllowed) add(R.string.problem_exact_alarms)
    if (!s.fullScreenAllowed) add(R.string.problem_full_screen)
    if (!s.batteryUnrestricted) add(R.string.problem_battery)
    if (s.alarmVolumeZero) add(R.string.problem_volume_zero)
}

fun fullScreenAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
        context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

fun batteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

fun readReliability(context: Context) = ReliabilityState(
    notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled(),
    exactAlarmsAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
    fullScreenAllowed = fullScreenAllowed(context),
    batteryUnrestricted = batteryUnrestricted(context),
    alarmVolumeZero = context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0,
)

private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

fun notificationSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

fun exactAlarmsIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri(context))

fun fullScreenIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri(context))

@android.annotation.SuppressLint("BatteryLife")
fun batteryIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri(context))

fun soundSettingsIntent(): Intent = Intent(Settings.ACTION_SOUND_SETTINGS)

/** Opens [intent]; when nothing can handle it, the app's details page in Settings. */
fun startSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        openAppDetails(context)
    } catch (_: SecurityException) {
        openAppDetails(context)
    }
}

private fun openAppDetails(context: Context) = try {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri(context)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
} catch (_: ActivityNotFoundException) {
    Unit
}

/** The fix for [problem]; the exact-alarm and full-screen screens only exist on the API levels that need them. */
fun fixIntent(context: Context, @StringRes problem: Int): Intent = when (problem) {
    R.string.problem_notifications -> notificationSettingsIntent(context)
    R.string.problem_exact_alarms -> exactAlarmsIntent(context)
    R.string.problem_full_screen -> fullScreenIntent(context)
    R.string.problem_battery -> batteryIntent(context)
    else -> soundSettingsIntent()
}

/**
 * Hour and minute of the test alarm: the next whole minute at least 30 seconds away, so it rings
 * about a minute from [now] and never in the middle of saving it.
 */
fun testAlarmTime(now: Instant, zone: ZoneId): Pair<Int, Int> {
    var target = now.truncatedTo(ChronoUnit.MINUTES).let { if (it == now) it else it.plus(1, ChronoUnit.MINUTES) }
    if (java.time.Duration.between(now, target).seconds < 30) target = target.plus(1, ChronoUnit.MINUTES)
    val t = target.atZone(zone)
    return t.hour to t.minute
}
