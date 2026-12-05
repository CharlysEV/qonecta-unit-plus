package com.shilapi.xcertplay.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlaySplitViewAreasTest {
    private fun config(splitW: Int?) = AirPlayConfig(
        deviceName = "t", deviceId = "00:11:22:33:44:55", btMac = "00:11:22:33:44:55", sourceVersion = "950.7.1",
        main = AirPlayDisplayConfig(widthPixels = 2448, heightPixels = 1176, splitViewAreaWidthPixels = splitW),
    )

    @Suppress("UNCHECKED_CAST")
    private fun mainDisplay(info: Map<String, Any?>): Map<String, Any?> =
        (info["displays"] as List<Map<String, Any?>>).first()

    @Test
    fun withoutSplitThereIsOneAreaAsBefore() {
        val d = mainDisplay(AirPlayInfoPlist.build(config(null)))
        assertEquals(1, (d["viewAreas"] as List<*>).size)
        assertFalse(d.containsKey("viewAreaTransitionControl"))
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun splitDeclaresTwoAreasWithTheDockOnTheDriversSide() {
        val d = mainDisplay(AirPlayInfoPlist.build(config(1272)))
        val areas = d["viewAreas"] as List<Map<String, Any?>>
        assertEquals(2, areas.size)
        assertEquals(2448, areas[0]["widthPixels"])
        assertEquals(1272, areas[1]["widthPixels"])
        assertEquals(1176, areas[1]["heightPixels"])
        assertEquals(0, areas[1]["originXPixels"])
        assertTrue(areas.all { it["viewAreaStatusBarEdge"] == 2 })
        assertEquals(true, d["viewAreaTransitionControl"])
        assertEquals(0, d["initialViewArea"])
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun updateViewAreaCommand() {
        val cmd = AirPlayInfoPlist.viewAreaCommand(1, 2)
        assertEquals("updateViewArea", cmd["type"])
        val p = cmd["params"] as Map<String, Any?>
        assertEquals(AirPlayInfoPlist.MAIN_UUID, p["uuid"])
        assertEquals(1, p["viewAreaIndex"])
        assertEquals(listOf(0), p["adjacentViewAreas"])
    }
}
