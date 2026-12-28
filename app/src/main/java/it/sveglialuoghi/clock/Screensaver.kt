package it.sveglialuoghi.clock

import android.app.AlarmManager
import android.content.Context
import android.os.Bundle
import android.service.dreams.DreamService
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.RingingService
import it.sveglialuoghi.ui.AnalogClock
import it.sveglialuoghi.ui.clockText
import it.sveglialuoghi.ui.dateText
import it.sveglialuoghi.ui.dayShortName
import it.sveglialuoghi.ui.formatTime
import it.sveglialuoghi.ui.rememberMoment
import it.sveglialuoghi.ui.theme.SvegliaTheme
import java.time.Instant
import kotlin.random.Random

/** The system screensaver: a touch, an alarm or a timer ends it. */
class ScreensaverService : DreamService() {
    private var owner: ComposeOwner? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = !ServiceLocator.clockStore(this).options.value.screensaverNight
        val owner = ComposeOwner().also { this.owner = it }
        val view = ComposeView(this)
        owner.attachTo(window.decorView)
        view.setContent { SvegliaTheme { Screensaver(onRinging = { finish() }) } }
        setContentView(view)
        owner.start()
    }

    override fun onDetachedFromWindow() {
        owner?.stop()
        owner = null
        super.onDetachedFromWindow()
    }
}

/** What Compose needs from an activity, for a window that has none. */
internal class ComposeOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun attachTo(root: View) {
        savedState.performRestore(null)
        root.setViewTreeLifecycleOwner(this)
        root.setViewTreeSavedStateRegistryOwner(this)
    }

    fun start() { registry.currentState = Lifecycle.State.RESUMED }

    fun stop() { registry.currentState = Lifecycle.State.DESTROYED }
}

/** The same screen opened from the settings; a touch closes it. */
class ScreensaverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (ServiceLocator.clockStore(this).options.value.screensaverNight) {
            window.attributes = window.attributes.apply { screenBrightness = NIGHT_BRIGHTNESS }
        }
        setContent {
            SvegliaTheme {
                Box(
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = stringResource(R.string.back), onClick = ::finish,
                    ),
                ) { Screensaver(onRinging = ::finish) }
            }
        }
    }

    private companion object {
        const val NIGHT_BRIGHTNESS = 0.02f
    }
}

/** Where the clock stands in a given minute, from -1 to 1 on both axes: it moves so it never marks the screen. */
internal fun screensaverPosition(minute: Long): Pair<Float, Float> {
    val random = Random(minute)
    return random.nextFloat() * 2 - 1 to random.nextFloat() * 2 - 1
}

@Composable
internal fun Screensaver(onRinging: () -> Unit) {
    val context = LocalContext.current
    val options by ServiceLocator.clockStore(context).options.collectAsState()
    val alarm by RingingService.current.collectAsState()
    val timer by TimerRingingService.ringing.collectAsState()
    val ringing = alarm != null || timer
    LaunchedEffect(ringing) { if (ringing) onRinging() }

    val moment by rememberMoment(everyMillis = 1_000)
    val now = Instant.ofEpochMilli(moment.wall).atZone(ServiceLocator.clock().zone)
    val minute = moment.wall / 60_000
    val (x, y) = remember(minute) { screensaverPosition(minute) }
    val nextAlarm = remember(minute) { nextAlarmText(context) }
    val color = if (options.screensaverNight) Color(0xFF6B6B6B) else Color(0xFFE0E0E0)
    Box(Modifier.fillMaxSize().background(Color.Black).padding(24.dp)) {
        Column(Modifier.align(BiasAlignment(x, y)), horizontalAlignment = Alignment.CenterHorizontally) {
            if (options.screensaverAnalog) {
                // No second hand: a still picture in a dark room.
                AnalogClock(now, seconds = false, Modifier.padding(bottom = 16.dp).size(220.dp), color = color, accent = color)
            } else {
                Text(clockText(context, now, seconds = false), color = color, fontSize = 80.sp, lineHeight = 88.sp, maxLines = 1)
            }
            Text(dateText(context, now), color = color, style = MaterialTheme.typography.titleMedium)
            nextAlarm?.let { Text(it, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

/** The phone's next alarm, snoozes included, from whichever app set it. */
private fun nextAlarmText(context: Context): String? {
    val at = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: return null
    val time = Instant.ofEpochMilli(at).atZone(ServiceLocator.clock().zone)
    return context.getString(R.string.next_alarm, dayShortName(context, time.dayOfWeek), formatTime(context, time.hour, time.minute))
}
