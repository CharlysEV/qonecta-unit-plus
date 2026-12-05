package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DriverRailLayoutTest {

    @Test
    fun leapmotorC10LhdProducesExactQonectaCompactAndExpandedRails() {
        val full = AaMargins(left = 0, top = 99, right = 0, bottom = 99)
        val res = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 1920,
                viewH = 882,
                negW = 1920,
                negH = 1080,
                full = full,
                dpi = 200,
                rightHandDrive = false,
            )
        )
        assertTrue(res.available)
        assertFalse(res.railOnRight)
        assertEquals(96, res.compactRailPx)
        assertEquals(296, res.expandedRailPx)
        assertEquals(96, res.extraR)
        assertEquals(1824, res.aaVideoW)
        assertEquals(96, res.aaShiftX)
        assertEquals(AaMargins(0, 99, 96, 99), res.extended)
        assertEquals(full, res.margins(extendedMode = false))
        assertEquals(AaMargins(0, 99, 96, 99), res.margins(extendedMode = true))
    }

    @Test
    fun rightHandDriveMovesRailRightAndKeepsZeroVideoShift() {
        val full = AaMargins(left = 0, top = 99, right = 0, bottom = 99)
        val res = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 1920,
                viewH = 882,
                negW = 1920,
                negH = 1080,
                full = full,
                dpi = 200,
                rightHandDrive = true,
            )
        )
        assertTrue(res.available)
        assertTrue(res.railOnRight)
        assertEquals(96, res.compactRailPx)
        assertEquals(0, res.aaShiftX)
        assertEquals(AaMargins(0, 99, 96, 99), res.extended)
    }

    @Test
    fun small800x480DisplayDisablesRailToProtectAaMinimumWidth() {
        val full = AaMargins(0, 0, 0, 0)
        val res = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 800,
                viewH = 480,
                negW = 800,
                negH = 480,
                full = full,
                dpi = 160,
            )
        )
        assertFalse(res.available)
        assertEquals(0, res.compactRailPx)
        assertEquals(0, res.aaShiftX)
        assertEquals(full, res.margins(extendedMode = true))
    }

    @Test
    fun degenerateDimensionsNeverCrashOrProduceNegativeMargins() {
        val full = AaMargins(0, 0, 0, 0)
        val res = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 0,
                viewH = 0,
                negW = 1920,
                negH = 1080,
                full = full,
                dpi = 0,
            )
        )
        assertFalse(res.available)
        assertEquals(full, res.extended)
    }

    @Test
    fun leapmotorC102560x1176LhdComputesConsistentRailAndRightMargin() {
        val full = AaMargins(left = 0, top = 99, right = 0, bottom = 99)
        val res = DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 2560,
                viewH = 1176,
                negW = 1920,
                negH = 1080,
                full = full,
                dpi = 200,
                rightHandDrive = false,
            )
        )
        assertTrue(res.available)
        assertEquals(112, res.compactRailPx)
        assertEquals(112, res.aaShiftX)
        assertEquals(84, res.extraR)
        assertEquals(AaMargins(0, 99, 84, 99), res.extended)
    }

    @Test
    fun projectionScalerAndTextureViewPreserveHorizontalOffsetAcrossVideoResizes() {
        fun locate(rel: String): File =
            listOf(File(rel), File("app/$rel")).firstOrNull { it.exists() }
                ?: error("Could not locate $rel")

        val scalerSrc = locate("src/main/java/com/andrerinas/openheadunit/view/ProjectionViewScaler.kt").readText()
        val textureSrc = locate("src/main/java/com/andrerinas/openheadunit/view/TextureProjectionView.kt").readText()

        assertFalse(
            "ProjectionViewScaler.updateScale must never hardcode view.translationX = 0f (clobbers Extended rail shift on first frame)",
            scalerSrc.contains("view.translationX = 0f"),
        )
        assertFalse(
            "TextureProjectionView.setVideoScale must never hardcode this.translationX = 0f (clobbers Extended rail shift on video resize)",
            textureSrc.contains("this.translationX = 0f"),
        )
        assertTrue(
            "ProjectionViewScaler must preserve persistent horizontal offset",
            scalerSrc.contains("getHorizontalOffset(view)"),
        )
        assertTrue(
            "TextureProjectionView must preserve persistent horizontal offset",
            textureSrc.contains("ProjectionViewScaler.getHorizontalOffset(this)"),
        )
    }

    @Test
    fun panelScaleUpsizes2560pLeapmotorC10AndPreservesSmall720pDisplays() {
        // Real Leapmotor C10 14.6" 2.5K reporting low system density (1.0 / 160 dpi)
        val c10Usable = PanelScale.computeFactor(widthPx = 2560, heightPx = 1176, systemDensity = 1.0f)
        assertTrue("Real C10 2560x1176 @ 1.0 density must scale >= 1.80x (was $c10Usable)", c10Usable >= 1.80f)
        assertTrue("Real C10 scale must stay bounded <= 2.25x (was $c10Usable)", c10Usable <= 2.25f)

        val c10Full = PanelScale.computeFactor(widthPx = 2560, heightPx = 1600, systemDensity = 1.0f)
        assertEquals(2.0f, c10Full, 0.01f)

        // Emulator 1920x1080 @ 200 dpi (density 1.25)
        val emu1080 = PanelScale.computeFactor(widthPx = 1920, heightPx = 1080, systemDensity = 1.25f)
        assertEquals(1.5f, emu1080, 0.01f)

        // Compact 1280x720 @ 160 dpi (density 1.0)
        val small720 = PanelScale.computeFactor(widthPx = 1280, heightPx = 720, systemDensity = 1.0f)
        assertEquals(1.0f, small720, 0.01f)
    }
}
