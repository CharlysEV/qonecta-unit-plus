package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Foro #110/#135: Unit+ se cerraba al planificar una ruta en pantalla dividida (coerceIn con rango vacío). */
class SafeClampTest {
    @Test
    fun coerceInSafeNeverThrows() {
        // El caso exacto del informe: barra de batería de 25 px de alto -> máximo 4,75 < mínimo 10.
        assertEquals(10f, 11.5f.coerceInSafe(10f, 25f * 0.19f), 0f)
        assertEquals(12f, 12f.coerceInSafe(10f, 20f), 0f)
        assertEquals(20f, 30f.coerceInSafe(10f, 20f), 0f)
        assertEquals(5.0, 1.0.coerceInSafe(5.0, 2.0), 0.0)
        assertEquals(7, 3.coerceInSafe(7, 1))
    }

    @Test
    fun manualStopReachedWithHighBatteryDoesNotCrash() {
        val plan = EvRouteEngine.demoRouteMadridValencia(startSocPct = 100.0)
        val early = EvRouteEngine.ChargerStop("Cargador cercano", "Test", 40.40, -3.65, 150.0, distanceAlongKm = 15.0)
        val sim = EvRouteEngine.simulateBatteryCurve(plan, currentSocPct = 100.0, overrideStops = listOf(early))
        assertEquals(1, sim.stopLegs.size)
        assertTrue(sim.samples.isNotEmpty())
        assertTrue(sim.samples.all { it.socPct <= 100.0 })
    }
}
