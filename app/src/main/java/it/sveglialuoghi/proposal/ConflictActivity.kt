package it.sveglialuoghi.proposal

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.displayName
import it.sveglialuoghi.ui.formatTime
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * "Turn on" on a proposal that has conflicts. Switches the proposed alarm on first, then asks
 * about each conflicting alarm in turn, then closes. A stale proposal (an alarm already on
 * included) changes nothing and asks nothing.
 */
class ConflictActivity : ComponentActivity() {
    private sealed interface Question {
        val text: String

        data class Own(val conflict: Conflict.OwnAlarm, override val text: String) : Question
        data class System(val creatorPackage: String?, override val text: String) : Question
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
        val ringMillis = intent.getLongExtra(EXTRA_RING_AT, -1)
        val placeId = intent.getLongExtra(EXTRA_PLACE_ID, -1)
        if (alarmId < 0 || ringMillis < 0 || placeId < 0) {
            finish()
            return
        }
        val app = applicationContext
        val ring = Instant.ofEpochMilli(ringMillis)
        cancelProposalNotification(app, alarmId)
        // In the app scope: switching on must finish even if the dialog is closed at once. Idempotent,
        // so running it again after a rotation is harmless.
        val armed = ServiceLocator.appScope().async { ProposalActions.arm(app, alarmId, placeId, ring) }

        setContent {
            SvegliaTheme {
                var questions by remember { mutableStateOf<List<Question>?>(null) }
                var index by rememberSaveable { mutableIntStateOf(0) }
                LaunchedEffect(Unit) {
                    val ok = try {
                        armed.await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Turning on alarm $alarmId failed", e)
                        false
                    }
                    questions = if (ok) loadQuestions(app) else emptyList()
                }
                val list = questions ?: return@SvegliaTheme
                val q = list.getOrNull(index)
                if (q == null) {
                    LaunchedEffect(Unit) { finish() }
                    return@SvegliaTheme
                }
                val next: () -> Unit = { index++ }
                AlertDialog(
                    onDismissRequest = next,
                    text = { Text(q.text) },
                    confirmButton = {
                        when (q) {
                            is Question.Own -> TextButton(onClick = {
                                ServiceLocator.appScope().launch { ProposalActions.disableOther(app, q.conflict) }
                                next()
                            }) { Text(stringResource(R.string.conflict_disable)) }
                            is Question.System -> TextButton(onClick = {
                                openClock(this@ConflictActivity, q.creatorPackage)
                                next()
                            }) { Text(stringResource(R.string.conflict_open_clock)) }
                        }
                    },
                    dismissButton = { TextButton(onClick = next) { Text(stringResource(R.string.conflict_keep)) } },
                )
            }
        }
    }

    /** One question per conflict still present; own alarms deleted meanwhile are skipped. */
    private suspend fun loadQuestions(context: Context): List<Question> {
        val repo = ServiceLocator.repository(context)
        val zone = ServiceLocator.clock().zone
        val ownIds = intent.getLongArrayExtra(EXTRA_OWN_IDS) ?: LongArray(0)
        val ownRings = intent.getLongArrayExtra(EXTRA_OWN_RINGS) ?: LongArray(0)
        val result = mutableListOf<Question>()
        for (i in ownIds.indices) {
            val alarm = repo.get(ownIds[i]) ?: continue
            val at = Instant.ofEpochMilli(ownRings.getOrNull(i) ?: continue).atZone(zone)
            val name = alarm.displayName(context.getString(R.string.alarm_default_name))
            result += Question.Own(
                Conflict.OwnAlarm(alarm, at),
                getString(R.string.conflict_question_own, name, formatTime(this, at.hour, at.minute)),
            )
        }
        val systemRing = intent.getLongExtra(EXTRA_SYSTEM_RING, -1)
        if (systemRing >= 0) {
            val at = Instant.ofEpochMilli(systemRing).atZone(zone)
            result += Question.System(
                intent.getStringExtra(EXTRA_SYSTEM_CREATOR),
                getString(R.string.conflict_question_system, formatTime(this, at.hour, at.minute)),
            )
        }
        return result
    }

    companion object {
        private const val TAG = "ConflictActivity"
        private const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_RING_AT = "ring_at"
        private const val EXTRA_PLACE_ID = "place_id"
        private const val EXTRA_OWN_IDS = "own_ids"
        private const val EXTRA_OWN_RINGS = "own_rings"
        private const val EXTRA_SYSTEM_RING = "system_ring"
        private const val EXTRA_SYSTEM_CREATOR = "system_creator"

        fun intent(context: Context, alarmId: Long, placeId: Long, ring: Instant, conflicts: List<Conflict>): Intent {
            val own = conflicts.filterIsInstance<Conflict.OwnAlarm>()
            val system = conflicts.filterIsInstance<Conflict.SystemClock>().firstOrNull()
            return Intent(context, ConflictActivity::class.java)
                .setData(proposalUri(alarmId, ring, "conflict"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_RING_AT, ring.toEpochMilli())
                .putExtra(EXTRA_PLACE_ID, placeId)
                .putExtra(EXTRA_OWN_IDS, own.map { it.alarm.id }.toLongArray())
                .putExtra(EXTRA_OWN_RINGS, own.map { it.ring.toInstant().toEpochMilli() }.toLongArray())
                .putExtra(EXTRA_SYSTEM_RING, system?.ring?.toInstant()?.toEpochMilli() ?: -1L)
                .putExtra(EXTRA_SYSTEM_CREATOR, system?.creatorPackage)
        }

        /**
         * Opens the app that set the system alarm, or else a clock app other than this one
         * through a chooser. Shows a message if there is none.
         */
        fun openClock(context: Context, creatorPackage: String?) {
            val pm = context.packageManager
            val launch = creatorPackage?.takeIf { it != context.packageName }?.let { pm.getLaunchIntentForPackage(it) }
            val target = launch ?: run {
                val show = Intent(AlarmClock.ACTION_SHOW_ALARMS)
                val handlers = pm.queryIntentActivities(show, 0)
                val ours = handlers.filter { it.activityInfo.packageName == context.packageName }
                    .map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
                if (handlers.size > ours.size) {
                    Intent.createChooser(show, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ours.toTypedArray())
                } else {
                    null
                }
            }
            try {
                if (target != null) {
                    context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                }
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No clock app to open", e)
            }
            Toast.makeText(context, R.string.no_clock_app, Toast.LENGTH_LONG).show()
        }
    }
}
