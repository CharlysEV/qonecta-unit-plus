package com.headqlink.unit.extended

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Telegram 11-12: la tarjeta de la ruta sobre Maps volvía a abrirse sola tras minimizarla o cerrarla, porque la ruta se
 * republica en cada 1 % de batería o recálculo. Solo un destino nuevo la vuelve a abrir.
 */
class RouteOverlayKeepTest {
    private fun plan(destLat: Double, destLon: Double, soc: Double = 70.0) = EvRouteEngine.RoutePlan(
        originName = "Madrid",
        destName = "Destino",
        distanceKm = 520.0,
        durationMin = 300.0,
        points = listOf(
            EvRouteEngine.GeoPoint(40.41, -3.70, "Madrid"),
            EvRouteEngine.GeoPoint(destLat, destLon, "Destino"),
        ),
        elevationsM = listOf(650.0, 15.0),
        climbM = 500.0,
        descentM = 1100.0,
        startSocPct = soc,
        arrivalSocPct = 20.0,
        estimatedKwh = 80.0,
        avgKwhPer100 = 17.0,
        nominalKwh = 69.9,
        recommendedStop = null,
        chargeMinutesEst = 0,
        chargers = emptyList(),
        weather = null,
    )

    @After
    fun tearDown() = ActiveEvRouteBus.clear()

    @Test
    fun recalculatingTheSameTripKeepsTheCardMinimisedOrClosed() {
        ActiveEvRouteBus.setPlan(plan(36.72, -4.42))
        ActiveEvRouteBus.setOverlayCollapsed(true)
        ActiveEvRouteBus.dismissOverlay()
        // Un 1 % menos de batería: la misma ruta se vuelve a publicar.
        ActiveEvRouteBus.setPlan(plan(36.72, -4.42, soc = 69.0))
        assertTrue(ActiveEvRouteBus.state.value!!.overlayCollapsed)
        assertTrue(ActiveEvRouteBus.state.value!!.overlayDismissed)
    }

    @Test
    fun aNewDestinationShowsTheCardAgain() {
        ActiveEvRouteBus.setPlan(plan(36.72, -4.42))
        ActiveEvRouteBus.dismissOverlay()
        ActiveEvRouteBus.setPlan(plan(37.39, -5.98))
        assertFalse(ActiveEvRouteBus.state.value!!.overlayDismissed)
        assertFalse(ActiveEvRouteBus.state.value!!.overlayCollapsed)
    }

    @Test
    fun sameTripIsTheSameDestination() {
        assertTrue(ActiveEvRouteBus.sameTrip(plan(36.72, -4.42), plan(36.7210, -4.4210)))
        assertFalse(ActiveEvRouteBus.sameTrip(plan(36.72, -4.42), plan(36.75, -4.42)))
    }
}
