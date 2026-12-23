package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fast charge of 22/12 on a real C10 ProMax, replayed as the car reported it every 25 s. */
class ChargeSessionReplayTest {
    private fun snap(code: Int, soc: Double) = SafeLeapBatteryProbe.VehicleSnapshot(
        linkState = SafeLeapBatteryProbe.LinkState.CONNECTED,
        nominalBatteryKwh = 81.9,
        socPct = soc,
        chargingStatus = code,
        gear = 1,
    )

    @Test
    fun `a real fast charge is recorded as fast, with its power and its end`() {
        val t0 = 1_797_964_566_000L
        val before = ChargeLogEngine.onSnapshot(null, snap(0, 26.0), t0 - 25_000L).history.size
        assertNull(ChargeLogEngine.onSnapshot(null, snap(7, 26.0), t0).liveSession)
        val socs = listOf(26.0, 27.0, 29.0, 29.0, 30.5, 31.5, 33.0, 34.0, 35.0, 36.0, 38.0, 39.0, 40.0, 41.0, 42.5, 43.7, 45.0, 46.0)
        var st = ChargeLogEngine.State()
        socs.forEachIndexed { i, soc ->
            st = ChargeLogEngine.onSnapshot(null, snap(3, soc), t0 + 50_000L + i * 25_000L)
            val live = st.liveSession
            assertNotNull(live)
            assertTrue(live!!.isDc)
            if (i == 0) assertTrue(st.livePowerKw.isNaN())
            if (i >= 5) assertTrue("reading $i: ${st.livePowerKw} kW", st.livePowerKw in 100.0..190.0)
        }
        assertTrue(st.liveSession!!.curve.size >= 12)
        val end = ChargeLogEngine.onSnapshot(null, snap(0, 46.0), t0 + 50_000L + socs.size * 25_000L)
        assertNull(end.liveSession)
        assertEquals(before + 1, end.history.size)
        val s = end.history.first()
        assertTrue(s.isDc)
        assertEquals(26.0, s.startSoc, 0.01)
        assertEquals(46.0, s.endSoc, 0.01)
        assertEquals(16.4, s.addedKwh, 0.1)
        assertTrue("avg ${s.avgKw}", s.avgKw in 120.0..150.0)
    }

    @Test
    fun `a home charge is slow, and its end is the level found when the car wakes up`() {
        val t0 = 1_800_000_000_000L
        val st = ChargeLogEngine.onSnapshot(null, snap(2, 16.0), t0)
        assertFalse(st.liveSession!!.isDc)
        val s = ChargeLogEngine.onSnapshot(null, snap(0, 29.0), t0 + 210 * 60_000L).history.first()
        assertFalse(s.isDc)
        assertEquals(29.0, s.endSoc, 0.01)
        assertEquals(3.0, s.avgKw, 0.1)
    }

    @Test
    fun `codes of a real C10`() {
        assertTrue(ChargeState.isDc(3))
        assertTrue(ChargeState.isAc(2))
        for (c in listOf(-1, 0, 5, 7)) assertFalse("code $c", ChargeState.isCharging(c))
    }

    @Test
    fun `the last cloud figure of the drive is not the power of a fast charge`() {
        assertFalse(ChargeState.plausibleCloudKw(3, 9.7))
        assertTrue(ChargeState.plausibleCloudKw(3, 139.0))
        assertTrue(ChargeState.plausibleCloudKw(2, 7.4))
        assertFalse(ChargeState.plausibleCloudKw(2, 139.0))
    }

    @Test
    fun `the power falls when the level stops rising`() {
        val m = ChargePowerMeter()
        assertTrue(m.add(0L, 20.0).isNaN())
        m.add(25_000L, 21.0)
        assertEquals(144.0, m.add(50_000L, 22.0), 0.5)
        assertTrue(m.add(200_000L, 22.0) < 25.0)
    }
}
