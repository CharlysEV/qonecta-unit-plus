package com.headqlink.unit.extended

import android.app.Application
import android.location.Location
import com.andrerinas.openheadunit.utils.NightMode
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The Extended panel's Automatic day/night follows Android Auto, then the car, then the real sunset. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class PanelThemeAutoTest {

    private fun settings() = Settings(RuntimeEnvironment.getApplication()).apply {
        extendedThemeMode = PanelTheme.MODE_AUTO
    }

    @Test
    fun androidAutoDecidesWhileConnected() {
        val s = settings()
        assertTrue(PanelTheme.autoIsNight(s, androidAutoNight = true, carNight = false))
        assertFalse(PanelTheme.autoIsNight(s, androidAutoNight = false, carNight = true))
    }

    @Test
    fun carNightUiMakesItDarkWithoutAndroidAuto() {
        // 19:55 in December with headlights on: the car is in night mode, so the panel must be dark.
        assertTrue(PanelTheme.autoIsNight(settings(), androidAutoNight = null, carNight = true))
    }

    @Test
    fun sunsetUsesTheRealPlaceOnceKnown() {
        val s = settings()
        assertFalse("the built-in default place is not a real location", s.hasSunriseLocation)
        s.lastKnownLocation = Location("").apply { latitude = 40.4168; longitude = -3.7038 }
        assertTrue(s.hasSunriseLocation)
        assertEquals(
            NightMode(s, false).isSunriseSunsetNight,
            PanelTheme.autoIsNight(s, androidAutoNight = null, carNight = false),
        )
    }

    @Test
    fun automaticCanUseOledBlackAtNight() {
        val context = RuntimeEnvironment.getApplication()
        try {
            PanelLook.ensureLoaded(context)
            PanelLook.setPanelColor(context, 0)
            PanelLook.setOledBlack(context, true)
            PanelTheme.apply(isNight = true)
            assertEquals(0xFF000000.toInt(), PanelFormat.BG)
            PanelTheme.apply(isNight = false)
            assertEquals("daytime stays the normal light palette", 0xFFEDF2F7.toInt(), PanelFormat.BG)
        } finally {
            PanelLook.setOledBlack(context, false)
            PanelTheme.apply(isNight = true)
        }
    }

    @Test
    fun fixedModesIgnoreTheCar() {
        val s = settings()
        s.extendedThemeMode = PanelTheme.MODE_DARK
        assertTrue(PanelTheme.desiredIsNight(s))
        s.extendedThemeMode = PanelTheme.MODE_LIGHT
        assertFalse(PanelTheme.desiredIsNight(s))
    }
}
