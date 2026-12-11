package com.headqlink.unit.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** «Mi foto» (#155): el recorte apaisado centrado y el submuestreo al leer fotos grandes de la cámara. */
class OwnCarPhotoTest {
    @Test
    fun portraitPhotoKeepsTheMiddleBand() {
        // 3000×4000 (móvil en vertical) → banda 16:9 de 3000×1688 en el centro.
        assertArrayEquals(intArrayOf(0, 1156, 3000, 1688), OwnCarPhoto.cropRect(3000, 4000))
    }

    @Test
    fun wideLandscapeIsCutAtTheSides() {
        // 4000×1000 (panorámica) → 1778×1000 centrado.
        assertArrayEquals(intArrayOf(1111, 0, 1778, 1000), OwnCarPhoto.cropRect(4000, 1000))
    }

    @Test
    fun alreadyWidescreenIsUntouched() {
        assertArrayEquals(intArrayOf(0, 0, 1920, 1080), OwnCarPhoto.cropRect(1920, 1080))
    }

    @Test
    fun emptyImageDoesNotCrash() {
        assertArrayEquals(intArrayOf(0, 0, 0, 0), OwnCarPhoto.cropRect(0, 0))
    }

    @Test
    fun sampleKeepsTheLongSideAboveTheLimit() {
        assertEquals(1, OwnCarPhoto.sampleFor(4000, 3000))
        assertEquals(2, OwnCarPhoto.sampleFor(8000, 6000))
        assertEquals(4, OwnCarPhoto.sampleFor(12000, 9000))
        assertEquals(1, OwnCarPhoto.sampleFor(800, 600))
    }
}
