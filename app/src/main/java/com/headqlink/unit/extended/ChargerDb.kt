package com.headqlink.unit.extended

import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.utils.AppLog
import org.json.JSONObject
import java.io.InputStream
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.floor

/**
 * Lista interna de estaciones de carga de Europa, más Malasia, Singapur y Brunéi (datos de OpenStreetMap, ODbL,
 * © colaboradores de OpenStreetMap), sacada en el PC con tools/extract_chargers.py.
 *
 * Alemania sale del registro oficial (Ladesäulenregister, Bundesnetzagentur.de, CC BY 4.0; foro #227), sacado con
 * tools/build_german_chargers.py: solo las rápidas (CCS) y en ficheros aparte (d_<lat>_<lon>.bin), sin mezclar las dos
 * fuentes: las estaciones alemanas de OpenStreetMap no van en la lista.
 *
 * Es el respaldo cuando los servidores públicos de Overpass no contestan, lo que pasa casi
 * siempre desde que overpass-api.de rechaza las peticiones de apps. Devuelve el mismo JSON
 * que Overpass, así que el resto del código no cambia.
 *
 * Va en cuadros de 1° x 1° (assets/chargers/t_<lat>_<lon>.bin, gzip con extensión .bin
 * porque el empaquetado de Android descomprime los .gz) y solo se abren los cuadros por los
 * que pasa el coche.
 */
object ChargerDb {

    class Entry(val lat: Double, val lon: Double, val tags: JSONObject)

    /** De dónde salen los cuadros: los assets en la app, una carpeta en los tests. */
    fun interface TileSource {
        fun open(name: String): InputStream?
    }

    private val assetSource = TileSource { name ->
        App.instance?.assets?.let { a -> runCatching { a.open("chargers/$name") }.getOrNull() }
    }

    @Volatile var source: TileSource = assetSource

    private const val MAX_TILES = 48
    @Volatile private var index: Set<String>? = null
    private val tiles = object : LinkedHashMap<String, List<Entry>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Entry>>?) = size > MAX_TILES
    }

    /** Puro y testeable: una línea JSON por estación. */
    fun parse(input: InputStream): List<Entry> {
        val out = ArrayList<Entry>(512)
        GZIPInputStream(input).bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
                out.add(Entry(o.optDouble("lat"), o.optDouble("lon"), o.optJSONObject("tags") ?: JSONObject()))
            }
        }
        return out
    }

    private fun index(): Set<String> {
        index?.let { return it }
        val loaded = runCatching {
            source.open("index.txt")?.bufferedReader()?.use { r -> r.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
        }.getOrNull().orEmpty()
        AppLog.i("[QU-Route] built-in charger list: ${loaded.size} tiles")
        if (loaded.isNotEmpty()) index = loaded
        return loaded
    }

    private fun tile(key: String): List<Entry> {
        synchronized(tiles) { tiles[key]?.let { return it } }
        val loaded = listOf("t_$key.bin", "d_$key.bin").flatMap { file ->
            runCatching { source.open(file)?.use { parse(it) } }
                .onFailure { AppLog.w("[QU-Route] charger tile $file not readable: ${it.javaClass.simpleName}") }
                .getOrNull().orEmpty()
        }
        synchronized(tiles) { tiles[key] = loaded }
        return loaded
    }

    /** Claves de los cuadros que tocan un círculo de [radiusKm] alrededor de cada punto. */
    fun tileKeys(points: List<EvRouteEngine.GeoPoint>, radiusKm: Double): Set<String> {
        val keys = LinkedHashSet<String>()
        for (p in points) {
            val dLat = radiusKm / 111.0
            val dLon = radiusKm / (111.0 * cos(Math.toRadians(p.lat)).coerceAtLeast(0.2))
            var la = floor(p.lat - dLat).toInt()
            while (la <= floor(p.lat + dLat).toInt()) {
                var lo = floor(p.lon - dLon).toInt()
                while (lo <= floor(p.lon + dLon).toInt()) {
                    keys.add("${la}_$lo")
                    lo++
                }
                la++
            }
        }
        return keys
    }

    /** Fast chargers of the official German register around a point, in the Overpass format. Empty outside Germany. */
    fun officialJsonAround(point: EvRouteEngine.GeoPoint, radiusKm: Double): String {
        val idx = index()
        val candidates = tileKeys(listOf(point), radiusKm).filter { it in idx }.flatMap { tile(it) }
            .filter { it.tags.optString("source") == OFFICIAL }
        return toOverpassJson(select(candidates, listOf(point), radiusKm))
    }

    private const val OFFICIAL = "BNetzA"

    /** Estaciones a menos de [radiusKm] de alguno de los puntos, con el formato de Overpass. */
    fun overpassJsonAround(points: List<EvRouteEngine.GeoPoint>, radiusKm: Double, dcOnly: Boolean = false): String {
        val idx = index()
        val candidates = tileKeys(points, radiusKm).filter { it in idx }.flatMap { tile(it) }
        return toOverpassJson(select(candidates, points, radiusKm, dcOnly))
    }

    fun select(
        all: List<Entry>,
        points: List<EvRouteEngine.GeoPoint>,
        radiusKm: Double,
        dcOnly: Boolean = false,
    ): List<Entry> {
        if (points.isEmpty()) return emptyList()
        return all.filter { e ->
            (!dcOnly || isDc(e.tags)) && points.any {
                // Descarte barato antes de la distancia exacta.
                Math.abs(it.lat - e.lat) < radiusKm / 100.0 &&
                    EvRouteEngine.haversineKm(it.lat, it.lon, e.lat, e.lon) <= radiusKm
            }
        }
    }

    private val FAST_NETWORKS = Regex(
        // Las mismas redes que el planificador pide a Overpass, más las grandes de Europa: en
        // OSM muchas estaciones no tienen el enchufe apuntado.
        "ionity|tesla|zunder|iberdrola|wenea|repsol|endesa|fastned|powerdot|moeve|cepsa|allego|shell|\\bbp\\b|aral|" +
            "acciona|total|electra|atlante|galp|enbw|ewe go|ewiva|free to x|be charge|dc handal|tnb electron",
        RegexOption.IGNORE_CASE,
    )

    private fun isDc(tags: JSONObject): Boolean =
        listOf("socket:type2_combo", "socket:ccs", "socket:chademo", "socket:tesla_supercharger")
            .any { tags.optString(it).isNotBlank() } ||
            // Only a guess by network when the sockets are not mapped: a street post with just Type 2 is slow.
            tags.optString("socket:type2").isBlank() && tags.optString("socket:type2_cable").isBlank() &&
            FAST_NETWORKS.containsMatchIn(tags.optString("operator") + " " + tags.optString("brand") + " " + tags.optString("name"))

    fun toOverpassJson(list: List<Entry>): String {
        val arr = org.json.JSONArray()
        for (e in list) {
            arr.put(JSONObject().put("type", "node").put("lat", e.lat).put("lon", e.lon).put("tags", e.tags))
        }
        return JSONObject().put("elements", arr).toString()
    }

    /** Para los tests: olvida lo cargado al cambiar de [source]. */
    fun resetForTests() {
        index = null
        synchronized(tiles) { tiles.clear() }
    }
}
