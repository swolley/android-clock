package it.sveglialuoghi.alarm

import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import android.util.Log
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.domain.Alarm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.ui.AlarmEditScreen
import it.sveglialuoghi.ui.AlarmListViewModel
import it.sveglialuoghi.ui.alarmToSave
import it.sveglialuoghi.ui.formatTime
import it.sveglialuoghi.ui.theme.SvegliaTheme
import kotlinx.coroutines.launch

/**
 * Entry point for other apps and the assistant: [AlarmClock.ACTION_SET_ALARM] saves an alarm
 * (silently with EXTRA_SKIP_UI, otherwise through the prefilled edit screen) and
 * [AlarmClock.ACTION_SHOW_ALARMS] opens the list. No permission is required on purpose.
 */
class SetAlarmActivity : ComponentActivity() {
    private val viewModel: AlarmListViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action != AlarmClock.ACTION_SET_ALARM) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        val requested = parseSetAlarm(intent)
        if (requested == null) {
            // No usable time: let the user build the alarm in the app.
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)) {
            saveSilently(requested)
        } else {
            lifecycleScope.launch {
                val snooze = ServiceLocator.settings(applicationContext).current().defaultSnoozeMinutes
                val initial = requested.copy(snoozeMinutes = snooze)
                setContent {
                    SvegliaTheme {
                        val state by viewModel.state.collectAsState()
                        AlarmEditScreen(
                            initial = initial,
                            places = state?.places.orEmpty(),
                            onSave = { edited ->
                                viewModel.save(null, edited) {
                                    toast(edited.hour, edited.minute)
                                    finish()
                                }
                            },
                            onCancel = { finish() },
                        )
                    }
                }
            }
        }
    }

    /** Runs on the app scope so the alarm is saved even if the activity is destroyed meanwhile. */
    private fun saveSilently(alarm: Alarm) {
        val app = applicationContext
        ServiceLocator.appScope().launch {
            val ok = try {
                val now = ZonedDateTime.now(ServiceLocator.clock())
                val proposalsOn = ServiceLocator.settings(app).current().proposalsOn
                val snooze = ServiceLocator.settings(app).current().defaultSnoozeMinutes
                ServiceLocator.repository(app).upsert(alarmToSave(null, alarm.copy(snoozeMinutes = snooze), now, proposalsOn))
                ServiceLocator.scheduler(app).rescheduleAll()
                true
            } catch (e: Exception) {
                Log.e("SetAlarmActivity", "Could not save the requested alarm", e)
                false
            } finally {
                withContext(Dispatchers.Main) { finish() }
            }
            withContext(Dispatchers.Main) {
                val text = if (ok) app.getString(R.string.alarm_set_toast, formatTime(app, alarm.hour, alarm.minute))
                else app.getString(R.string.alarm_set_failed)
                Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toast(hour: Int, minute: Int) {
        Toast.makeText(
            this, getString(R.string.alarm_set_toast, formatTime(this, hour, minute)), Toast.LENGTH_SHORT,
        ).show()
    }
}
