package com.headqlink.unit.extended

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class ChargerDbTest {

    private val dir = File("src/main/assets/chargers")

    @Before
    fun useAssetFolder() {
        ChargerDb.source = ChargerDb.TileSource { name -> File(dir, name).takeIf { it.exists() }?.inputStream() }
        ChargerDb.resetForTests()
    }

    private fun near(lat: Double, lon: Double, km: Double, dcOnly: Boolean = true) =
        JSONObject(ChargerDb.overpassJsonAround(listOf(EvRouteEngine.GeoPoint(lat, lon)), km, dcOnly))
            .getJSONArray("elements").length()

    @Test
    fun tileKeysCoverTheCircleAcrossTileEdges() {
        // Madrid (40.4, -3.7) con 30 km toca los cuadros 40_-5 y 40_-4.
        val keys = ChargerDb.tileKeys(listOf(EvRouteEngine.GeoPoint(40.4168, -3.7038)), 30.0)
        assertTrue(keys.containsAll(listOf("40_-5", "40_-4")))
        assertEquals(setOf("40_-4"), ChargerDb.tileKeys(listOf(EvRouteEngine.GeoPoint(40.5, -3.5)), 1.0))
    }

    @Test
    fun findsFastChargersInSpainPortugalAndGermany() {
        assertTrue("Madrid", near(40.4168, -3.7038, 30.0) >= 10)
        assertTrue("Talavera", near(39.96, -4.83, 30.0) >= 3)
        assertTrue("Lisboa", near(38.7223, -9.1393, 30.0) >= 10)
        assertTrue("Múnich", near(48.1374, 11.5755, 30.0) >= 10)
        assertTrue("Berlín", near(52.5200, 13.4050, 30.0) >= 10)
    }

    @Test
    fun findsFastChargersInMalaysiaAndSingapore() {
        // Foro #181: fuera de Europa la Guía se quedaba vacía cuando OpenStreetMap no contesta.
        assertTrue("Kuala Lumpur", near(3.1390, 101.6869, 25.0) >= 3)
        assertTrue("Singapur", near(1.3521, 103.8198, 25.0) >= 1)
    }

    @Test
    fun outputIsReadableByTheOverpassParser() {
        val json = ChargerDb.overpassJsonAround(listOf(EvRouteEngine.GeoPoint(40.4168, -3.7038)), 15.0, dcOnly = true)
        val route = listOf(EvRouteEngine.GeoPoint(40.40, -3.75), EvRouteEngine.GeoPoint(40.45, -3.65))
        val parsed = EvRouteEngine.parseOverpassChargers(json, route, 10.0)
        assertTrue("sin cargadores", parsed.isNotEmpty())
        assertTrue(parsed.all { it.powerKw >= 22.0 })
    }
}
