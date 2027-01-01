package com.headqlink.unit.companion.widget

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionWidgetAgeTest {
    private val wall = 1_800_000_000_000L
    private val min = 60_000L

    @Test
    fun `only an old reading is asked again`() {
        assertTrue(WidgetReading.isOld(wall, wall - 5 * min, 100 * min, 0L))
        assertFalse(WidgetReading.isOld(wall, wall - min, 100 * min, 0L))
        assertTrue("never read", WidgetReading.isOld(wall, 0L, 100 * min, 0L))
        assertTrue("clock moved back", WidgetReading.isOld(wall, wall + min, 100 * min, 0L))
    }

    @Test
    fun `a failing account is not asked at every unlock`() {
        assertFalse(WidgetReading.isOld(wall, wall - 60 * min, 100 * min, 99 * min))
        assertTrue(WidgetReading.isOld(wall, wall - 60 * min, 100 * min, 96 * min))
    }
}
