package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaceMathTest {

    @Test fun paceIsTimePerDistance() {
        assertEquals("1:00", PaceMath.format(PaceMath.secondsPerUnit(60.0)))
        assertEquals("0:30", PaceMath.format(PaceMath.secondsPerUnit(120.0)))
        assertEquals("3:00", PaceMath.format(PaceMath.secondsPerUnit(20.0)))
        assertEquals("0:40", PaceMath.format(PaceMath.secondsPerUnit(90.0)))
    }

    @Test fun stoppedShowsADash() {
        assertNull(PaceMath.secondsPerUnit(0.0))
        assertNull(PaceMath.secondsPerUnit(2.9))
        assertNull(PaceMath.secondsPerUnit(Double.NaN))
        assertEquals("—", PaceMath.format(null))
        assertNull(PaceMath.gainSecondsPerUnit(0.0, 10.0))
    }

    @Test fun eachExtraTenSavesLessAtSpeed() {
        assertEquals(60.0, PaceMath.gainSecondsPerUnit(20.0, 10.0)!!, 0.01)   // 3:00 -> 2:00
        assertEquals(12.0, PaceMath.gainSecondsPerUnit(50.0, 10.0)!!, 0.01)   // 1:12 -> 1:00
        assertEquals(2.31, PaceMath.gainSecondsPerUnit(120.0, 10.0)!!, 0.01)
    }
}
