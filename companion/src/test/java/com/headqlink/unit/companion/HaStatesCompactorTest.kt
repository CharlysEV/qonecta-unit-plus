package com.headqlink.unit.companion

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #162: the phone trims Home Assistant's state list before sending it to the car over Bluetooth. */
class HaStatesCompactorTest {
    @Test
    fun keepsOnlyWhatTheTilesRead() {
        val big = "x".repeat(5_000)
        val raw = """[
          {"entity_id":"light.salon","state":"on","attributes":{"friendly_name":"Salón","brightness":200,"blob":"$big"},
           "last_changed":"2026-12-11T10:00:00Z","context":{"id":"abc"}},
          {"entity_id":"sensor.solar","state":"3.4","attributes":{"unit_of_measurement":"kW","friendly_name":"Placas"}},
          {"state":"orphan"}
        ]"""
        val out = HaStatesCompactor.compact(raw)
        assertTrue(out.length < raw.length / 5)
        val arr = JSONArray(out)
        assertEquals(2, arr.length())
        val light = arr.getJSONObject(0)
        assertEquals("light.salon", light.getString("entity_id"))
        assertEquals("on", light.getString("state"))
        assertEquals("Salón", light.getJSONObject("attributes").getString("friendly_name"))
        assertFalse(light.getJSONObject("attributes").has("blob"))
        assertFalse(light.has("context"))
        assertEquals("kW", arr.getJSONObject(1).getJSONObject("attributes").getString("unit_of_measurement"))
        // Not a list (an HA error page, say): passed through untouched.
        assertEquals("401: Unauthorized", HaStatesCompactor.compact("401: Unauthorized"))
    }
}
