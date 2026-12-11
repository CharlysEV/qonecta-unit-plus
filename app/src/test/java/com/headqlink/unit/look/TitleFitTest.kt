package com.headqlink.unit.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleFitTest {

    @Test
    fun `a title that fits keeps its size`() {
        assertEquals(77f, TitleFit.size(asked = 77f, width = 900f, room = 1700f), 0f)
        assertEquals(77f, TitleFit.size(asked = 77f, width = 1700f, room = 1700f), 0f)
    }

    @Test
    fun `a long title shrinks just enough to fit its line`() {
        val size = TitleFit.size(asked = 100f, width = 2000f, room = 1600f)
        assertTrue(size < 100f)
        // At that size the text is as wide as the line, less a small margin.
        assertTrue(2000f * size / 100f <= 1600f)
        assertTrue(2000f * size / 100f > 1600f * 0.95f)
    }

    @Test
    fun `it never goes below the smallest readable size`() {
        assertEquals(100f * TitleFit.MIN, TitleFit.size(asked = 100f, width = 9000f, room = 1000f), 0.001f)
    }

    @Test
    fun `without a width to fit in it keeps its size`() {
        assertEquals(77f, TitleFit.size(asked = 77f, width = 5000f, room = 0f), 0f)
    }

    @Test
    fun `the same title and line always give the same size`() {
        // What stops the cover from shaking: the size depends only on what is asked, never on the size it had.
        val first = TitleFit.size(asked = 154f, width = 2030f, room = 1913f)
        assertEquals(first, TitleFit.size(asked = 154f, width = 2030f, room = 1913f), 0f)
    }
}
