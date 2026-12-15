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

    @Test
    fun theBoxFollowsTheStageWhenTheShareChangesMidSession() {
        // #136 (C10, 14/12): area declared for 40:60 (979 px), the driver went to 70:30 (stage 1714 px).
        assertEquals(1f, CarPlayViewAreaPolicy.boxScaleX(979, 979), 0f)
        assertEquals(1714f / 979f, CarPlayViewAreaPolicy.boxScaleX(1714, 979), 1e-6f)
        assertEquals(734f / 979f, CarPlayViewAreaPolicy.boxScaleX(734, 979), 1e-6f)
        assertEquals(1f, CarPlayViewAreaPolicy.boxScaleX(980, 979), 0f) // rounding, not a new share
        assertEquals(1f, CarPlayViewAreaPolicy.boxScaleX(0, 979), 0f)
        assertEquals(1f, CarPlayViewAreaPolicy.boxScaleX(979, 0), 0f)
        for (share in com.headqlink.unit.extended.SplitShare.STEPS) {
            val stage = CarPlayViewAreaPolicy.stageWidth(2448, share)
            assertEquals(stage.toFloat(), 979 * CarPlayViewAreaPolicy.boxScaleX(stage, 979), 0.5f)
        }
    }
}
