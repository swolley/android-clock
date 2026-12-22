package it.sveglialuoghi.proposal

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * What a tap on a proposal notification opens: the proposal with its three choices, so the
 * notification works without its buttons. "Turn on" with conflicts continues in [ConflictActivity].
 */
class ProposalActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
        val placeId = intent.getLongExtra(EXTRA_PLACE_ID, -1)
        val ringMillis = intent.getLongExtra(EXTRA_RING_AT, -1)
        val title = intent.getStringExtra(EXTRA_TITLE)
        val body = intent.getStringExtra(EXTRA_BODY)
        if (alarmId < 0 || placeId < 0 || ringMillis < 0 || title == null || body == null) {
            finish()
            return
        }
        val app = applicationContext
        val ring = Instant.ofEpochMilli(ringMillis)
        val conflictIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CONFLICT_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CONFLICT_INTENT)
        }
        val other = intent.getParcelableExtraCompat(EXTRA_OTHER_INTENT)

        fun close() {
            cancelProposalNotification(app, alarmId)
            finish()
        }

        setContent {
            SvegliaTheme {
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(title) },
                    text = { Text(body) },
                    confirmButton = {
                        Column(Modifier.fillMaxWidth()) {
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (conflictIntent != null) {
                                        startActivity(conflictIntent)
                                    } else {
                                        ServiceLocator.appScope().launch { ProposalActions.arm(app, alarmId, placeId, ring) }
                                    }
                                    close()
                                },
                            ) { Text(stringResource(R.string.action_arm)) }
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    other?.let { startActivity(it) }
                                    close()
                                },
                            ) { Text(stringResource(R.string.action_other)) }
                            TextButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    ServiceLocator.appScope().launch { ProposalActions.dismiss(app, alarmId, ring) }
                                    close()
                                },
                            ) { Text(stringResource(R.string.action_dismiss)) }
                        }
                    },
                )
            }
        }
    }

    private fun Intent.getParcelableExtraCompat(name: String): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(name, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(name)
        }

    companion object {
        private const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_PLACE_ID = "place_id"
        private const val EXTRA_RING_AT = "ring_at"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_BODY = "body"
        private const val EXTRA_CONFLICT_INTENT = "conflict_intent"
        private const val EXTRA_OTHER_INTENT = "other_intent"

        /** [conflictIntent] is [ConflictActivity]'s intent when "Turn on" has conflicts to ask about. */
        fun intent(
            context: Context,
            alarmId: Long,
            placeId: Long,
            ring: Instant,
            title: String,
            body: String,
            conflictIntent: Intent?,
            otherIntent: Intent,
        ): Intent = Intent(context, ProposalActivity::class.java)
            .setData(proposalUri(alarmId, ring, "details"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_PLACE_ID, placeId)
            .putExtra(EXTRA_RING_AT, ring.toEpochMilli())
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_BODY, body)
            .putExtra(EXTRA_CONFLICT_INTENT, conflictIntent)
            .putExtra(EXTRA_OTHER_INTENT, otherIntent)
    }
}
