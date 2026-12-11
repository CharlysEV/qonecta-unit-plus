package com.shilapi.xcertplay

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The CarPlay instrument cluster map disappeared once the split view area came on by default (0.6.102). */
class CarPlayViewAreaPolicyTest {
    @Test
    fun clusterMapWinsOverTheSplitArea() {
        assertTrue(CarPlayViewAreaPolicy.splitAreas(true, false, true, clusterMapOn = false))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(true, false, true, clusterMapOn = true))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(false, false, true, clusterMapOn = false))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(true, true, true, clusterMapOn = false))
        assertFalse(CarPlayViewAreaPolicy.splitAreas(true, false, false, clusterMapOn = false))
    }
}
