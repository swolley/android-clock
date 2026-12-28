package it.sveglialuoghi

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import it.sveglialuoghi.ui.HomeTab
import android.content.Intent
import android.os.Bundle
import android.util.Log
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

    /** The tab to show at start, or when [showListRequests] grows. */
    private var tab by mutableStateOf(HomeTab.ALARM)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerAlarmsAgain()
        closeProposal(intent)
        requestedTab(intent)?.let { tab = it }
        setContent {
            SvegliaTheme { AppNavigation(showListRequests = showListRequests, requestedTab = tab) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val requested = requestedTab(intent)
        if (closeProposal(intent) || requested != null) {
            tab = requested ?: HomeTab.ALARM
            showListRequests++
        }
    }

    private fun requestedTab(intent: Intent?): HomeTab? =
        intent?.getStringExtra(EXTRA_TAB)?.let { name -> HomeTab.entries.firstOrNull { it.name == name } }

    /**
     * A force stop, or a battery manager that kills the app, erases every AlarmManager alarm and
     * sends no broadcast: opening the app registers them all again, snoozes included. This
     * activity is not direct-boot aware, so Room is readable here.
     */
    private fun registerAlarmsAgain() {
        val app = applicationContext
        ServiceLocator.appScope().launch {
            // Each on its own: one that fails must not leave the others unregistered.
            step { AlarmScheduler.rescheduleCachedSnoozes(app, ServiceLocator.clock().millis()) }
            step { ServiceLocator.scheduler(app).rescheduleAll() }
            step { ServiceLocator.timers(app).sync() }
            step { ServiceLocator.stopwatch(app).sync() }
        }
    }

    private suspend fun step(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e("MainActivity", "Could not register everything again", e)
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
        private const val EXTRA_TAB = "tab"

        /** Opens the app on [tab]. */
        fun tabIntent(context: Context, tab: HomeTab): Intent = Intent(context, MainActivity::class.java)
            // An action of its own, so its PendingIntent is never mixed up with another one's.
            .setAction("it.sveglialuoghi.action.TAB_${tab.name}")
            .putExtra(EXTRA_TAB, tab.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
