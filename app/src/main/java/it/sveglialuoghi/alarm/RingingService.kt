package it.sveglialuoghi.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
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
 * current one. It stops by itself after the time set in the options, [AUTO_STOP_MS] by default.
 */
class RingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val player by lazy { RingPlayer(this) }
    private var startToken = 0
    private val autoStop = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val alarmId = intent?.getLongExtra(AlarmReceiver.EXTRA_ALARM_ID, -1) ?: -1
        if (alarmId < 0) {
            if (mutableCurrent.value == null) stopSelf()
            return START_NOT_STICKY
        }
        val silenceAfter = silenceAfterMillis()
        acquireWakeLock(silenceAfter)
        ReceiverWakeLock.release()
        getSystemService(NotificationManager::class.java).cancel(AlarmReceiver.FALLBACK_NOTIFICATION_ID)
        val token = ++startToken
        val defaultTitle = getString(R.string.alarm_default_name)
        mutableCurrent.value = Ringing(alarmId, defaultTitle)
        goForeground(alarmId, defaultTitle)
        player.stop()
        handler.removeCallbacks(autoStop)
        if (silenceAfter != null) handler.postDelayed(autoStop, silenceAfter)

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
            player.start(ring.ringtoneUri, ring.gradualVolume, ring.vibrate)
        }
        // If the process dies while ringing, the system restarts the service with the same intent.
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.stop()
        scope.cancel()
        mutableCurrent.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        super.onDestroy()
    }

    /** How long this ring may last, from the options; null: until it is stopped. */
    private fun silenceAfterMillis(): Long? = try {
        ServiceLocator.clockStore(this).options.value.silenceAfterMinutes.takeIf { it > 0 }?.times(60_000L)
    } catch (e: Exception) {
        Log.e(TAG, "Options unreadable; default ring length", e)
        AUTO_STOP_MS
    }

    /** A fresh lock per start, so a ring that replaces another gets its full time. */
    private fun acquireWakeLock(silenceAfter: Long?) {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sveglialuoghi:ringing")
            .apply { acquire((silenceAfter ?: UNLIMITED_LOCK_MS) + 60_000L) }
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

    companion object {
        private const val TAG = "RingingService"
        const val CHANNEL_ID = "ringing"
        private const val NOTIFICATION_ID = 1
        private const val AUTO_STOP_MS = 10 * 60_000L
        private const val UNLIMITED_LOCK_MS = 24 * 3_600_000L
        private const val LOAD_TIMEOUT_MS = 3_000L
        private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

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
