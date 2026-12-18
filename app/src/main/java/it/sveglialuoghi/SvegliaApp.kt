package it.sveglialuoghi

import android.app.Application
import it.sveglialuoghi.proposal.ensureProposalChannels

/**
 * Creates the notification channels at start. Parts of the app are direct-boot aware, so this
 * runs even before the first unlock: it must not touch Room, DataStore or credential-protected
 * preferences.
 */
class SvegliaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ensureProposalChannels(this)
    }
}
