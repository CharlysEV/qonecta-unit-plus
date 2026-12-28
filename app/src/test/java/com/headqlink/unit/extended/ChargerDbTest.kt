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
    fun ownNetworkIsNotCutFromTheRouteInGermany() {
        // Forum #227: with EnBW as ⭐, the Stuttgart → Köln route showed hardly any of its stations.
        val prefs = com.headqlink.unit.bridge.ChargerPreferences.withNetworkState(
            com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY, "enbw", com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED,
        )
        val route = listOf(
            EvRouteEngine.GeoPoint(48.7758, 9.1829), EvRouteEngine.GeoPoint(49.0069, 8.4037), EvRouteEngine.GeoPoint(49.4875, 8.4660),
            EvRouteEngine.GeoPoint(49.9929, 8.2473), EvRouteEngine.GeoPoint(50.3569, 7.5890), EvRouteEngine.GeoPoint(50.9375, 6.9603),
        )
        val plain = EvRouteEngine.builtInCorridorChargers(route, 370.0, com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY)
        val mine = EvRouteEngine.builtInCorridorChargers(route, 370.0, prefs)
        fun enbw(l: List<EvRouteEngine.ChargerStop>) = l.count { "enbw" in (it.operator + it.name).lowercase() }
        println("EnBW without/with preference: ${enbw(plain)} / ${enbw(mine)}, total ${plain.size} / ${mine.size}")
        assertTrue("EnBW ${enbw(mine)}", enbw(mine) >= 15)
        assertTrue(enbw(mine) > enbw(plain))
        // The rest stay as an alternative, in every stretch of the route.
        assertTrue(mine.size - enbw(mine) >= 10)
        assertTrue(mine.last().distanceAlongKm > 300.0)
        // Without preferences nothing is lost against the old limit.
        assertTrue(plain.size in 10..40)
    }

    private fun german(): List<ChargerDb.Entry> =
        dir.listFiles { f -> f.name.startsWith("d_") }!!.flatMap { f -> f.inputStream().use { ChargerDb.parse(it) } }

    @Test
    fun germanyComesFromTheOfficialRegister() {
        val all = german()
        assertTrue("${all.size}", all.size > 15_000)
        assertTrue(all.all { it.tags.optString("source") == "BNetzA" && it.tags.optString("socket:type2_combo").isNotBlank() })
        // Nothing from OpenStreetMap is left in the middle of Germany (Kassel), nor anything official in Vienna.
        val kassel = JSONObject(ChargerDb.overpassJsonAround(listOf(EvRouteEngine.GeoPoint(51.31, 9.49)), 25.0)).getJSONArray("elements")
        assertTrue(kassel.length() >= 20)
        assertTrue((0 until kassel.length()).all { kassel.getJSONObject(it).getJSONObject("tags").optString("source") == "BNetzA" })
        assertEquals(0, JSONObject(ChargerDb.officialJsonAround(EvRouteEngine.GeoPoint(48.21, 16.37), 25.0)).getJSONArray("elements").length())
        assertTrue("Viena", near(48.21, 16.37, 25.0) >= 10)
        assertTrue("Zúrich", near(47.38, 8.54, 25.0) >= 10)
        assertTrue("Estrasburgo", near(48.57, 7.75, 25.0) >= 10)
    }

    @Test
    fun aStreetOrTownIsNeverTakenForANetwork() {
        // «Nikola-Tesla-Straße» does not make a Supercharger of it.
        val p = com.headqlink.unit.bridge.ChargerPreferences
        val wrong = german().filter { p.detectNetworkId(it.tags.optString("operator"), "") != p.detectNetworkId(it.tags.optString("operator"), it.tags.optString("name")) }
        assertEquals(emptyList<String>(), wrong.map { it.tags.optString("name") })
        val nets = german().mapNotNull { p.detectNetworkId(it.tags.optString("operator"), "") }.groupingBy { it }.eachCount()
        println("German networks: $nets")
        for (n in listOf("enbw", "ewego", "pfalzwerke", "eondrive", "vattenfall", "kaufland", "aldi", "edeka", "mer", "circlek", "teag", "tesla", "ionity", "aral")) {
            assertTrue(n, (nets[n] ?: 0) >= 60)
        }
    }

    @Test
    fun aLongGermanRouteIsStillQuick() {
        // Flensburg → Hamburg → Kassel → Nürnberg → München.
        val route = listOf(
            EvRouteEngine.GeoPoint(54.78, 9.44), EvRouteEngine.GeoPoint(53.55, 9.99), EvRouteEngine.GeoPoint(52.37, 9.73), EvRouteEngine.GeoPoint(51.31, 9.49),
            EvRouteEngine.GeoPoint(49.79, 9.95), EvRouteEngine.GeoPoint(49.45, 11.08), EvRouteEngine.GeoPoint(48.14, 11.58),
        )
        val t = System.nanoTime()
        val found = EvRouteEngine.builtInCorridorChargers(route, 960.0, com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY)
        val ms = (System.nanoTime() - t) / 1_000_000
        println("960 km: ${found.size} chargers in $ms ms")
        assertTrue(found.size >= 30)
        assertTrue("$ms ms", ms < 5_000)
    }

    @Test
    fun nearbyListKeepsTheFastOnesInTheCity() {
        fun stop(i: Int, kw: Double, op: String, lat: Double) = EvRouteEngine.ChargerStop("$op $i", op, lat, 11.0, kw, i * 0.1)
        val slow = (1..60).map { stop(it, 11.0, "Street", 48.0 + it * 0.01) }
        val same = stop(5, 50.0, "OSM", 49.0)
        val official = listOf(stop(5, 150.0, "EnBW", 49.0005), stop(100, 300.0, "IONITY", 49.2))
        val out = EvRouteEngine.nearestOf(slow + same, official)
        assertEquals(22, out.size)
        assertTrue(out.containsAll(official))
        assertTrue(same !in out)
        assertEquals((slow + same).sortedBy { it.distanceAlongKm }.take(40), EvRouteEngine.nearestOf(slow + same, emptyList()))
    }

    @Test
    fun streetPostsWithOnlyType2AreNotFastChargers() {
        fun e(vararg t: Pair<String, String>) = ChargerDb.Entry(48.0, 9.0, JSONObject().apply { t.forEach { put(it.first, it.second) } })
        val all = listOf(
            e("operator" to "EnBW", "socket:type2" to "2"),
            e("operator" to "EnBW"),
            e("operator" to "Stadtwerke", "socket:type2" to "2", "socket:type2_combo" to "1"),
        )
        assertEquals(all.drop(1), ChargerDb.select(all, listOf(EvRouteEngine.GeoPoint(48.0, 9.0)), 5.0, dcOnly = true))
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
