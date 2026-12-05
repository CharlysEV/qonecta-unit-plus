package com.headqlink.unit.extended

import com.headqlink.unit.extended.plus.PlusPhoneBatteryBus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class PlusPhoneBatteryBusTest {

    @Before
    @After
    fun reset() {
        PlusPhoneBatteryBus.resetForTests()
    }

    private fun locateAppFile(relativePath: String): File =
        listOf(File(relativePath), File("app/$relativePath")).firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")

    @Test
    fun prioritizesAndroidAutoOverBluetoothAndFallsBackCleanly() {
        assertNull(PlusPhoneBatteryBus.effectiveLevelPct())

        PlusPhoneBatteryBus.updateFromBluetooth(64)
        assertEquals(64, PlusPhoneBatteryBus.effectiveLevelPct())
        assertFalse(PlusPhoneBatteryBus.isCritical())

        PlusPhoneBatteryBus.updateFromAndroidAuto(81, critical = false)
        assertEquals(81, PlusPhoneBatteryBus.effectiveLevelPct())

        PlusPhoneBatteryBus.clearAndroidAuto()
        assertEquals(64, PlusPhoneBatteryBus.effectiveLevelPct())

        PlusPhoneBatteryBus.updateFromAndroidAuto(9, critical = true)
        assertEquals(9, PlusPhoneBatteryBus.effectiveLevelPct())
        assertTrue(PlusPhoneBatteryBus.isCritical())

        PlusPhoneBatteryBus.clearAndroidAuto()
        assertFalse(PlusPhoneBatteryBus.isCritical())
        PlusPhoneBatteryBus.clearBluetooth()
        assertNull(PlusPhoneBatteryBus.effectiveLevelPct())
    }

    @Test
    fun prioritizesCompanionOverAndroidAutoAndBluetoothWithChargingFlag() {
        PlusPhoneBatteryBus.updateFromBluetooth(55)
        PlusPhoneBatteryBus.updateFromAndroidAuto(70, critical = false)
        assertEquals(70, PlusPhoneBatteryBus.effectiveLevelPct())
        assertFalse(PlusPhoneBatteryBus.isCharging())

        PlusPhoneBatteryBus.updateFromCompanion(93, charging = true)
        assertEquals(93, PlusPhoneBatteryBus.effectiveLevelPct())
        assertTrue(PlusPhoneBatteryBus.isCharging())

        PlusPhoneBatteryBus.updateFromCompanion(91, charging = false)
        assertEquals(91, PlusPhoneBatteryBus.effectiveLevelPct())
        assertFalse(PlusPhoneBatteryBus.isCharging())

        PlusPhoneBatteryBus.clearCompanion()
        assertEquals(70, PlusPhoneBatteryBus.effectiveLevelPct())
        assertFalse(PlusPhoneBatteryBus.isCharging())
    }

    @Test
    fun rejectsOutOfRangeReadingsAndNotifiesListeners() {
        var calls = 0
        val listener: () -> Unit = { calls += 1 }
        PlusPhoneBatteryBus.addListener(listener)

        PlusPhoneBatteryBus.updateFromBluetooth(-1)
        PlusPhoneBatteryBus.updateFromBluetooth(105)
        assertNull(PlusPhoneBatteryBus.effectiveLevelPct())
        assertEquals(0, calls)

        PlusPhoneBatteryBus.updateFromBluetooth(72)
        assertEquals(72, PlusPhoneBatteryBus.effectiveLevelPct())
        assertEquals(1, calls)

        PlusPhoneBatteryBus.removeListener(listener)
    }

    @Test
    fun dayModeViewsAvoidHardcodedDarkContainerColors() {
        val gamesSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusGamesView.kt").readText()
        assertFalse("PlusGamesView pills must use PanelTheme.inactiveTabBg()", gamesSrc.contains("0xFF151D28"))
        assertFalse("PlusGamesView movingGuard must adapt to Day Mode", gamesSrc.contains("setBackgroundColor(0xEE0A0E14.toInt())"))

        val radioSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusRadioView.kt").readText()
        assertFalse("PlusRadioView must use PanelTheme.inactiveTabBg()", radioSrc.contains("0xFF151D28"))
        assertFalse("PlusRadioView must use PanelTheme.activeRowBg()", radioSrc.contains("0xFF10302A"))

        val webSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusWebView.kt").readText()
        assertFalse("PlusWebView URL bar must use PanelFormat.SURFACE_HI", webSrc.contains("0xFF0D131C"))

        val haSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/plus/PlusHomeAssistantView.kt").readText()
        assertFalse("PlusHomeAssistantView must use PanelTheme.activeRowBg()", haSrc.contains("0xFF0E322D"))

        val emuSrc = locateAppFile("src/main/java/com/headqlink/unit/extended/emu/EmuConsoleView.kt").readText()
        assertFalse("EmuConsoleView must not hardcode dark BG_DARK in browser", emuSrc.contains("BG_DARK"))
        assertTrue("EmuConsoleView browser must use PanelFormat.SURFACE", emuSrc.contains("setBackgroundColor(PanelFormat.SURFACE)"))
    }
}
