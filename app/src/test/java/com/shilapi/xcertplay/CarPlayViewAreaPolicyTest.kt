package com.shilapi.xcertplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The split view area stays on with the cluster map (0.6.117 turned it off and CarPlay showed shrunk). */
class CarPlayViewAreaPolicyTest {
    @Test
    fun splitAreaDoesNotDependOnTheClusterMap() {
        assertTrue(CarPlayViewAreaPolicy.splitAreas(true, false, true))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(false, false, true))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(true, true, true))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(true, false, false))
    }

    @Test
    fun stageFollowsTheChosenShare() {
        // 50:50 keeps the old maths: the panel takes 48 %.
        assertEquals(2560 - 1229, CarPlayViewAreaPolicy.stageWidth(2560, 50))
        assertEquals(2560 - 1024, CarPlayViewAreaPolicy.stageWidth(2560, 60))
        assertEquals(2560 - 1792, CarPlayViewAreaPolicy.stageWidth(2560, 30))
        // The panel never goes under 520 px.
        assertEquals(1000 - 520, CarPlayViewAreaPolicy.stageWidth(1000, 70))
    }
}
