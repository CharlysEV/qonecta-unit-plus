package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitPolicyTest {
    @Test fun narrowPanelsStackBothInstruments() {
        assertEquals(1, CockpitPolicy.columns(340, 900))
        assertEquals(1, CockpitPolicy.columns(609, 480))
        assertEquals(2, CockpitPolicy.columns(610, 480))
    }

    @Test fun thirdColumnRequiresEnoughWidthAndHeight() {
        assertEquals(2, CockpitPolicy.columns(964, 640))
        assertEquals(2, CockpitPolicy.columns(1400, 399))
        assertEquals(3, CockpitPolicy.columns(965, 400))
        assertEquals(3, CockpitPolicy.columns(1600, 600))
    }

    @Test fun entryNeedsConfirmedParkAndZeroSpeed() {
        assertTrue(CockpitPolicy.parked(0.0, "P"))
        assertFalse(CockpitPolicy.parked(Double.NaN, "P"))
        assertFalse(CockpitPolicy.parked(0.1, "P"))
        for (gear in listOf("D", "R", "N", "—")) assertFalse(CockpitPolicy.parked(0.0, gear))
    }

    @Test fun noSweepOrRotationWhenDisabledOrHidden() {
        for (parked in listOf(false, true)) for (enabled in listOf(false, true)) {
            assertFalse(CockpitPolicy.effects(parked, enabled, false))
            assertEquals(parked && enabled, CockpitPolicy.effects(parked, enabled, true))
        }
    }

    @Test fun sweepReturnsToZeroWithoutOvershooting() {
        assertEquals(0f, CockpitPolicy.sweepOffset(0f), 0f)
        assertEquals(.8f, CockpitPolicy.sweepOffset(.5f), .001f)
        assertEquals(0f, CockpitPolicy.sweepOffset(1f), 0f)
        for (i in 0..100) assertTrue(CockpitPolicy.sweepOffset(i / 100f) in 0f..1f)
    }

    @Test fun floatingMapHintOnlyReservesSpaceOnWidePanels() {
        assertEquals(300, CockpitPolicy.mapClearance(2300, 2560))
        assertEquals(0, CockpitPolicy.mapClearance(1280, 2560))
        assertEquals(0, CockpitPolicy.mapClearance(830, 2560))
    }
}
