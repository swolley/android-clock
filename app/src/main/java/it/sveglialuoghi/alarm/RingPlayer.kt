package it.sveglialuoghi.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Sound and vibration of a ringing alarm or timer, on the alarm stream. It never stays silent: if
 * [start]'s ringtone cannot play it tries the default sounds, then a plain tone.
 */
class RingPlayer(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var vibrator: Vibrator? = null
    private var focusRequest: AudioFocusRequest? = null
    private var rampStart = 0L
    private val ramp = object : Runnable {
        override fun run() {
            val p = player ?: return
            val fraction = ((SystemClock.elapsedRealtime() - rampStart).toFloat() / RAMP_MS).coerceIn(0f, 1f)
            val volume = RAMP_FROM + (1f - RAMP_FROM) * fraction
            p.setVolume(volume, volume)
            if (fraction < 1f) handler.postDelayed(this, 1_000L)
        }
    }

    /** Replaces whatever plays now. */
    fun start(ringtone: String?, gradual: Boolean, vibrate: Boolean) {
        stop()
        startSound(ringtone, gradual)
        if (vibrate) startVibration()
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
            p.setDataSource(context, uri)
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
        context.getSystemService(AudioManager::class.java).requestAudioFocus(request)
        focusRequest = request
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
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

    /** Safe to call when nothing plays. */
    fun stop() {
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
        focusRequest?.let { context.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private companion object {
        const val TAG = "RingPlayer"
        const val RAMP_MS = 60_000L
        const val RAMP_FROM = 0.1f
        val VIBRATION_PATTERN = longArrayOf(0, 800, 600)
        val ALARM_AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }
}
