package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlayExtendedStageBoundsTest {

    private fun c10Result(rightHandDrive: Boolean = false): DriverRailLayout.Result =
        DriverRailLayout.compute(
            DriverRailLayout.Input(
                viewW = 2560,
                viewH = 1176,
                negW = 2560,
                negH = 1176,
                full = AaMargins(0, 0, 0, 0),
                dpi = 240,
                rightHandDrive = rightHandDrive,
            ),
        )

    @Test
    fun computeStageMargins_normalRailRespectsDriverSide() {
        val lhd = c10Result(rightHandDrive = false)
        assertTrue(lhd.available)
        assertEquals(lhd.compactRailPx to 0, ExtendedProjectionHost.computeStageMargins(lhd, false, false, false))

        val rhd = c10Result(rightHandDrive = true)
        assertEquals(0 to rhd.compactRailPx, ExtendedProjectionHost.computeStageMargins(rhd, false, false, false))
    }

    @Test
    fun computeStageMargins_splitAndSwapForLhdAndRhd() {
        val lhd = c10Result(rightHandDrive = false)
        val spLhd = lhd.split(swapped = false)
        assertTrue(spLhd.available)
        assertEquals(
            lhd.compactRailPx to spLhd.panelWidthPx,
            ExtendedProjectionHost.computeStageMargins(lhd, splitActive = true, splitSwapped = false, tvFullscreen = false),
        )
        assertEquals(
            (lhd.compactRailPx + spLhd.panelWidthPx) to 0,
            ExtendedProjectionHost.computeStageMargins(lhd, splitActive = true, splitSwapped = true, tvFullscreen = false),
        )

        val rhd = c10Result(rightHandDrive = true)
        val spRhd = rhd.split(swapped = false)
        assertTrue(spRhd.available)
        assertEquals(
            spRhd.panelWidthPx to rhd.compactRailPx,
            ExtendedProjectionHost.computeStageMargins(rhd, splitActive = true, splitSwapped = false, tvFullscreen = false),
        )
        assertEquals(
            0 to (rhd.compactRailPx + spRhd.panelWidthPx),
            ExtendedProjectionHost.computeStageMargins(rhd, splitActive = true, splitSwapped = true, tvFullscreen = false),
        )
    }

    @Test
    fun computeStageMargins_tvFullscreenUsesFullContainer() {
        val lhd = c10Result(rightHandDrive = false)
        assertEquals(0 to 0, ExtendedProjectionHost.computeStageMargins(lhd, true, true, tvFullscreen = true))
    }

    @Test
    fun fitVideoBox_preservesAspectRatioAndGuardsInvalidInputs() {
        // Split 50/50 stage on C10 (~1260 x 1176) receiving 2560 x 1296 wide CarPlay video
        val (w, h) = ExtendedProjectionHost.fitVideoBox(
            stageW = 1260,
            stageH = 1176,
            videoW = 2560,
            videoH = 1296,
        )
        assertEquals(1260, w)
        assertEquals(638, h)

        // Matching ratio fills stage
        assertEquals(1200 to 600, ExtendedProjectionHost.fitVideoBox(1200, 600, 2400, 1200))

        // Invalid video size falls back to stage dimensions
        assertEquals(1200 to 900, ExtendedProjectionHost.fitVideoBox(1200, 900, 0, 1296))
        assertEquals(1200 to 900, ExtendedProjectionHost.fitVideoBox(1200, 900, 2560, 0))
    }
}
