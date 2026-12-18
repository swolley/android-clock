package it.sveglialuoghi.alarm

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.delay
import java.time.Instant
import java.util.Date

/** Full-screen ringing UI shown over the lock screen. Closes when the ringing stops. */
class RingingActivity : ComponentActivity() {
    /** Started from the fallback notification: this activity must start the ringing service. */
    private var mustStartService = false
    private var serviceSeen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mustStartService = savedInstanceState == null && intent.getBooleanExtra(EXTRA_START_SERVICE, false)
        serviceSeen = !mustStartService
        setContent {
            SvegliaTheme {
                val ringing by RingingService.current.collectAsState()
                LaunchedEffect(ringing, serviceSeen) {
                    if (ringing != null) serviceSeen = true else if (serviceSeen) finish()
                }
                ringing?.let { r ->
                    RingingScreen(
                        title = r.title,
                        onStop = { press(AlarmReceiver.ACTION_STOP, r.alarmId) },
                        onSnooze = { press(AlarmReceiver.ACTION_SNOOZE, r.alarmId) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!mustStartService) return
        mustStartService = false
        // In the foreground now, so the foreground-service start is allowed.
        val alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1)
        try {
            ContextCompat.startForegroundService(this, RingingService.startIntent(this, alarmId))
        } catch (e: Exception) {
            Log.e("RingingActivity", "Could not start ringing for alarm $alarmId", e)
            serviceSeen = true
        }
    }

    /** Buttons go through [AlarmReceiver] so the action outlives this activity. */
    private fun press(action: String, alarmId: Long) {
        sendBroadcast(AlarmReceiver.buttonIntent(this, action, alarmId))
        finish()
    }

    companion object {
        const val EXTRA_START_SERVICE = "start_service"

        /** Opened by [AlarmReceiver]'s fallback notification when the service could not start. */
        fun fallbackIntent(context: Context, alarmId: Long, ringAt: Instant) = intent(context, alarmId)
            .putExtra(AlarmReceiver.EXTRA_RING_AT, ringAt.toEpochMilli())
            .putExtra(EXTRA_START_SERVICE, true)

        fun intent(context: Context, alarmId: Long) = Intent(context, RingingActivity::class.java)
            .putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun RingingScreen(title: String, onStop: () -> Unit, onSnooze: () -> Unit) {
    val context = LocalContext.current
    var time by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            time = DateFormat.getTimeFormat(context).format(Date())
            delay(1_000L)
        }
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(time, fontSize = 72.sp, style = MaterialTheme.typography.displayLarge)
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(64.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = onSnooze, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text(stringResource(R.string.ringing_snooze), fontSize = 20.sp)
                }
                Button(onClick = onStop, modifier = Modifier.weight(1f).height(72.dp)) {
                    Text(stringResource(R.string.ringing_stop), fontSize = 20.sp)
                }
            }
        }
    }
}
