package it.sveglialuoghi.ui

import android.content.Intent
import android.provider.AlarmClock
import androidx.annotation.StringRes
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.R
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.alarm.SetAlarmActivity
import it.sveglialuoghi.data.StopControl
import it.sveglialuoghi.domain.TimerState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeTabsTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var env: AlarmTestEnv
    private val store get() = ServiceLocator.clockStore(env.context)

    @Before fun setUp() { env = AlarmTestEnv() }
    @After fun tearDown() { env.close() }

    private fun text(@StringRes id: Int) = env.context.getString(id)
    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun openTab(tab: HomeTab) { waitFor(text(tab.title)); compose.onAllNodesWithText(text(tab.title)).onLast().performClick() }

    @Test fun timerFromTheKeypad() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab(HomeTab.TIMER)
            waitFor("5")
            compose.onNodeWithText("5").performClick()
            compose.onNodeWithText("00").performClick()
            compose.onNodeWithText(text(R.string.start)).performScrollTo().performClick()
            compose.waitUntil(5_000) { store.timers.value.isNotEmpty() }
            assertEquals(300_000L, store.timers.value.single().length)
            waitFor(text(R.string.pause))
            compose.onNodeWithText(text(R.string.pause)).performClick()
            compose.waitUntil(5_000) { store.timers.value.single().state == TimerState.PAUSED }
            compose.onNodeWithContentDescription(text(R.string.timer_delete)).performClick()
            compose.waitUntil(5_000) { store.timers.value.isEmpty() }
        }
    }

    @Test fun stopwatchStartsLapsAndStops() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab(HomeTab.STOPWATCH)
            waitFor(text(R.string.start))
            compose.onNodeWithText(text(R.string.start)).performClick()
            waitFor(text(R.string.lap))
            compose.onNodeWithText(text(R.string.lap)).performClick()
            compose.waitUntil(5_000) { store.stopwatch.value.laps.size == 1 }
            compose.onNodeWithText(text(R.string.pause)).performClick()
            waitFor(text(R.string.reset))
            compose.onNodeWithText(text(R.string.reset)).performClick()
            compose.waitUntil(5_000) { store.stopwatch.value.isZero }
        }
    }

    @Test fun addsACityFromTheSearch() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab(HomeTab.CLOCK)
            compose.waitForIdle()
            compose.onNodeWithContentDescription(text(R.string.add_city)).performClick()
            waitFor(text(R.string.search_city))
            compose.onNode(hasSetTextAction()).performTextInput("tok")
            waitFor("Tokyo")
            compose.onNodeWithText("Tokyo").performClick()
            compose.waitUntil(5_000) { store.cities.value == listOf("Asia/Tokyo") }
            waitFor("Tokyo")
        }
    }

    @Test fun settingsChangeAnOption() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab(HomeTab.STOPWATCH)
            compose.waitForIdle()
            compose.onNodeWithContentDescription(text(R.string.menu_more)).performClick()
            compose.onNodeWithText(text(R.string.menu_settings)).performClick()
            waitFor(text(R.string.settings_stop_control))
            compose.onNodeWithText(text(R.string.settings_stop_control)).performScrollTo().performClick()
            compose.onNodeWithText(text(R.string.stop_control_buttons)).performClick()
            compose.waitUntil(5_000) { store.options.value.stopControl == StopControl.BUTTONS }
        }
    }

    @Test fun assistantStartsATimerWithoutTheApp() {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).setClass(env.context, SetAlarmActivity::class.java)
            .putExtra(AlarmClock.EXTRA_LENGTH, 600).putExtra(AlarmClock.EXTRA_MESSAGE, "Pasta").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        ActivityScenario.launch<SetAlarmActivity>(intent).use { }
        val timer = store.timers.value.single()
        assertEquals("Pasta", timer.label)
        assertEquals(600_000L, timer.length)
        assertTrue(timer.state == TimerState.RUNNING)
    }
}
