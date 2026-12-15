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

    /** El mapa de Android Auto va pegado arriba y a la derecha: esos bordes no se oscurecen (dejaban una franja). */
    @Test
    fun edgesFlushWithTheScreenAreNotFaded() {
        val e = ClusterEdgeFadeView.edgesInside(640f, 0f, 1920f, 720f, 1920, 720)
        assertEquals(ClusterEdgeFadeView.Edges(left = true, right = false, top = false, bottom = false), e)
    }

    @Test
    fun edgesMovedInsideTheScreenAreFaded() {
        val e = ClusterEdgeFadeView.edgesInside(560f, 25f, 1840f, 695f, 1920, 720)
        assertEquals(ClusterEdgeFadeView.Edges(left = true, right = true, top = true, bottom = true), e)
    }

    @Test
    fun edgesPushedPastTheScreenAreNotFaded() {
        val e = ClusterEdgeFadeView.edgesInside(720f, -25f, 2000f, 695f, 1920, 720)
        assertEquals(ClusterEdgeFadeView.Edges(left = true, right = false, top = false, bottom = true), e)
    }
}
