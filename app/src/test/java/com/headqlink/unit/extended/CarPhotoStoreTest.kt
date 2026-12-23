package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPhotoStoreTest {
    @Test
    fun cloudCarTypesBecomeModelKeys() {
        assertEquals("b10", CarPhotoStore.normalize("B10"))
        assertEquals("c10", CarPhotoStore.normalize("C10 REEV"))
        assertEquals("b03x", CarPhotoStore.normalize("B03X"))
        assertEquals("b03x", CarPhotoStore.normalize("b03"))
        assertEquals("t03", CarPhotoStore.normalize("T03"))
        assertEquals("", CarPhotoStore.normalize("A11"))
        assertEquals("", CarPhotoStore.normalize(null))
    }

    @Test
    fun theExactModelWinsOverTheProfile() {
        assertEquals("b05", CarPhotoStore.familyFor("b05", "C10"))
        assertEquals("b10", CarPhotoStore.familyFor("", "B10"))
        assertEquals("c10", CarPhotoStore.familyFor("", ""))
    }

    @Test
    fun onlyTheC10KeepsThe3dUnlessAsked() {
        assertTrue(CarPhotoStore.usePhoto("b05", photoOnC10 = false))
        assertTrue(CarPhotoStore.usePhoto("b10", photoOnC10 = false))
        assertFalse(CarPhotoStore.usePhoto("c10", photoOnC10 = false))
        assertTrue(CarPhotoStore.usePhoto("c10", photoOnC10 = true))
    }

    @Test
    fun theDriversOwnPhotoShowsOnTheC10Too() {
        // «Mía» en Companion (#155): su propia foto se ve también en el C10, aunque no haya pedido la foto oficial.
        assertTrue(CarPhotoStore.usePhoto("c10", photoOnC10 = false, own = true))
        assertTrue(CarPhotoStore.usePhoto("t03", photoOnC10 = false, own = true))
    }

    @Test
    fun turningThePhotoOffInTheCarBringsBackThe3d() {
        // #209: foto propia puesta y el interruptor apagado en el coche: el C10 vuelve al 3D; los demás modelos, foto.
        assertFalse(CarPhotoStore.usePhoto("c10", photoOnC10 = false, own = true, ownOffOnC10 = true))
        assertTrue(CarPhotoStore.usePhoto("c10", photoOnC10 = true, own = true, ownOffOnC10 = false))
        assertTrue(CarPhotoStore.usePhoto("b10", photoOnC10 = false, own = true, ownOffOnC10 = true))
    }

    @Test
    fun theB10PhotoComesInBlackAndSaysItWasChanged() {
        assertEquals("b10_black", CarPhotoStore.photoName("b10", CarPhotoStore.PAINT_BLACK))
        assertEquals("b10", CarPhotoStore.photoName("b10", ""))
        assertEquals("b05", CarPhotoStore.photoName("b05", CarPhotoStore.PAINT_BLACK))
        assertTrue(CarPhotoStore.credit("b10", CarPhotoStore.PAINT_BLACK).endsWith("colour modified"))
        assertFalse(CarPhotoStore.credit("b10").contains("modified"))
        assertTrue(java.io.File("src/main/assets/car_photos/b10_black.webp").isFile)
    }
}
