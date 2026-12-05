package com.headqlink.unit.extended.plus

import android.os.SystemClock
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.SAXParserFactory
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motor en vivo de incidencias de tráfico **DGT España (DATEX II 3.7 abierto, sin clave)**
 * portado de Qonecta+ `DgtTraffic.java`:
 * - Descarga `nap.dgt.es/datex2/v3/dgt/SituationPublication/datex2_v37.xml` (caché de 5 min).
 * - Filtra incidencias reales cercanas a tu posición GPS (para **Guía EV**) o sobre el corredor
 *   de una ruta planificada (para **Coche › Ruta EV**): accidentes, vehículos detenidos (V16),
 *   retenciones, obras y calzadas cortadas.
 */
object PlusDgtTrafficEngine {

    const val DGT_DATEX2_URL = "https://nap.dgt.es/datex2/v3/dgt/SituationPublication/datex2_v37.xml"
    private const val CACHE_TTL_MS = 5 * 60_000L

    enum class Kind(val icon: String, val labelEs: String, val serious: Boolean) {
        ACCIDENT("💥", "Accidente", true),
        VEHICLE_STOPPED("🔺", "Vehículo detenido (V16)", true),
        ROAD_CLOSED("⛔", "Carretera cortada", true),
        CONGESTION("🚗", "Retención", true),
        HAZARD("⚠️", "Obstáculo / Peligro", true),
        ROADWORKS("🚧", "Obras", false),
        LANE_CLOSED("🚧", "Carril cortado", false),
        OTHER("ℹ️", "Incidencia DGT", false),
    }

    data class Incident(
        val id: String,
        val kind: Kind,
        val road: String,
        val km: Double,
        val lat: Double,
        val lon: Double,
    )

    data class NearbyIncident(
        val incident: Incident,
        val distanceKm: Double,
    )

    @Volatile private var cachedList: List<Incident> = emptyList()
    @Volatile private var cachedAtElapsedMs: Long = 0L

    fun classify(details: Set<String>): Kind = when {
        "accident" in details -> Kind.ACCIDENT
        details.any { it in setOf("vehicleObstruction", "vehicleStuck", "brokenDownVehicle", "vehicleOnFire", "abandonedVehicle") } ->
            Kind.VEHICLE_STOPPED
        "roadClosed" in details -> Kind.ROAD_CLOSED
        details.any { it in setOf("slowTraffic", "stationaryTraffic", "queuingTraffic", "heavyTraffic", "abnormalTraffic") } ->
            Kind.CONGESTION
        details.any { it in setOf("objectOnTheRoad", "obstructionOnTheRoad", "animalsOnTheRoad", "rockfalls", "flooding", "forestFire", "smokeHazard") } ->
            Kind.HAZARD
        details.any { it in setOf("roadworks", "roadMaintenance", "newRoadworksLayout") } ->
            Kind.ROADWORKS
        details.any { it in setOf("laneClosures", "carriagewayClosures", "narrowLanes", "lanesDeviated") } ->
            Kind.LANE_CLOSED
        else -> Kind.OTHER
    }

