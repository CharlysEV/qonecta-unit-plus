package com.andrerinas.openheadunit.cluster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClusterGeometryTest {

    @Test
    fun theC10KeepsItsCalibratedLayout() {
        assertFalse(ClusterGeometry.isShortCluster(720))
        assertEquals(ClusterGeometry.Insets(820, 138, 28, 108), ClusterGeometry.insets720(0, 0, false))
        assertEquals(ClusterGeometry.Insets(700, 113, 148, 133), ClusterGeometry.insets720(-3, -1, false))
        assertEquals(-120f, ClusterGeometry.surfaceShiftX(-3, false, carPlay = false))
        assertEquals(-25f, ClusterGeometry.surfaceShiftY(-1, false, carPlay = false))
        assertEquals(ClusterGeometry.Insets(512, 92, 17, 72), ClusterGeometry.insets480(0, 0, false))
    }

    @Test
    fun onTheB10ThePictureStaysPutSoNoShadowShows() {
        assertTrue(ClusterGeometry.isShortCluster(480))
        for (x in -12..12) {
            assertEquals(0f, ClusterGeometry.surfaceShiftX(x, true, carPlay = false))
            assertEquals(0f, ClusterGeometry.surfaceShiftY(x, true, carPlay = false))
        }
    }

    @Test
    fun onTheB10TheContentIsCentredAndTheArrowsStillMoveIt() {
        val centre = ClusterGeometry.insets720(0, 0, true)
        assertEquals(520, centre.left)
        assertEquals(432, 1280 - centre.left - centre.right)
        assertEquals(420, ClusterGeometry.insets720(-1, 0, true).left)
        assertEquals(620, ClusterGeometry.insets720(1, 0, true).left)
        for (x in -12..12) {
            val i = ClusterGeometry.insets720(x, 0, true)
            assertTrue(i.left >= 16 && i.right >= 16)
            assertEquals(432, 1280 - i.left - i.right)
        }
    }

    @Test
    fun carPlayIsUnchanged() {
        assertEquals(80f - 120f, ClusterGeometry.surfaceShiftX(-3, true, carPlay = true))
        assertEquals(50f, ClusterGeometry.surfaceShiftY(2, true, carPlay = true))
    }
}
