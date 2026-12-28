package it.sveglialuoghi.clock

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.TimerState
import it.sveglialuoghi.domain.countdownText
import it.sveglialuoghi.ui.rememberMoment
import it.sveglialuoghi.ui.theme.SvegliaTheme

/** The expired timers over the lock screen. Closes when none is left. */
class TimerRingingActivity : ComponentActivity() {
    private var mustStartService = false
    private var rang by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_ALARM
        mustStartService = savedInstanceState == null && intent.getBooleanExtra(EXTRA_START_SERVICE, false)
        val store = ServiceLocator.clockStore(this)
        setContent {
            SvegliaTheme {
                val timers by store.timers.collectAsState()
                val expired = timers.filter { it.state == TimerState.EXPIRED }
                // Also when the ringing ends by itself: this screen keeps the display on.
                val ringing by TimerRingingService.ringing.collectAsState()
                LaunchedEffect(ringing) { if (ringing) rang = true else if (rang) finish() }
                LaunchedEffect(expired.isEmpty()) { if (expired.isEmpty()) finish() }
                ExpiredTimers(
                    expired,
                    onStop = { ServiceLocator.timers(this).stopExpired() },
                    onPlusMinute = { ServiceLocator.timers(this).plusMinute(it) },
                )
            }
        }
    }

    /** Reused by the fallback notification of a later timer: that one's ringing must start too. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_START_SERVICE, false)) {
            mustStartService = true
            rang = false
        }
    }

    override fun onResume() {
        super.onResume()
        if (!mustStartService) return
        mustStartService = false
        // In the foreground now, so the start is allowed.
        try {
            ContextCompat.startForegroundService(this, Intent(this, TimerRingingService::class.java))
        } catch (e: Exception) {
            Log.e("TimerRingingActivity", "Could not start the timer ringing", e)
        }
    }

    companion object {
        private const val EXTRA_START_SERVICE = "start_service"

        fun intent(context: Context, startService: Boolean = false): Intent = Intent(context, TimerRingingActivity::class.java)
            .putExtra(EXTRA_START_SERVICE, startService)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun ExpiredTimers(expired: List<ClockTimer>, onStop: () -> Unit, onPlusMinute: (Long) -> Unit) {
    val now by rememberMoment(everyMillis = 200)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            ) {
                Text(stringResource(R.string.timer_expired), style = MaterialTheme.typography.headlineMedium)
                expired.forEach { timer ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (timer.label.isNotBlank()) {
                            Text(timer.label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                        }
                        Text(countdownText(timer.remaining(now)), fontSize = 64.sp, lineHeight = 72.sp)
                        FilledTonalButton(onClick = { onPlusMinute(timer.id) }) { Text(stringResource(R.string.plus_minute)) }
                    }
                }
            }
            Button(onClick = onStop, modifier = Modifier.fillMaxWidth().height(88.dp)) {
                Text(stringResource(R.string.ringing_stop), style = MaterialTheme.typography.headlineSmall)
            }
        }
    }
}