    /** Puro: parsea XML DATEX II 3.7 en streaming SAX (rápido, bajo consumo de RAM, JVM + Android). */
    fun parseDatex2(input: InputStream): List<Incident> {
        val out = ArrayList<Incident>(256)
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val textBuf = StringBuilder(64)
        val details = HashSet<String>()
        var inSituation = false
        var id = ""
        var road = ""
        var km = Double.NaN
        var lat = Double.NaN
        var lon = Double.NaN
        var active = true
        var captureText = false

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val name = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfter(':')
                if (name == "situation") {
                    inSituation = true
                    id = attributes?.getValue("id") ?: ""
                    road = ""
                    km = Double.NaN
                    lat = Double.NaN
                    lon = Double.NaN
                    active = true
                    details.clear()
                    captureText = false
                    return
                }
                if (!inSituation) return
                val xsiType = attributes?.getValue("xsi:type")?.substringAfter(':')
                if (xsiType != null) details.add(xsiType.replaceFirstChar { it.lowercase() })
                captureText = when (name) {
                    "roadName", "roadNumber", "kilometrePoint", "distanceAlong",
                    "latitude", "longitude", "validityStatus",
                    "causeType", "detailedCauseType", "abnormalTrafficType", "roadMaintenanceType",
                    "obstructionType", "vehicleObstructionType", "accidentType",
                    "roadOrCarriagewayOrLaneManagementType" -> true
                    else -> false
                }
                if (captureText) textBuf.setLength(0)
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (inSituation && captureText && ch != null) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = (qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()).substringAfter(':')
                if (inSituation && captureText) {
                    val txt = textBuf.toString().trim()
                    if (txt.isNotEmpty()) {
                        when (name) {
                            "roadName", "roadNumber" -> if (road.isEmpty()) road = txt
                            "kilometrePoint", "distanceAlong" -> if (km.isNaN()) {
                                val v = txt.toDoubleOrNull()
                                if (v != null) km = if (name == "distanceAlong" && v > 5000.0) v / 1000.0 else v
                            }
                            "latitude" -> if (lat.isNaN()) lat = txt.toDoubleOrNull() ?: Double.NaN
                            "longitude" -> if (lon.isNaN()) lon = txt.toDoubleOrNull() ?: Double.NaN
                            "validityStatus" -> if (txt.equals("suspended", true)) active = false
                            "causeType", "detailedCauseType", "abnormalTrafficType", "roadMaintenanceType",
                            "obstructionType", "vehicleObstructionType", "accidentType",
                            "roadOrCarriagewayOrLaneManagementType" -> details.add(txt)
                        }
                    }
                    captureText = false
                    textBuf.setLength(0)
                }
                if (name == "situation" && inSituation) {
                    if (active && !lat.isNaN() && !lon.isNaN() && lat in 27.0..44.5 && lon in -19.0..5.0) {
                        val kind = classify(details)
                        out.add(Incident(id, kind, road.ifEmpty { "Carretera" }, km, lat, lon))
                    }
                    inSituation = false
                }
            }
        }
        factory.newSAXParser().parse(input, handler)
        return out
    }

    /** Descarga (o devuelve caché de 5 min) las incidencias activas de la DGT. */
    fun fetchAll(): List<Incident> {
        val now = SystemClock.elapsedRealtime()
        if (cachedList.isNotEmpty() && (now - cachedAtElapsedMs) < CACHE_TTL_MS) {
            return cachedList
        }
        return runCatching {
            val xmlText = com.headqlink.unit.bridgehost.UnitHttpBridge.get(
                urlStr = DGT_DATEX2_URL,
                timeoutMs = 12_000,
            ) ?: return cachedList
            val parsed = xmlText.byteInputStream(Charsets.UTF_8).use { parseDatex2(it) }
            if (parsed.isNotEmpty()) {
                cachedList = parsed
                cachedAtElapsedMs = now
            }
            parsed
        }.getOrDefault(cachedList)
    }

    /** Incidencias DGT ordenadas por severidad y distancia dentro de [radiusKm]. */
    fun nearby(all: List<Incident>, lat: Double, lon: Double, radiusKm: Double = 45.0, limit: Int = 8): List<NearbyIncident> {
        return all.mapNotNull { inc ->
            val d = haversineKm(lat, lon, inc.lat, inc.lon)
            if (d <= radiusKm) NearbyIncident(inc, d) else null
        }.sortedWith(compareBy<NearbyIncident> { !it.incident.kind.serious }.thenBy { it.distanceKm })
            .take(limit)
    }

    /** Incidencias DGT sobre el corredor de una ruta EV (a <= [corridorKm] de algún vértice). */
    fun alongRoute(all: List<Incident>, poly: List<Pair<Double, Double>>, corridorKm: Double = 2.0, limit: Int = 6): List<Incident> {
        if (poly.isEmpty() || all.isEmpty()) return emptyList()
        val step = (poly.size / 60).coerceAtLeast(1)
        val sampled = ArrayList<Pair<Double, Double>>()
        var i = 0
        while (i < poly.size) {
            sampled.add(poly[i])
            i += step
        }
        if (sampled.last() != poly.last()) sampled.add(poly.last())

        val hits = ArrayList<Incident>()
        for (inc in all) {
            val onCorridor = sampled.any { (ptLat, ptLon) -> haversineKm(ptLat, ptLon, inc.lat, inc.lon) <= corridorKm }
            if (onCorridor) hits.add(inc)
        }
        return hits.sortedBy { !it.kind.serious }.take(limit)
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * r * atan2(sqrt(a), sqrt(1.0 - a))
    }
}
