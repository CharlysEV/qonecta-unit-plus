package com.andrerinas.openheadunit.cluster

import org.junit.Assert.assertEquals
import org.junit.Test

/** #161: el borde difuminado del mapa del cuadro, proporcionado al mapa y con tope. */
class ClusterEdgeFadeTest {
    @Test
    fun fadeIsTwelvePercentOfTheShortSideWithinLimits() {
        assertEquals(86, ClusterEdgeFadeView.fadePx(960, 720))
        assertEquals(24, ClusterEdgeFadeView.fadePx(100, 100))
        assertEquals(120, ClusterEdgeFadeView.fadePx(3000, 2000))
    }
}
