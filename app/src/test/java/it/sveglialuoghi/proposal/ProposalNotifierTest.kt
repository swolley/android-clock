package it.sveglialuoghi.proposal

import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import it.sveglialuoghi.R
import it.sveglialuoghi.alarm.AlarmTestEnv
import it.sveglialuoghi.domain.Conflict
import it.sveglialuoghi.domain.Place
import it.sveglialuoghi.domain.Proposal
import it.sveglialuoghi.domain.Repeat
import it.sveglialuoghi.ui.formatTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class ProposalNotifierTest {
    private val env = AlarmTestEnv()
    private val nm = env.context.getSystemService(NotificationManager::class.java)
    private val place = Place(3, "Casa", 45.46, 9.19, 300)
    private val alarm = env.alarm(7, 0, Repeat.Daily).copy(id = 5, label = "Lavoro", placeId = 3)

    @After
    fun tearDown() = env.close()

    private fun at(hour: Int, minute: Int): Clock {
        val t = env.now.withHour(hour).withMinute(minute)
        return Clock.fixed(t.toInstant(), env.zone)
    }

    private fun tomorrowAt7(): ZonedDateTime = env.now.plusDays(1).withHour(7)

    private fun posted(): Notification = shadowOf(nm).allNotifications.single()

    @Test
    fun notifier_uses_silent_channel_at_night() {
        AndroidProposalNotifier(env.context, at(23, 30)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        assertEquals(PROPOSALS_SILENT_CHANNEL, posted().channelId)
        nm.cancelAll()

        AndroidProposalNotifier(env.context, at(20, 0)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        assertEquals(PROPOSALS_CHANNEL, posted().channelId)
    }

    @Test
    fun silent_channel_has_no_sound_or_vibration() {
        ensureProposalChannels(env.context)
        val silent = nm.getNotificationChannel(PROPOSALS_SILENT_CHANNEL)
        assertNull(silent.sound)
        assertFalse(silent.shouldVibrate())
        val loud = nm.getNotificationChannel(PROPOSALS_CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, loud.importance)
        assertTrue(loud.shouldVibrate())
        assertNull(nm.getNotificationChannel("proposte"))
    }

    @Test
    fun tapping_the_notification_opens_the_proposal() {
        AndroidProposalNotifier(env.context, at(20, 0)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        val shadow = org.robolectric.Shadows.shadowOf(posted().contentIntent)
        assertEquals(ProposalActivity::class.java.name, shadow.savedIntent.component?.className)
    }

    @Test
    fun notifier_text_title_actions_and_timeout() {
        val clock = at(20, 0)
        AndroidProposalNotifier(env.context, clock).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        val n = posted()
        val c = env.context
        val time = formatTime(c, 7, 0)
        assertEquals(c.getString(R.string.proposal_title, "Lavoro", time), n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(
            c.getString(R.string.proposal_text_repeat, "Casa", c.getString(R.string.tomorrow)),
            n.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
        assertEquals(
            listOf(c.getString(R.string.action_dismiss), c.getString(R.string.action_arm), c.getString(R.string.action_other)),
            n.actions.map { it.title.toString() },
        )
        assertEquals(11L * 3600 * 1000, n.timeoutAfter)
        assertEquals(NotificationCompat.CATEGORY_REMINDER, n.category)
        // Distinct PendingIntents per action.
        assertEquals(3, n.actions.map { it.actionIntent }.toSet().size)
    }

    @Test
    fun notifier_conflict_line_present() {
        val other = env.alarm(6, 30, Repeat.Daily).copy(id = 9, label = "Palestra")
        val conflicts = listOf(
            Conflict.OwnAlarm(other, env.now.plusDays(1).withHour(6).withMinute(30)),
            Conflict.SystemClock(env.now.plusDays(1).withHour(8), "com.example.clock"),
        )
        AndroidProposalNotifier(env.context, at(20, 0)).show(Proposal(alarm, place, tomorrowAt7(), conflicts))
        val big = posted().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        val c = env.context
        assertTrue(big, big.contains(c.getString(R.string.conflict_own, "Palestra", formatTime(c, 6, 30))))
        assertTrue(big, big.contains(c.getString(R.string.conflict_system, formatTime(c, 8, 0))))
    }

    @Test
    fun day_word_today_tomorrow_or_date() {
        val now = env.now
        assertEquals(R.string.today, dayWordRes(now.withHour(18), now))
        assertEquals(R.string.tomorrow, dayWordRes(now.plusDays(1).withHour(1), now))
        assertNull(dayWordRes(now.plusDays(2), now))
    }

    @Test
    fun quiet_hours_boundaries_at_post_time() {
        AndroidProposalNotifier(env.context, at(7, 0)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        assertEquals(PROPOSALS_CHANNEL, posted().channelId)
        nm.cancelAll()
        AndroidProposalNotifier(env.context, at(23, 0)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        assertEquals(PROPOSALS_SILENT_CHANNEL, posted().channelId)
    }

    @Test
    fun conflict_arm_action_opens_conflict_activity() {
        val other = env.alarm(6, 30, Repeat.Daily).copy(id = 9)
        val conflicts = listOf(Conflict.OwnAlarm(other, env.now.plusDays(1).withHour(6).withMinute(30)))
        AndroidProposalNotifier(env.context, at(20, 0)).show(Proposal(alarm, place, tomorrowAt7(), conflicts))
        val arm = shadowOf(posted().actions[1].actionIntent)
        assertTrue(arm.isActivityIntent)
        assertEquals(ConflictActivity::class.java.name, arm.savedIntent.component!!.className)
    }

    @Test
    fun no_conflict_arm_action_is_broadcast() {
        AndroidProposalNotifier(env.context, at(20, 0)).show(Proposal(alarm, place, tomorrowAt7(), emptyList()))
        val arm = shadowOf(posted().actions[1].actionIntent)
        assertTrue(arm.isBroadcastIntent)
        assertEquals(ProposalActionReceiver::class.java.name, arm.savedIntent.component!!.className)
        assertEquals(3L, arm.savedIntent.getLongExtra(ProposalActionReceiver.EXTRA_PLACE_ID, -1))
    }

    @Test
    fun proposal_text_once_says_only_when_it_rings() {
        val c = env.context
        val now = env.now.withHour(20)
        val text = proposalText(c, "Casa", Repeat.Once, now.plusDays(1).withHour(7), now)
        assertEquals(c.getString(R.string.proposal_text_once, "Casa", c.getString(R.string.tomorrow)), text)
        val repeating = proposalText(c, "Casa", Repeat.Daily, now.plusDays(1).withHour(7), now)
        assertEquals(c.getString(R.string.proposal_text_repeat, "Casa", c.getString(R.string.tomorrow)), repeating)
    }

    @Test
    fun proposal_text_later_date_has_weekday_and_date() {
        val c = env.context
        val now = env.now.withHour(20) // Friday 18 December 2026
        val text = proposalText(c, "Casa", Repeat.Daily, now.plusDays(3).withHour(7), now)
        assertTrue(text, text.contains("Monday"))
        assertTrue(text, text.contains("21"))
        assertTrue(text, text.contains("December"))
        assertFalse(text, text.contains("/"))
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "it")
    fun proposal_text_in_italian() {
        val now = env.now.withHour(20)
        assertEquals(
            "Sei a Casa. Suona lunedì 21 dicembre e poi nei giorni impostati.",
            proposalText(env.context, "Casa", Repeat.Daily, now.plusDays(3).withHour(7), now),
        )
        assertEquals("Sei a Casa. Suona domani.", proposalText(env.context, "Casa", Repeat.Once, now.plusDays(1).withHour(7), now))
    }
}
