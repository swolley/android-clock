package it.sveglialuoghi.proposal

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.R
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.domain.displayName
import it.sveglialuoghi.domain.isQuietHours
import it.sveglialuoghi.ui.appLocale
import it.sveglialuoghi.ui.formatTime
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Shows a proposal to the user. */
interface ProposalNotifier {
    fun show(p: Proposal)
}

/** Placeholder that shows nothing; kept for tests that do not care about notifications. */
object NoOpProposalNotifier : ProposalNotifier {
    override fun show(p: Proposal) = Unit
}

const val PROPOSALS_CHANNEL = "proposte_v2"
private const val OLD_PROPOSALS_CHANNEL = "proposte"
const val PROPOSALS_SILENT_CHANNEL = "proposte_silenziose"

/** Tag of every proposal notification, so alarm-id notification ids never clash with the app's others. */
private const val NOTIFICATION_TAG = "proposta"

/** Creates (or renames, after a language change) the two proposal channels. Touches no storage. */
fun ensureProposalChannels(context: Context) {
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    // The first channel was only default importance and could not be changed afterwards.
    nm.deleteNotificationChannel(OLD_PROPOSALS_CHANNEL)
    nm.createNotificationChannel(
        NotificationChannel(PROPOSALS_CHANNEL, context.getString(R.string.channel_proposals), NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 250, 150, 250)
        },
    )
    nm.createNotificationChannel(
        NotificationChannel(
            PROPOSALS_SILENT_CHANNEL, context.getString(R.string.channel_proposals_silent), NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setSound(null, null)
            enableVibration(false)
        },
    )
}

/** Stable Int notification id for an alarm id (equal to it while it fits in an Int). */
fun proposalNotificationId(alarmId: Long): Int = (alarmId xor (alarmId ushr 32)).toInt()

fun cancelProposalNotification(context: Context, alarmId: Long) {
    context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_TAG, proposalNotificationId(alarmId))
}

/** "today" or "tomorrow" for [ring] seen from [now] in [now]'s zone, or null for any other date. */
@StringRes
fun dayWordRes(ring: ZonedDateTime, now: ZonedDateTime): Int? {
    val date = ring.withZoneSameInstant(now.zone).toLocalDate()
    val today = now.toLocalDate()
    return when (date) {
        today -> R.string.today
        today.plusDays(1) -> R.string.tomorrow
        else -> null
    }
}

/**
 * The body of a proposal: where the user is and when the alarm rings ("today", "tomorrow", or
 * weekday and date), and for a repeating alarm that it keeps ringing on its days.
 */
fun proposalText(context: Context, placeName: String, repeat: Repeat, ring: ZonedDateTime, now: ZonedDateTime): String {
    val locale = context.appLocale()
    val day = dayWordRes(ring, now)?.let { context.getString(it) } ?: run {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")
        context.getString(R.string.proposal_on_date, ring.format(DateTimeFormatter.ofPattern(pattern, locale)))
    }
    val res = if (repeat == Repeat.Once) R.string.proposal_text_once else R.string.proposal_text_repeat
    return context.getString(res, placeName, day)
}

/**
 * Data URI that makes each PendingIntent of a proposal distinct per (alarm, ring, action):
 * PendingIntents compare action, data and component, never extras.
 */
internal fun proposalUri(alarmId: Long, ring: Instant, action: String): Uri =
    "sveglialuoghi://proposal/$alarmId/${ring.toEpochMilli()}/$action".toUri()

/**
 * Posts one notification per proposal, on [PROPOSALS_SILENT_CHANNEL] during quiet hours. It
 * removes itself when the ring time comes.
 */
class AndroidProposalNotifier(context: Context, private val clock: Clock) : ProposalNotifier {
    private val context = context.applicationContext

