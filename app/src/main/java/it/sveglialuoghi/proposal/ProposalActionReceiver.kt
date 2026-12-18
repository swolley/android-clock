package it.sveglialuoghi.proposal

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** The "Skip today" and conflict-free "Set" buttons of a proposal notification. Not exported. */
class ProposalActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        // At once, so the notification goes away even if the work below is slow or fails.
        intent.getLongExtra(EXTRA_ALARM_ID, -1).takeIf { it >= 0 }?.let { cancelProposalNotification(context, it) }
        val pending = goAsync()
        ServiceLocator.appScope().launch {
            try {
                // A broadcast may run for about 10 seconds after goAsync. A database update that
                // has started still gets its reschedule: ProposalActions runs both uncancellably.
                withTimeoutOrNull(WORK_TIMEOUT_MILLIS) { handle(context.applicationContext, intent) }
                    ?: Log.w(TAG, "Proposal action ${intent.action} timed out")
            } catch (e: Exception) {
                Log.e(TAG, "Proposal action ${intent.action} failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_ARM = "it.sveglialuoghi.action.PROPOSAL_ARM"
        const val ACTION_DISMISS = "it.sveglialuoghi.action.PROPOSAL_DISMISS"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_RING_AT = "ring_at"
        const val EXTRA_PLACE_ID = "place_id"
        private const val TAG = "ProposalActionReceiver"
        private const val WORK_TIMEOUT_MILLIS = 8_000L
        private val ACTIONS = setOf(ACTION_ARM, ACTION_DISMISS)

        fun intent(context: Context, action: String, alarmId: Long, placeId: Long, ring: Instant): Intent =
            Intent(context, ProposalActionReceiver::class.java)
                .setAction(action)
                .setData(proposalUri(alarmId, ring, action))
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_PLACE_ID, placeId)
                .putExtra(EXTRA_RING_AT, ring.toEpochMilli())

        /** Removes the notification in every case, stale or not, then applies the action. */
        @VisibleForTesting
        suspend fun handle(context: Context, intent: Intent) {
            val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1)
            if (alarmId < 0) return
            cancelProposalNotification(context, alarmId)
            val ring = Instant.ofEpochMilli(intent.getLongExtra(EXTRA_RING_AT, 0L))
            when (intent.action) {
                ACTION_ARM -> if (!ProposalActions.arm(context, alarmId, intent.getLongExtra(EXTRA_PLACE_ID, -1), ring)) Log.i(TAG, "Stale proposal for alarm $alarmId ignored")
                ACTION_DISMISS -> ProposalActions.dismiss(context, alarmId, ring)
            }
        }
    }
}
