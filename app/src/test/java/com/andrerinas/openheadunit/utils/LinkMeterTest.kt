package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkMeterTest {
    @Test
    fun theTraceShowsWhenTheLinkWentQuiet() {
        LinkMeter.reset()
        assertNull(LinkMeter.snapshot(4, 100_000))
        LinkMeter.onBytes(10 * 1024, 100_000)
        LinkMeter.onBytes(10 * 1024, 100_100)
        LinkMeter.onBytes(5 * 1024, 100_800)
        assertEquals("KB/250ms=20,0,0,5 total=25KB longestSilence=700ms", LinkMeter.snapshot(4, 101_000))
        // Old slots of the ring are not counted again a lap later.
        LinkMeter.onBytes(1024, 120_000)
        assertEquals("KB/250ms=0,0,0,1 total=1KB longestSilence=19200ms", LinkMeter.snapshot(4, 120_250))
    }

    @Test
    fun aDropoutRaisesTheMusicReserveButNeverLowersIt() {
        assertEquals(0, LinkMeter.musicReserveMs(0, dropouts = 0))
        assertEquals(1000, LinkMeter.musicReserveMs(0, dropouts = 1))
        assertEquals(1000, LinkMeter.musicReserveMs(500, dropouts = 3))
        assertEquals(2000, LinkMeter.musicReserveMs(2000, dropouts = 3))
        assertEquals(-1, LinkMeter.musicReserveMs(-1, dropouts = 3))
    }

    @Test
    fun theNameIsFoundAcrossReadsAndOnlyWhole() {
        val needle = byteArrayOf(9) + "startScan".toByteArray() + byteArrayOf(0)
        assertTrue(WifiScanCallers.contains((ByteArray(64 * 1024 + 6) + needle + ByteArray(50)).inputStream(), needle))
        assertFalse(WifiScanCallers.contains((byteArrayOf(16) + "startScanCarPlay".toByteArray() + byteArrayOf(0)).inputStream(), needle))
    }
}
