package it.sveglialuoghi.ui

import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import it.sveglialuoghi.MainActivity
import it.sveglialuoghi.R
import it.sveglialuoghi.alarm.RingCache
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.alarm.SetAlarmActivity
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Repeat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlarmListSmokeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var env: AlarmTestEnv

    @Before fun setUp() { env = AlarmTestEnv() }
    @After fun tearDown() { env.close() }

    @Test
    fun listShowsStoredAlarmTime() {
        runBlocking { env.repo.upsert(env.alarm(7, 30, Repeat.Daily)) }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("7:30", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun openingTheAppRegistersAlarmsAgain() {
        // As after a force stop: the alarm is stored but nothing is registered or cached.
        runBlocking { env.repo.upsert(env.alarm(7, 30, Repeat.Daily)) }
        assertEquals(0, RingCache(env.context).read().size)
        ActivityScenario.launch(MainActivity::class.java).use {
            val deadline = System.currentTimeMillis() + 10_000
            while (RingCache(env.context).read().isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
        }
        assertTrue(RingCache(env.context).read().isNotEmpty())
    }

    @Test
    fun proposalsSwitchDisabledWithHintWhenThereAreNoPlaces() {
        val hint = env.context.getString(R.string.proposals_hint_no_places)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) { compose.onAllNodesWithText(hint).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(isToggleable()).assertIsNotEnabled()
        }
    }

    @Test
    fun proposalsSwitchEnabledWithoutHintOnceAPlaceExists() {
        runBlocking { env.repo.upsertPlace(Place(0, "Office", 45.0, 9.0, 300)) }
        val hint = env.context.getString(R.string.proposals_hint_no_places)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) { compose.onAllNodes(isToggleable()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(isToggleable()).assertIsEnabled()
            compose.onAllNodesWithText(hint).assertCountEquals(0)
        }
    }

    @Test
    fun skipUiRequestSavesAndSchedules() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .setClass(env.context, SetAlarmActivity::class.java)
            .putExtra(AlarmClock.EXTRA_HOUR, 6).putExtra(AlarmClock.EXTRA_MINUTES, 15)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        ActivityScenario.launch<SetAlarmActivity>(intent).use {
            val deadline = System.currentTimeMillis() + 10_000
            while (RingCache(env.context).read().isEmpty() && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
        }
        val alarms = runBlocking { env.repo.allAlarms() }
        assertEquals(1, alarms.size)
        assertEquals(6, alarms[0].hour)
        assertEquals(Repeat.Once, alarms[0].repeat)
        // The shadow AlarmManager is not shared with the app-scope thread; the cache proves it was scheduled.
        assertEquals(1, RingCache(env.context).read().size)
    }

    @Test
    fun skipNextAndCancelSkipFromTheCardMenu() {
        val id = runBlocking { env.repo.upsert(env.alarm(7, 30, Repeat.Daily)) }
        val more = env.context.getString(R.string.alarm_more)
        val skippedText = env.context.getString(R.string.skipped_ring, "", "").substringBefore(" ").trim()
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription(more).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription(more).performClick()
            compose.onNodeWithText(env.context.getString(R.string.skip_next)).performClick()
            compose.waitUntil(5_000) { runBlocking { env.repo.get(id)!!.skippedRing } != null }
            assertEquals(env.now.plusDays(1).withHour(7).withMinute(30).toInstant(), runBlocking { env.repo.get(id)!!.skippedRing })
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(skippedText, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithContentDescription(more).performClick()
            compose.onNodeWithText(env.context.getString(R.string.cancel_skip)).performClick()
            compose.waitUntil(5_000) { runBlocking { env.repo.get(id)!!.skippedRing } == null }
        }
    }

    @Test
    fun onceAlarmHasNoSkipMenu() {
        runBlocking { env.repo.upsert(env.alarm(7, 30, Repeat.Once)) }
        val more = env.context.getString(R.string.alarm_more)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("7:30", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodesWithContentDescription(more).assertCountEquals(0)
        }
    }
}
