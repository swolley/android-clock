package it.sveglialuoghi.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.format.DateFormat
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

/** What is ringing now, observed by [RingingActivity] and [AlarmActions.stop]. */
data class Ringing(val alarmId: Long, val title: String)

/** How an alarm rings, from Room or, before the first unlock, from [RingCache]. */
internal data class RingSettings(val label: String, val ringtoneUri: String?, val vibrate: Boolean, val gradualVolume: Boolean) {
    companion object {
        /** When nothing can be read: the default name, sound and vibration. */
        val DEFAULT = RingSettings(label = "", ringtoneUri = null, vibrate = true, gradualVolume = false)
    }
}

/**
 * Foreground service that plays the alarm. One alarm rings at a time: a new ring replaces the
 * current one. It stops by itself after [AUTO_STOP_MS].
 */
class RingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var vibrator: Vibrator? = null
    private var focusRequest: AudioFocusRequest? = null
    private var rampStart = 0L
    private var startToken = 0
    private val autoStop = Runnable { stopSelf() }
    private val ramp = object : Runnable {
        override fun run() {
            val p = player ?: return
            val fraction = ((SystemClock.elapsedRealtime() - rampStart).toFloat() / RAMP_MS).coerceIn(0f, 1f)
            val volume = RAMP_FROM + (1f - RAMP_FROM) * fraction
            p.setVolume(volume, volume)
            if (fraction < 1f) handler.postDelayed(this, 1_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val alarmId = intent?.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1) ?: -1
        if (alarmId < 0) {
            if (mutableCurrent.value == null) stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        ReceiverWakeLock.release()
        getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.FALLBACK_NOTIFICATION_ID)
        val token = ++startToken
        val defaultTitle = getString(R.string.alarm_default_name)
        mutableCurrent.value = Ringing(alarmId, defaultTitle)
        goForeground(alarmId, defaultTitle)
        stopSounds()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)

        scope.launch {
            val ring = withContext(Dispatchers.IO) { loadRing(this@RingingService, alarmId) }
            if (token != startToken) return@launch // A newer start replaced this one.
            if (ring == null) {
                Log.w(TAG, "Alarm $alarmId no longer exists; not ringing")
                stopSelf()
                return@launch
            }
            val title = ring.label.ifBlank { defaultTitle }
            mutableCurrent.value = Ringing(alarmId, title)
            goForeground(alarmId, title)
            stopSounds()
            startSound(ring.ringtoneUri, gradual = ring.gradualVolume)
            if (ring.vibrate) startVibration()
        }
        // If the process dies while ringing, the system restarts the service with the same intent.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopSounds()
        scope.cancel()
        mutableCurrent.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    /** A fresh lock per start, so a ring that replaces another gets its full 10 minutes. */
    private fun acquireWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sveglialuoghi:ringing")
            .apply { acquire(AUTO_STOP_MS + 60_000L) }
    }

    private fun goForeground(alarmId: Long, title: String) {
        ensureChannel(this)
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(alarmId, title),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (e: Exception) {
            // Keep ringing even if the system refuses foreground status.
            Log.e(TAG, "startForeground failed", e)
        }
    }

    private fun buildNotification(alarmId: Long, title: String): Notification {
        val fullScreen = PendingIntent.getActivity(
            this, alarmId.toInt(), RingingActivity.intent(this, alarmId), PI_FLAGS,
        )
        fun button(action: String) = PendingIntent.getBroadcast(
            this, alarmId.toInt(), AlarmReceiver.buttonIntent(this, action, alarmId), PI_FLAGS,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(DateFormat.getTimeFormat(this).format(Date()))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .addAction(0, getString(R.string.ringing_snooze), button(AlarmReceiver.ACTION_SNOOZE))
            .addAction(0, getString(R.string.ringing_stop), button(AlarmReceiver.ACTION_STOP))
            .build()
    }

    private fun startSound(ringtone: String?, gradual: Boolean) {
        requestFocus()
        val candidates = listOfNotNull(
            ringtone?.let(Uri::parse),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in candidates) {
            player = tryPlay(uri, if (gradual) RAMP_FROM else 1f) ?: continue
            if (gradual) {
                rampStart = SystemClock.elapsedRealtime()
                handler.post(ramp)
            }
            return
        }
        playFallbackTone()
    }

    private fun tryPlay(uri: Uri, volume: Float): MediaPlayer? {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(ALARM_AUDIO)
            p.setDataSource(this, uri)
            p.isLooping = true
            p.setVolume(volume, volume)
            p.setOnErrorListener { _, what, extra ->
                Log.e(TAG, "Playback error $what/$extra; falling back to a tone")
                handler.removeCallbacks(ramp)
                player?.release()
                player = null
                playFallbackTone()
                true
            }
            p.prepare()
            p.start()
            p
        } catch (e: Exception) {
            Log.w(TAG, "Cannot play $uri", e)
            p.release()
            null
        }
    }

    /** Last resort so the alarm is never silent: a repeating tone on the alarm stream. */
    private fun playFallbackTone() {
        if (tone != null) return
        try {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
                .apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) }
        } catch (e: Exception) {
            Log.e(TAG, "Fallback tone failed", e)
        }
    }

    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(ALARM_AUDIO)
            .build()
        getSystemService(AudioManager::class.java).requestAudioFocus(request)
        focusRequest = request
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        val effect = VibrationEffect.createWaveform(VIBRATION_PATTERN, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, ALARM_AUDIO)
        }
        vibrator = v
    }

    private fun stopSounds() {
        handler.removeCallbacks(ramp)
        player?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        player = null
        tone?.release()
        tone = null
        vibrator?.cancel()
        vibrator = null
        focusRequest?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    companion object {
        private const val TAG = "RingingService"
        const val CHANNEL_ID = "ringing"
        private const val NOTIFICATION_ID = 1
        private const val AUTO_STOP_MS = 10 * 60_000L
        private const val RAMP_MS = 60_000L
        private const val RAMP_FROM = 0.1f
        private const val LOAD_TIMEOUT_MS = 3_000L
        private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        private val VIBRATION_PATTERN = longArrayOf(0, 800, 600)
        private val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        private val mutableCurrent = MutableStateFlow<Ringing?>(null)
        val current: StateFlow<Ringing?> = mutableCurrent.asStateFlow()

        /**
         * The ringing settings of [alarmId], or null if the alarm was deleted. Before the first
         * unlock Room and DataStore are never touched: the settings come from [RingCache]. If
         * nothing can be read, the defaults: the alarm rings anyway. A cached snooze that is due
         * has now rung and is removed from the cache.
         */
        @VisibleForTesting
        internal suspend fun loadRing(context: Context, alarmId: Long): RingSettings? {
            val cache = try {
                RingCache(context)
            } catch (e: Exception) {
                Log.e(TAG, "Ring cache unavailable", e)
                null
            }
            val unlocked = try {
                context.isUserUnlocked()
            } catch (e: Exception) {
                false
            }
            if (unlocked) {
                when (val fromRoom = readRoom(context, alarmId)) {
                    is FromRoom.Found -> return fromRoom.settings.also { removeDueSnooze(cache, alarmId) }
                    FromRoom.Deleted -> return null.also { removeDueSnooze(cache, alarmId) }
                    FromRoom.Unknown -> Unit // Fall back to the cache.
                }
            }
            val cached = try {
                cache?.get(alarmId)
            } catch (e: Exception) {
                Log.e(TAG, "Could not read cached alarm $alarmId", e)
                null
            }
            removeDueSnooze(cache, alarmId)
            return cached?.let { RingSettings(it.label, it.ringtoneUri, it.vibrate, it.gradualVolume) } ?: RingSettings.DEFAULT
        }

        private sealed interface FromRoom {
            data class Found(val settings: RingSettings) : FromRoom
            object Deleted : FromRoom
            object Unknown : FromRoom
        }

        private suspend fun readRoom(context: Context, alarmId: Long): FromRoom = try {
            withTimeoutOrNull(LOAD_TIMEOUT_MS) {
                ServiceLocator.repository(context).get(alarmId)
                    ?.let { FromRoom.Found(RingSettings(it.label, it.ringtoneUri, it.vibrate, it.gradualVolume)) }
                    ?: FromRoom.Deleted
            } ?: FromRoom.Unknown
        } catch (e: Exception) {
            Log.e(TAG, "Could not read alarm $alarmId", e)
            FromRoom.Unknown
        }

        private fun removeDueSnooze(cache: RingCache?, alarmId: Long) {
            try {
                cache?.removeSnooze(alarmId, dueBy = ServiceLocator.clock().millis())
            } catch (e: Exception) {
                Log.e(TAG, "Could not update the ring cache", e)
            }
        }

        @VisibleForTesting
        fun setCurrentForTest(ringing: Ringing?) {
            mutableCurrent.value = ringing
        }

        fun startIntent(context: Context, alarmId: Long) =
            Intent(context, RingingService::class.java).putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)

        /** Creates the ringing channel; safe to call repeatedly. The service plays the sound itself. */
        fun ensureChannel(context: Context) {
            val channel = NotificationChannel(
                CHANNEL_ID, context.getString(R.string.channel_alarms), NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}
