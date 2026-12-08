package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LastChargeTest {
    @Test
    fun chargingOrDoneAndPluggedCounts() {
        assertTrue(LastCharge.charged(charging = true, pluggedIn = true, completed = false))
        assertTrue(LastCharge.charged(charging = false, pluggedIn = true, completed = true))
        assertFalse(LastCharge.charged(charging = false, pluggedIn = true, completed = false))
        assertFalse(LastCharge.charged(charging = false, pluggedIn = false, completed = true))
    }

    @Test
    fun theMarkFollowsTheLatestCharge() {
        val first = LastCharge.next(null, true, 12_000.0, 1_000L)
        assertEquals(LastCharge.Mark(12_000.0, 1_000L), first)
        // Driving (not a charge) and older data keep the mark.
        assertSame(first, LastCharge.next(first, false, 12_150.0, 2_000L))
        assertSame(first, LastCharge.next(first, true, 11_900.0, 500L))
        assertSame(first, LastCharge.next(first, true, Double.NaN, 3_000L))
        assertEquals(LastCharge.Mark(12_150.0, 3_000L), LastCharge.next(first, true, 12_150.0, 3_000L))
        assertNull(LastCharge.next(null, false, 12_000.0, 1_000L))
    }

    @Test
    fun kmSinceTheMark() {
        val m = LastCharge.Mark(12_000.0, 1_000L)
        assertEquals(143.0, LastCharge.kmSince(m, 12_143.0), 0.01)
        assertTrue(LastCharge.kmSince(m, 11_000.0).isNaN()) // another car
        assertTrue(LastCharge.kmSince(null, 12_143.0).isNaN())
    }
}
