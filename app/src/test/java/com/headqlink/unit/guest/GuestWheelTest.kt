package com.headqlink.unit.guest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestWheelTest {
    @Test fun theMiddleIsStillAndTheEndsAreFull() {
        assertEquals(0f, GuestWheel.axis(2f), 0f); assertEquals(0f, GuestWheel.axis(Float.NaN), 0f)
        assertEquals(1f, GuestWheel.axis(140f), 0.001f); assertEquals(-1f, GuestWheel.axis(-300f), 0.001f)
        assertTrue(GuestWheel.axis(50f) in 0.35f..0.5f)
        assertEquals(-GuestWheel.axis(40f), GuestWheel.axis(-40f), 0.0001f)
    }
}
