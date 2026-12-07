package com.headqlink.unit.extended

import com.headqlink.unit.bridge.ChargerPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LowSocAlertTest {

    @Test
    fun firesBelowTheThresholdOnlyOnceAndRearmsAfterCharging() {
        // 20 %: 20.0 doesn't fire, 19.x does.
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(20.0, 20, armed = true))
        assertEquals(LowSocAlert.Action.FIRE, LowSocAlert.evaluate(19.6, 20, armed = true))
        // Already fired: nothing more while it stays low or wobbles around 20-22.
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(15.0, 20, armed = false))
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(22.0, 20, armed = false))
        // Charged back to 23 %: ready again.
        assertEquals(LowSocAlert.Action.REARM, LowSocAlert.evaluate(23.0, 20, armed = false))
    }

    @Test
    fun offOrNoDataNeverFires() {
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(5.0, 0, armed = true))
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(Double.NaN, 20, armed = true))
        assertEquals(LowSocAlert.Action.NONE, LowSocAlert.evaluate(0.0, 20, armed = true))
    }

    @Test
    fun stepsCycleBackToOff() {
        assertEquals(10, LowSocAlert.nextStep(0))
        assertEquals(25, LowSocAlert.nextStep(20))
        assertEquals(0, LowSocAlert.nextStep(30))
        assertEquals(10, LowSocAlert.nextStep(17)) // unknown value → first step
    }

    private fun c(name: String, op: String, lat: Double, lon: Double, kw: Double) =
        EvRouteEngine.ChargerStop(name, op, lat, lon, kw)

    @Test
    fun picksNearestFastOnesSkipsAvoidedAndKeepsTheFavourite() {
        val here = 39.96 to -4.83
        val list = listOf(
            c("Slow street", "Ayuntamiento", 39.961, -4.831, 22.0), // nearest but slow
            c("Repsol A-5", "Repsol", 39.97, -4.84, 150.0), // ~1.4 km
            c("Iberdrola Centro", "Iberdrola", 39.98, -4.85, 100.0), // ~2.8 km, avoided
            c("Tesla Talavera", "Tesla", 39.99, -4.86, 250.0), // ~4.2 km
            c("Wenea Polígono", "Wenea", 40.05, -4.90, 150.0), // ~11.7 km, favourite
        )
        var prefs = ChargerPreferences.withNetworkState(ChargerPreferences.Config.EMPTY, "iberdrola", ChargerPreferences.STATE_AVOID, 1L)
        prefs = ChargerPreferences.withNetworkState(prefs, "wenea", ChargerPreferences.STATE_PREFERRED, 2L)

        val got = LowSocAlert.pick(list, here.first, here.second, prefs, max = 2)
        assertEquals(listOf("Repsol A-5", "Wenea Polígono"), got.map { it.charger.name })
        assertTrue(got[1].preferred)

        // Without favourites: the two nearest fast ones.
        val plain = LowSocAlert.pick(list, here.first, here.second, ChargerPreferences.Config.EMPTY, max = 2)
        assertEquals(listOf("Repsol A-5", "Iberdrola Centro"), plain.map { it.charger.name })
    }

    @Test
    fun nothingUsableGivesEmpty() {
        val got = LowSocAlert.pick(listOf(c("Slow", "X", 40.0, -4.0, 11.0)), 40.0, -4.0, ChargerPreferences.Config.EMPTY)
        assertTrue(got.isEmpty())
    }
}
