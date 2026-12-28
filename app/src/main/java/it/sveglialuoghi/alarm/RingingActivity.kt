package it.sveglialuoghi.alarm

import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.data.ClockOptions
import it.sveglialuoghi.data.StopControl
import it.sveglialuoghi.data.VolumeButtons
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.Instant
import java.util.Date

/** Full-screen ringing UI shown over the lock screen. Closes when the ringing stops. */
class RingingActivity : ComponentActivity() {
    private val options by lazy {
        try {
            ServiceLocator.clockStore(this).options.value
        } catch (e: Exception) {
            Log.e("RingingActivity", "Options unreadable; using the defaults", e)
            ClockOptions()
        }
    }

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
        volumeControlStream = AudioManager.STREAM_ALARM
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
                        buttons = options.stopControl == StopControl.BUTTONS,
                        onStop = { press(AlarmReceiver.ACTION_STOP, r.alarmId) },
                        onSnooze = { press(AlarmReceiver.ACTION_SNOOZE, r.alarmId) },
                    )
                }
            }
        }
    }

    /** Reused by the fallback notification of a later alarm: that one's ringing must start too. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_START_SERVICE, false)) {
            mustStartService = true
            serviceSeen = false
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

    /** What a volume button does here; null leaves it to the system, which changes the volume. */
    private fun volumeAction(keyCode: Int): String? {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return null
        return when (options.volumeButtons) {
            VolumeButtons.SNOOZE -> AlarmReceiver.ACTION_SNOOZE
            VolumeButtons.STOP -> AlarmReceiver.ACTION_STOP
            VolumeButtons.VOLUME -> null
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val action = volumeAction(keyCode) ?: return super.onKeyDown(keyCode, event)
        // A button already held when the alarm starts repeats: only a fresh press counts.
        if (event.repeatCount == 0) RingingService.current.value?.let { press(action, it.alarmId) }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        volumeAction(keyCode) != null || super.onKeyUp(keyCode, event)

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
private fun RingingScreen(title: String, buttons: Boolean, onStop: () -> Unit, onSnooze: () -> Unit) {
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
            if (buttons) StopButtons(onSnooze = onSnooze, onStop = onStop) else SlideToAct(onSnooze = onSnooze, onStop = onStop)
        }
    }
}

/** The same two actions as large buttons, far apart so one is not pressed for the other. */
@Composable
private fun StopButtons(onSnooze: () -> Unit, onStop: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
        FilledTonalButton(onClick = onSnooze, modifier = Modifier.fillMaxWidth().height(88.dp)) {
            Text(stringResource(R.string.ringing_snooze), style = MaterialTheme.typography.headlineSmall)
        }
        Button(onClick = onStop, modifier = Modifier.fillMaxWidth().height(88.dp)) {
            Text(stringResource(R.string.ringing_stop), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

/**
 * The classic ringing control: a round handle in the middle of a track. Slide it left to snooze,
 * right to stop; let go early and it springs back. TalkBack gets both as custom actions.
 */
@Composable
private fun SlideToAct(onSnooze: () -> Unit, onStop: () -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    val handleSize = 72.dp
    val handlePx = with(LocalDensity.current) { handleSize.toPx() }
    val maxTravel = ((widthPx - handlePx) / 2f).coerceAtLeast(1f)
    val snoozeLabel = stringResource(R.string.ringing_snooze)
    val stopLabel = stringResource(R.string.ringing_stop)

    fun finish(snooze: Boolean) {
        if (done) return
        done = true
        if (snooze) onSnooze() else onStop()
    }

    // Labels fade as the handle covers them.
    val progress = (abs(offset.value) / maxTravel).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(RoundedCornerShape(44.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(snoozeLabel) { finish(true); true },
                    CustomAccessibilityAction(stopLabel) { finish(false); true },
                )
            },
    ) {
        Text(
            "‹ $snoozeLabel",
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp).alpha(1f - progress),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "$stopLabel ›",
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp).alpha(1f - progress),
            style = MaterialTheme.typography.titleMedium,
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .size(handleSize)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
                .pointerInput(maxTravel) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (abs(offset.value) >= maxTravel * COMPLETE_AT) {
                                    finish(snooze = offset.value < 0)
                                } else {
                                    offset.animateTo(0f)
                                }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, drag ->
                        change.consume()
                        scope.launch { offset.snapTo((offset.value + drag).coerceIn(-maxTravel, maxTravel)) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

private const val COMPLETE_AT = 0.85f
