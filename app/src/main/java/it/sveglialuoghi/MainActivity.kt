package it.sveglialuoghi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import it.sveglialuoghi.proposal.cancelProposalNotification
import it.sveglialuoghi.ui.AppNavigation
import it.sveglialuoghi.ui.theme.SvegliaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        closeProposal(intent)
        setContent {
            SvegliaTheme { AppNavigation() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeProposal(intent)
    }

    /** "Set another" on a proposal opens the list here and closes that proposal's notification. */
    private fun closeProposal(intent: Intent?) {
        val alarmId = intent?.getLongExtra(EXTRA_CLOSE_PROPOSAL, -1) ?: -1
        if (alarmId >= 0) cancelProposalNotification(this, alarmId)
    }

    companion object {
        const val EXTRA_CLOSE_PROPOSAL = "close_proposal"
    }
}