    override fun show(p: Proposal) {
        val now = ZonedDateTime.now(clock)
        val ring = p.ring.withZoneSameInstant(now.zone)
        val untilRing = Duration.between(now, ring)
        if (untilRing.isNegative || untilRing.isZero) return
        ensureProposalChannels(context)

        val c = context
        val name = p.alarm.displayName(c.getString(R.string.alarm_default_name))
        val time = formatTime(c, ring.hour, ring.minute)
        val text = proposalText(c, p.place.name, p.alarm.repeat, ring, now)
        val conflictLines = p.conflicts.map { conflictLine(it, now) }
        val bigText = (listOf(text) + conflictLines).joinToString("\n")

        val alarmId = p.alarm.id
        val placeId = p.place.id
        val ringInstant = ring.toInstant()
        val requestCode = proposalNotificationId(alarmId)
        val dismiss = PendingIntent.getBroadcast(
            c, requestCode, ProposalActionReceiver.intent(c, ProposalActionReceiver.ACTION_DISMISS, alarmId, placeId, ringInstant), FLAGS,
        )
        val arm = if (p.conflicts.isEmpty()) {
            PendingIntent.getBroadcast(
                c, requestCode, ProposalActionReceiver.intent(c, ProposalActionReceiver.ACTION_ARM, alarmId, placeId, ringInstant), FLAGS,
            )
        } else {
            // Android 12+ forbids starting an activity from a notification's broadcast: go straight to it.
            PendingIntent.getActivity(c, requestCode, ConflictActivity.intent(c, alarmId, placeId, ringInstant, p.conflicts), FLAGS)
        }
        val other = PendingIntent.getActivity(c, requestCode, otherIntent(c, alarmId, ringInstant), FLAGS)
        val conflictIntent = if (p.conflicts.isEmpty()) null else ConflictActivity.intent(c, alarmId, placeId, ringInstant, p.conflicts)
        val title = c.getString(R.string.proposal_title, name, time)
        val open = PendingIntent.getActivity(
            c, requestCode,
            ProposalActivity.intent(c, alarmId, placeId, ringInstant, title, bigText, conflictIntent, otherIntent(c, alarmId, ringInstant)),
            FLAGS,
        )

        val notification = NotificationCompat.Builder(c, if (isQuietHours(now.toLocalTime())) PROPOSALS_SILENT_CHANNEL else PROPOSALS_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(untilRing.toMillis())
            .setContentIntent(open)
            .addAction(0, c.getString(R.string.action_dismiss), dismiss)
            .addAction(0, c.getString(R.string.action_arm), arm)
            .addAction(0, c.getString(R.string.action_other), other)
            .build()
        try {
            c.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_TAG, requestCode, notification)
        } catch (e: SecurityException) {
            // Notification permission revoked: the proposal is lost, the next check will not repeat it.
            Log.w(TAG, "Cannot post proposal for alarm $alarmId", e)
        }
    }

    private fun conflictLine(conflict: Conflict, now: ZonedDateTime): String {
        val c = context
        return when (conflict) {
            is Conflict.OwnAlarm -> {
                val t = conflict.ring.withZoneSameInstant(now.zone)
                c.getString(R.string.conflict_own, conflict.alarm.displayName(c.getString(R.string.alarm_default_name)), formatTime(c, t.hour, t.minute))
            }
            is Conflict.SystemClock -> {
                val t = conflict.ring.withZoneSameInstant(now.zone)
                c.getString(R.string.conflict_system, formatTime(c, t.hour, t.minute))
            }
        }
    }

    companion object {
        private const val TAG = "ProposalNotifier"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        /**
         * "Set another": the app on the alarm list (an open MainActivity is reused and goes back
         * to the list); the proposal is closed.
         */
        @VisibleForTesting
        fun otherIntent(context: Context, alarmId: Long, ring: Instant): Intent =
            Intent(context, MainActivity::class.java)
                .setData(proposalUri(alarmId, ring, "other"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_CLOSE_PROPOSAL, alarmId)
                .putExtra(ProposalActionReceiver.EXTRA_RING_AT, ring.toEpochMilli())
    }
}
