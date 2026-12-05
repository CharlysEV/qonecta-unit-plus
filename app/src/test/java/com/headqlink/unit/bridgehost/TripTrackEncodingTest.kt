package com.headqlink.unit.bridgehost

import org.junit.Assert.assertEquals
import org.junit.Test

class TripTrackEncodingTest {

    @Test
    fun shortTrackIsSentWholeAndRounded() {
        val arr = CompanionBridgeHost.encodeTrack(listOf(41.123456789 to 2.987654321, 41.2 to 3.0))
        assertEquals(2, arr.length())
        assertEquals(41.12346, arr.getJSONArray(0).getDouble(0), 1e-9)
        assertEquals(2.98765, arr.getJSONArray(0).getDouble(1), 1e-9)
    }

    @Test
    fun longTrackIsThinnedKeepingFirstAndLast() {
        val pts = (0 until 180).map { (40.0 + it * 0.001) to (2.0 + it * 0.001) }
        val arr = CompanionBridgeHost.encodeTrack(pts)
        assertEquals(120, arr.length())
        assertEquals(40.0, arr.getJSONArray(0).getDouble(0), 1e-9)
        assertEquals(40.179, arr.getJSONArray(arr.length() - 1).getDouble(0), 1e-9)
    }
}
