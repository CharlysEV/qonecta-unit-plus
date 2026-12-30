package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitShareTest {

    private fun c10(rhd: Boolean = false) = DriverRailLayout.compute(
        DriverRailLayout.Input(
            viewW = 2560, viewH = 1047, negW = 2560, negH = 1440,
            full = AaMargins(0, 0, 0, 0), dpi = 240, rightHandDrive = rhd,
        ),
    )

    @Test
    fun `the rail button goes 50 60 70 40 30 and round again`() {
        assertEquals(60, SplitShare.next(50))
        assertEquals(70, SplitShare.next(60))
        assertEquals(40, SplitShare.next(70))
        assertEquals(30, SplitShare.next(40))
        assertEquals(50, SplitShare.next(30))
        assertEquals("30:70", SplitShare.label(30))
        // Anything stored that is not a step is the even split.
        assertEquals(50, SplitShare.valid(33))
        assertEquals("70:30", SplitShare.label(70))
    }

    @Test
    fun `leaving split goes back to the panel it was opened from`() {
        val web = DriverSideRailView.Tab.WEB
        assertEquals(web, ExtendedProjectionHost.tabAfterSplit(web, fromPanel = true))
        assertEquals(DriverSideRailView.Tab.AUTO, ExtendedProjectionHost.tabAfterSplit(web, fromPanel = false))
    }

    @Test
    fun `50 50 is exactly the split it always was`() {
        val g = c10()
        assertEquals(g.split(swapped = false), g.split(swapped = false, aaSharePct = 50))
        assertEquals(g.split(swapped = true), g.split(swapped = true, aaSharePct = 50))
    }

    @Test
    fun `70 30 gives Android Auto the big part on the C10`() {
        val g = c10()
        val usable = 2560 - g.compactRailPx
        for (share in SplitShare.STEPS.filter { it >= 50 }) {
            val sp = g.split(aaSharePct = share)
            assertTrue("share $share available", sp.available)
            val aaViewW = usable - sp.panelWidthPx
            assertTrue("AA never narrower than the panel at $share", aaViewW >= sp.panelWidthPx)
        }
        val sp = g.split(aaSharePct = 70)
        assertEquals(Math.round(usable * 0.30f), sp.panelWidthPx)
        assertTrue(sp.aaVideoW > g.split(aaSharePct = 50).aaVideoW)
    }

    @Test
    fun `30 70 gives the panel the big part and still leaves Android Auto its minimum`() {
        // #163: AA only for navigation, the panel (browser) bigger.
        val g = c10()
        val usable = 2560 - g.compactRailPx
        for (share in listOf(40, 30)) {
            val sp = g.split(aaSharePct = share)
            assertTrue("share $share available", sp.available)
            assertTrue("panel bigger than AA at $share", sp.panelWidthPx > usable - sp.panelWidthPx)
            assertTrue("AA keeps its minimum at $share", usable - sp.panelWidthPx >= DriverRailLayout.MIN_SPLIT_PANEL_PX)
        }
        assertEquals(Math.round(usable * 0.70f), g.split(aaSharePct = 30).panelWidthPx)
    }

    @Test
    fun `the stage leaves room for the panel at every share and side`() {
        for (rhd in listOf(false, true)) {
            val g = c10(rhd)
            for (share in SplitShare.STEPS) for (swapped in listOf(false, true)) {
                val sp = g.split(swapped, share)
                val (l, r) = ExtendedProjectionHost.computeStageMargins(g, true, swapped, false, share)
                assertEquals("rhd=$rhd share=$share swapped=$swapped", g.compactRailPx + sp.panelWidthPx, l + r)
            }
        }
    }
}
