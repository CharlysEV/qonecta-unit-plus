package com.headqlink.unit.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapsBatteryGuardTest {
    /** Plays sessions with a phone and returns the state after each one. */
    private fun play(sessions: Int, start: Int = 0, picture: (offered: Boolean) -> Boolean): List<Int> {
        var state = start
        return List(sessions) {
            val offered = MapsBatteryGuard.mayOffer(state)
            state = MapsBatteryGuard.next(state, offered, picture(offered))
            state
        }
    }

    @Test
    fun `a box that closes because of the sensor connects at the fourth try and stays connected`() {
        assertEquals(listOf(1, 2, 3, 4, 4, 4), play(6) { offered -> !offered })
        assertFalse(MapsBatteryGuard.mayOffer(MapsBatteryGuard.REFUSED))
    }

    @Test
    fun `a phone that takes it never loses it`() {
        assertEquals(listOf(0, 0, 0), play(3) { true })
    }

    @Test
    fun `failures for another reason give the sensor back`() {
        assertEquals(listOf(1, 2, 3, 0, 1), play(5) { false })
        assertTrue(MapsBatteryGuard.mayOffer(0))
    }

    @Test
    fun `a box that says it did not expect it connects at the second try`() {
        val first = MapsBatteryGuard.next(0, offered = true, picture = false, turnedDown = true)
        assertFalse(MapsBatteryGuard.mayOffer(first))
        assertEquals(MapsBatteryGuard.REFUSED, MapsBatteryGuard.next(first, offered = false, picture = true))
    }

    @Test
    fun `an unexpected message only cuts a session that was offered the sensor and has no picture`() {
        MapsBatteryGuard.onIntroduced(false)
        assertFalse(MapsBatteryGuard.onUnexpectedMessage(picture = false))
        MapsBatteryGuard.onIntroduced(true)
        assertFalse(MapsBatteryGuard.onUnexpectedMessage(picture = true))
        assertTrue(MapsBatteryGuard.onUnexpectedMessage(picture = false))
        assertFalse(MapsBatteryGuard.onUnexpectedMessage(picture = false))
        MapsBatteryGuard.onIntroduced(true)
        assertTrue(MapsBatteryGuard.onUnexpectedMessage(picture = false))
    }

    @Test
    fun `one good session forgets the earlier failures`() {
        assertEquals(0, MapsBatteryGuard.next(2, offered = true, picture = true))
    }
}
