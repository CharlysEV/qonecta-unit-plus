package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Test

class WebTextZoomTest {
    @Test
    fun `the button goes through every size and back`() {
        var z = 100
        val seen = List(WebTextZoom.STEPS.size) { z.also { z = WebTextZoom.next(z) } }
        assertEquals(WebTextZoom.STEPS, seen)
        assertEquals(100, z)
    }

    @Test
    fun `a size nobody offers falls back to normal`() {
        assertEquals(100, WebTextZoom.valid(0))
        assertEquals(125, WebTextZoom.next(333))
        assertEquals("A+", WebTextZoom.label(100))
        assertEquals("A 150 %", WebTextZoom.label(150))
    }
}
