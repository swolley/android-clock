package it.sveglialuoghi.alarm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.domain.Repeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
class SetAlarmRequestTest {
    private fun intent() = Intent(AlarmClock.ACTION_SET_ALARM)

    @Test
    fun readsHourMinutesMessageAndDays() {
        val i = intent().putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 30)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Gym")
            .putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(Calendar.MONDAY, Calendar.FRIDAY))
        val a = parseSetAlarm(i)!!
        assertEquals(7, a.hour)
        assertEquals(30, a.minute)
        assertEquals("Gym", a.label)
        assertEquals(Repeat.Days(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)), a.repeat)
        assertEquals(0L, a.id)
        assertEquals(true, a.enabled)
    }

    @Test
    fun noDaysIsOnce() {
        val a = parseSetAlarm(intent().putExtra(AlarmClock.EXTRA_HOUR, 6))!!
        assertEquals(Repeat.Once, a.repeat)
        assertEquals(0, a.minute)
        assertEquals("", a.label)
    }

    @Test
    fun sundayMapsFromCalendarOne() {
        val a = parseSetAlarm(
            intent().putExtra(AlarmClock.EXTRA_HOUR, 6).putExtra(AlarmClock.EXTRA_DAYS, arrayListOf(Calendar.SUNDAY)),
        )!!
        assertEquals(Repeat.Days(setOf(DayOfWeek.SUNDAY)), a.repeat)
    }

    @Test
    fun missingOrInvalidHourIsNull() {
        assertNull(parseSetAlarm(intent()))
        assertNull(parseSetAlarm(intent().putExtra(AlarmClock.EXTRA_HOUR, 24)))
        assertNull(parseSetAlarm(intent().putExtra(AlarmClock.EXTRA_HOUR, 7).putExtra(AlarmClock.EXTRA_MINUTES, 60)))
    }

    @Test
    fun setAlarmActivityRequiresSetAlarmPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getActivityInfo(
            ComponentName(context, SetAlarmActivity::class.java), 0,
        )
        assertEquals("com.android.alarm.permission.SET_ALARM", info.permission)
    }
}
