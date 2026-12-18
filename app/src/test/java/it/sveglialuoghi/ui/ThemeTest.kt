package it.sveglialuoghi.ui

import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import it.sveglialuoghi.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The window behind Compose must follow dark mode, or the app flashes white at night. */
@RunWith(RobolectricTestRunner::class)
class ThemeTest {
    private fun windowBackgroundLuminance(): Float {
        val themed = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.Theme_Sveglia)
        val attrs = themed.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground))
        try {
            return Color.luminance(attrs.getColor(0, Color.MAGENTA))
        } finally {
            attrs.recycle()
        }
    }

    @Test
    @Config(qualifiers = "night")
    fun windowBackgroundIsDarkAtNight() {
        assertTrue(windowBackgroundLuminance() < 0.2f)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun windowBackgroundIsLightByDay() {
        assertTrue(windowBackgroundLuminance() > 0.8f)
    }
}
