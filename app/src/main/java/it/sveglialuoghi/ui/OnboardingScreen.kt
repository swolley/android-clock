package it.sveglialuoghi.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import it.sveglialuoghi.R

private const val STEPS = 4

/** First-run guide: four skippable steps; [onFinished] after the last. */
@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // A permanent denial shows no dialog: send the user to the notification settings instead.
        if (!granted) startSettings(context, notificationSettingsIntent(context))
        tick++
    }

    // Reading [tick] makes the status re-evaluate after returning from a settings screen.
    val granted = tick.let {
        when (step) {
            0 -> NotificationManagerCompat.from(context).areNotificationsEnabled()
            1 -> fullScreenAllowed(context)
            2 -> batteryUnrestricted(context)
            else -> false
        }
    }
    val content = stepContent(step)
    val last = step == STEPS - 1

    Scaffold { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.onboarding_step, step + 1, STEPS), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(content.title), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(content.text), style = MaterialTheme.typography.bodyLarge)
            if (granted && content.ok != null) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(content.ok), color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(24.dp))
            if (!last && !granted) {
                Button(
                    onClick = { requestStep(context, step) { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.onboarding_allow)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (last) {
                    Button(onClick = onFinished) { Text(stringResource(R.string.onboarding_done)) }
                } else if (granted) {
                    Button(onClick = { step++ }) { Text(stringResource(R.string.onboarding_next)) }
                } else {
                    TextButton(onClick = { step++ }) { Text(stringResource(R.string.onboarding_skip)) }
                }
            }
        }
    }
}

private class StepContent(@StringRes val title: Int, @StringRes val text: Int, @StringRes val ok: Int?)

private fun stepContent(step: Int) = when (step) {
    0 -> StepContent(R.string.onboarding_notifications_title, R.string.onboarding_notifications_text, R.string.onboarding_notifications_ok)
    1 -> StepContent(R.string.onboarding_fullscreen_title, R.string.onboarding_fullscreen_text, R.string.onboarding_fullscreen_ok)
    2 -> StepContent(R.string.onboarding_battery_title, R.string.onboarding_battery_text, R.string.onboarding_battery_ok)
    else -> StepContent(R.string.onboarding_replace_title, R.string.onboarding_replace_text, null)
}

private fun requestStep(context: Context, step: Int, askNotifications: () -> Unit) {
    when (step) {
        0 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications()
        else startSettings(context, notificationSettingsIntent(context))
        1 -> startSettings(context, fullScreenIntent(context))
        2 -> startSettings(context, batteryIntent(context))
    }
}
