package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Test

class MultiStopTest {

    @Test
    fun eachLegStartsWithWhatThePreviousOneLeft() {
        // 80 kWh battery, 80 % → 16 kWh (20 %) → 24 kWh (30 %) → 40 kWh (50 %).
        val socs = EvRouteEngine.chainSoc(80.0, 80.0, listOf(16.0, 24.0, 40.0))
        assertEquals(80.0, socs[0].first, 1e-9)
        assertEquals(60.0, socs[0].second, 1e-9)
        assertEquals(60.0, socs[1].first, 1e-9)
        assertEquals(30.0, socs[1].second, 1e-9)
        // Falls 20 % short: shown as negative so the screen can say «No llegas».
        assertEquals(-20.0, socs[2].second, 1e-9)
    }

    @Test
    fun shortLegIsTheFirstBelowZero() {
        fun leg(arr: Double) = EvRouteEngine.MultiLeg("x", 10.0, 10.0, 1.0, 50.0, arr, false)
        assertEquals(-1, EvRouteEngine.MultiStopPlan(listOf(leg(40.0), leg(5.0))).firstShortLeg)
        assertEquals(1, EvRouteEngine.MultiStopPlan(listOf(leg(40.0), leg(-3.0), leg(-30.0))).firstShortLeg)
    }
}
