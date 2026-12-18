package it.sveglialuoghi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import it.sveglialuoghi.alarm.AlarmScheduler
import it.sveglialuoghi.proposal.cancelProposalNotification
import it.sveglialuoghi.ui.AppNavigation
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** Bumped when an intent asks for the alarm list while the activity is already open. */
    private var showListRequests by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerAlarmsAgain()
        closeProposal(intent)
        setContent {
            SvegliaTheme { AppNavigation(showListRequests = showListRequests) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (closeProposal(intent)) showListRequests++
    }

    /**
     * A force stop, or a battery manager that kills the app, erases every AlarmManager alarm and
     * sends no broadcast: opening the app registers them all again, snoozes included. This
     * activity is not direct-boot aware, so Room is readable here.
     */
    private fun registerAlarmsAgain() {
        val app = applicationContext
        ServiceLocator.appScope().launch {
            AlarmScheduler.rescheduleCachedSnoozes(app, ServiceLocator.clock().millis())
            ServiceLocator.scheduler(app).rescheduleAll()
        }
    }

    /**
     * "Set another" on a proposal opens the list here and closes that proposal's notification.
     * Returns true for such an intent.
     */
    private fun closeProposal(intent: Intent?): Boolean {
        val alarmId = intent?.getLongExtra(EXTRA_CLOSE_PROPOSAL, -1) ?: -1
        if (alarmId < 0) return false
        cancelProposalNotification(this, alarmId)
        return true
    }

    companion object {
        const val EXTRA_CLOSE_PROPOSAL = "close_proposal"
    }
}
