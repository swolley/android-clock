package it.sveglialuoghi.clock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.TimerReceiverWakeLock
import it.sveglialuoghi.alarm.RingPlayer
import it.sveglialuoghi.alarm.RingingService
import it.sveglialuoghi.domain.ClockTimer
import it.sveglialuoghi.domain.TimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Rings while there are expired timers, for at most [AUTO_STOP_MS]. Apart from the alarms on
 * purpose: an alarm always wins, so while one rings the timers are silent and stay out of the way,
 * then they ring again.
 */
class TimerRingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val player by lazy { RingPlayer(this) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var sounding = false
    private var observing = false
    private var lastStartId = 0
    private val autoStop = Runnable {
        mutableRinging.value = false
        ServiceLocator.timers(this).showExpired()
        stopSelf(lastStartId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        mutableRinging.value = true
        val timers = ServiceLocator.timers(this)
        val expired = timers.expired()
        // Always: the system requires it after startForegroundService, even to stop at once.
        goForeground(expired, fullScreen = RingingService.current.value == null)
        expired.forEach { TimerNotifications.cancel(this, it.id) }
        TimerNotifications.cancelRingingFallback(this)
        // Another timer ended: the ten minutes start again.
        if (sounding) restartTimeout()
        if (!observing) {
            observing = true
            observe()
        }
        TimerReceiverWakeLock.release()
        // Stopped before this start arrived.
        if (expired.isEmpty()) stopSelf(startId)
        return START_STICKY
    }

    private fun observe() {
        val expired = ServiceLocator.clockStore(this).timers
        scope.launch {
            combine(expired, RingingService.current) { timers, alarm ->
                timers.filter { it.state == TimerState.EXPIRED } to (alarm != null)
            }.distinctUntilChanged().collect { (timers, alarmRinging) ->
                if (timers.isEmpty()) {
                    // A newer start may keep the service alive: it must be silent all the same.
                    silence()
                    stopSelf(lastStartId)
                    return@collect
                }
                goForeground(timers, fullScreen = !alarmRinging)
                if (alarmRinging) silence() else sound()
            }
        }
    }

    private fun sound() {
        if (sounding) return
        sounding = true
        restartTimeout()
        val options = ServiceLocator.clockStore(this).options.value
        player.start(options.timerSound, options.timerGradual, options.timerVibrate)
    }

    private fun silence() {
        sounding = false
        handler.removeCallbacks(autoStop)
        player.stop()
    }

    private fun restartTimeout() {
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sveglialuoghi:timer")
            .apply { acquire(AUTO_STOP_MS + 60_000L) }
    }

    private fun goForeground(expired: List<ClockTimer>, fullScreen: Boolean) {
        try {
            ServiceCompat.startForeground(
                this, TimerNotifications.RINGING_ID, TimerNotifications.ringing(this, expired, fullScreen),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (e: Exception) {
            // Keep ringing even if the system refuses foreground status.
            Log.e("TimerRingingService", "startForeground failed", e)
        }
    }

    override fun onDestroy() {
        mutableRinging.value = false
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        player.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    companion object {
        private const val AUTO_STOP_MS = 10 * 60_000L

        /** True from the start of the service until its sound ends. */
        private val mutableRinging = MutableStateFlow(false)
        val ringing: StateFlow<Boolean> = mutableRinging.asStateFlow()
    }
}
