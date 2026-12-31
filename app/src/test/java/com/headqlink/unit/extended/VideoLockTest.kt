package com.headqlink.unit.extended

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLockTest {
    private fun next(locked: Boolean, speed: Double, gear: Int = 3, enabled: Boolean = true, demo: Boolean = false) =
        VideoLock.next(locked, enabled, demo, speed, gear)

    @Test
    fun `nothing is locked unless the owner turned it on`() {
        assertFalse(next(locked = false, speed = 90.0, enabled = false))
        assertFalse("turning it off opens it at once", next(locked = true, speed = 90.0, enabled = false))
        assertFalse(next(locked = true, speed = 90.0, demo = true))
    }

    @Test
    fun `it closes while driving and stays closed at a red light`() {
        assertFalse(next(locked = false, speed = 4.0))
        assertTrue(next(locked = false, speed = 10.0))
        assertTrue(next(locked = true, speed = 4.0))
        assertTrue("stopped in D is still driving", next(locked = true, speed = 0.0, gear = 3))
        assertTrue("in neutral too", next(locked = true, speed = 0.0, gear = 2))
    }

    @Test
    fun `it opens in P`() {
        assertFalse(next(locked = true, speed = 0.0, gear = 0))
        assertFalse(next(locked = true, speed = Double.NaN, gear = 0))
        assertTrue("a P that comes with speed is a wrong reading", next(locked = true, speed = 40.0, gear = 0))
    }

    @Test
    fun `a car that does not tell its gear opens it when it stops`() {
        assertTrue(next(locked = true, speed = 30.0, gear = -1))
        assertTrue("no data at all: as it was", next(locked = true, speed = Double.NaN, gear = -1))
        assertFalse(next(locked = false, speed = Double.NaN, gear = -1))
        assertFalse(next(locked = true, speed = 0.0, gear = -1))
    }

    @Test
    fun `route planners and charger maps stay`() {
        for (u in listOf(
            "https://abetterrouteplanner.com", "https://abetterrouteplanner.com/?plan_uuid=a|b", "https://www.electromaps.com/mapa",
            "https://chargemap.com/map", "https://de.chargemap.com/map", "https://www.google.com/maps/@40.1,-3.2,15z", "https://maps.google.es/",
            "https://www.google.co.uk/maps", "https://ul.waze.com/live-map",
        )) assertTrue(u, VideoLock.isMapPage(u))
    }

    @Test
    fun `everything else is covered`() {
        for (u in listOf(
            null, "", "about:blank", "https://m.youtube.com/watch?v=1", "https://www.netflix.com/title/1", "https://www.google.com/search?q=maps",
            "https://www.google.com/mapsfake", "https://notwaze.com/", "https://waze.com.example.org/maps", "https://google.com.evil.example/maps",
            "https://m.youtube.com/maps/",
        )) assertFalse("$u", VideoLock.isMapPage(u))
    }
}
