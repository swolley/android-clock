package it.sveglialuoghi.clock

import android.app.Activity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import it.sveglialuoghi.ServiceLocator
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.alarm.Ringing
import it.sveglialuoghi.alarm.RingingService
import it.sveglialuoghi.ui.HandAngles
import it.sveglialuoghi.ui.handAngles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class ScreensaverTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var env: AlarmTestEnv

    @Before fun setUp() { env = AlarmTestEnv() }
    @After fun tearDown() { RingingService.setCurrentForTest(null); env.close() }

    @Test fun hands() {
        assertEquals(HandAngles(90f, 0f, 0f), handAngles(LocalTime.of(15, 0)))
        assertEquals(HandAngles(15f, 180f, 0f), handAngles(LocalTime.of(0, 30)))
        assertEquals(180f, handAngles(LocalTime.of(9, 10, 30)).second)
    }

    @Test fun theClockMovesAndStaysOnScreen() {
        val places = (0L..200L).map(::screensaverPosition)
        assertTrue(places.toSet().size > 190)
        assertTrue(places.all { (x, y) -> x in -1f..1f && y in -1f..1f })
    }

    @Test fun showsTheTimeInBothStylesAndClosesWhenAnAlarmRings() {
        ActivityScenario.launch(ScreensaverActivity::class.java).use { scenario ->
            compose.waitUntil(5_000) { compose.onAllNodesWithText("10:00", substring = true).fetchSemanticsNodes().isNotEmpty() }
            ServiceLocator.clockStore(env.context).updateOptions { it.copy(screensaverAnalog = true) }
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("10:00", substring = true).fetchSemanticsNodes().isNotEmpty() }
            RingingService.setCurrentForTest(Ringing(1, "Alarm"))
            var closing = false
            compose.waitUntil(5_000) {
                if (scenario.state != Lifecycle.State.DESTROYED) scenario.onActivity { closing = it.isFinishing }
                closing || scenario.state == Lifecycle.State.DESTROYED
            }
        }
    }

    /** As in the system screensaver: a window without a Compose-ready activity. */
    @Test fun composeRunsWithoutAComponentActivity() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val owner = ComposeOwner()
        val activity = controller.get()
        owner.attachTo(activity.window.decorView)
        activity.setContentView(ComposeView(activity).apply { setContent { Screensaver(onRinging = {}) } })
        owner.start()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("10:00", substring = true).fetchSemanticsNodes().isNotEmpty() }
        owner.stop()
        controller.pause().stop().destroy()
    }
}
