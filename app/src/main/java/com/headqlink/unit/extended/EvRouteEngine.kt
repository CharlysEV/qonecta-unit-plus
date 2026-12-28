package com.headqlink.unit.extended

import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motor de rutas EV para **Qonecta Unit+ › Coche › Ruta**:
 * - Cálculo físico puro de energía, pendiente (subida + regeneración en bajada) y % SoC de llegada
 *   usando la batería real del Leapmotor C10 (`SafeLeapBatteryProbe`).
 * - Geocodificación abierta (OpenStreetMap Nominatim), trazado OSRM, perfil altimétrico y clima en destino
 *   (Open-Meteo) y cargadores rápidos en ruta (Overpass OSM). Sin claves ni seguimiento.
 */
object EvRouteEngine {

    private const val USER_AGENT = "QonectaUnitPlus/0.6 (Leapmotor C10 EV Planner)"
    private const val TIMEOUT_MS = 9_000
    private const val LOOKUP_BUDGET_MS = 12_000L
    private const val CHARGER_BUDGET_MS = 15_000L

    /**
     * Route planning used to run every lookup one after another (route, elevation, weather and up to
     * four charger searches on slow public Overpass servers), which added up to about a minute (#110).
     * The independent lookups now run side by side on this pool.
     */
    private val lookupPool: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newCachedThreadPool { r ->
            Thread(r, "EvRouteLookup").apply { isDaemon = true }
        }

    private fun <T> async(block: () -> T): java.util.concurrent.Future<T> = lookupPool.submit(java.util.concurrent.Callable { block() })
    private val OVERPASS_ENDPOINTS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.kumi.systems/api/interpreter",
    )
    private const val DEFAULT_BATTERY_KWH = 81.9
    private const val VEHICLE_MASS_KG = 2050.0
    private const val GRAVITY = 9.81
    private const val DRIVE_EFFICIENCY = 0.87
    private const val REGEN_EFFICIENCY = 0.62

    data class GeoPoint(val lat: Double, val lon: Double, val label: String = "")

    data class ChargerStop(
        val name: String,
        val operator: String,
        val lat: Double,
        val lon: Double,
        val powerKw: Double,
        val distanceAlongKm: Double = 0.0,
    )

    data class DestWeather(
        val tempC: Double,
        val windKmh: Double,
        val weatherCode: Int,
    ) {
        fun emoji(): String = when (weatherCode) {
            0 -> "☀️"
            1, 2 -> "⛅"
            3 -> "☁️"
            45, 48 -> "🌫️"
            in 51..67, in 80..82 -> "🌧️"
            in 71..77, 85, 86 -> "❄️"
            in 95..99 -> "⛈️"
            else -> "🌤️"
        }
    }

    data class RoutePlan(
        val originName: String,
        val destName: String,
        val distanceKm: Double,
        val durationMin: Double,
        val points: List<GeoPoint>,
        val elevationsM: List<Double>,
        val climbM: Double,
        val descentM: Double,
        val startSocPct: Double,
        val arrivalSocPct: Double,
        val estimatedKwh: Double,
        val avgKwhPer100: Double,
        val nominalKwh: Double,
        val recommendedStop: ChargerStop?,
        val chargeMinutesEst: Int,
        val chargers: List<ChargerStop>,
        val weather: DestWeather?,
        val isDemoFallback: Boolean = false,
        val usedFallbackNetwork: Boolean = false,
        val deficitKwh: Double = 0.0,
        val selectedStops: List<ChargerStop> = listOfNotNull(recommendedStop),
        val finalArrivalSocWithStopsPct: Double = arrivalSocPct,
    )

    data class SocSample(
        val km: Double,
        val socPct: Double,
    )

    data class PlannedChargeStop(
        val charger: ChargerStop,
        val arriveSocPct: Double,
        val departSocPct: Double,
        val chargeKwh: Double,
        val chargeMinutes: Int,
        val estCostEur: Double = Double.NaN,
    )

    data class BatteryCurveSimulation(
        val samples: List<SocSample>,
        val stopLegs: List<PlannedChargeStop>,
        val finalArrivalSocPct: Double,
        val directArrivalSocPct: Double,
        val totalChargeMinutes: Int,
        val totalChargeKwh: Double,
        val nextStop: PlannedChargeStop?,
    )

    data class EnergyEstimate(
        val totalKwh: Double,
        val avgKwhPer100: Double,
        val arrivalSocPct: Double,
        val needsChargeStop: Boolean,
        val recommendedChargeMin: Int,
        val deficitKwh: Double = 0.0,
    )

    /**
     * Cálculo puro de consumo EV del Leapmotor C10 con factor de velocidad y desnivel (subida + regen).
     */
    fun estimateEvEnergy(
        distanceKm: Double,
        durationMin: Double,
        climbM: Double,
        descentM: Double,
        startSocPct: Double,
        nominalBatteryKwh: Double = DEFAULT_BATTERY_KWH,
        exteriorTempC: Double = 19.0,
        profile: ChargeLogEngine.VehicleChargeProfile? = null,
    ): EnergyEstimate {
        if (distanceKm <= 0.1) {
            return EnergyEstimate(0.0, 0.0, startSocPct.coerceIn(0.0, 100.0), false, 0)
        }
        val effProfile = profile ?: ChargeLogEngine.detectProfile(
            nominalBatteryKwh,
            isReev = !nominalBatteryKwh.isNaN() && nominalBatteryKwh in 18.0..34.0,
        )
        val batKwh = if (!nominalBatteryKwh.isNaN() && nominalBatteryKwh in 20.0..150.0) {
            nominalBatteryKwh
        } else {
            effProfile.nominalKwh
        }
        val avgSpeed = if (durationMin > 1.0) (distanceKm / (durationMin / 60.0)).coerceIn(30.0, 130.0) else 95.0
        // Consumo base del C10 según velocidad media, escalado al coeficiente oficial WLTP de la variante
        val basePer100 = when {
            avgSpeed <= 60.0 -> 14.8
            avgSpeed <= 95.0 -> 14.8 + (avgSpeed - 60.0) * 0.085
            else -> 17.8 + (avgSpeed - 95.0) * 0.135
        } * effProfile.consumptionFactor
        // Ajuste ligero por frío/calor de bomba de calor
        val tempPenalty = when {
            exteriorTempC.isNaN() -> 1.0
            exteriorTempC < 5.0 -> 1.12
            exteriorTempC < 12.0 -> 1.05
            exteriorTempC > 32.0 -> 1.06
            else -> 1.0
        }
        val flatKwh = (distanceKm / 100.0) * basePer100 * tempPenalty
        val massKg = effProfile.massKg.takeIf { it > 500.0 } ?: VEHICLE_MASS_KG
        // Energía potencial gravitatoria m·g·h en kWh (1 kWh = 3.6e6 J)
        val climbKwh = (massKg * GRAVITY * max(0.0, climbM) / 3_600_000.0) / DRIVE_EFFICIENCY
        val regenKwh = (massKg * GRAVITY * max(0.0, descentM) / 3_600_000.0) * REGEN_EFFICIENCY
        val totalKwh = max(0.5, flatKwh + climbKwh - regenKwh)
        val avgPer100 = (totalKwh / distanceKm) * 100.0
        val usedPct = (totalKwh / batKwh) * 100.0
        val startSoc = if (startSocPct.isNaN()) 80.0 else startSocPct.coerceIn(0.0, 100.0)
        val arrivalSoc = startSoc - usedPct
        val needsStop = arrivalSoc < 15.0
        // Tiempo estimado de parada en DC según la curva oficial de la variante (136 kW medios 800V vs 72 kW Pro 400V)
        val avgChargeKw = effProfile.avgDcChargeKw
        val deficitKwh = if (needsStop) ((20.0 - arrivalSoc) / 100.0) * batKwh else 0.0
        val chargeMin = if (deficitKwh > 0.0) ((deficitKwh / avgChargeKw) * 60.0).roundToInt().coerceIn(8, 55) else 0

        return EnergyEstimate(
            totalKwh = totalKwh,
            avgKwhPer100 = avgPer100,
            arrivalSocPct = arrivalSoc.coerceIn(-40.0, 100.0),
            needsChargeStop = needsStop,
            recommendedChargeMin = chargeMin,
            deficitKwh = deficitKwh,
        )
    }

    /** Construye el JSON que entiende `assets/route_map.html` (`window.setRouteData(...)`). */
    fun toMapJson(plan: RoutePlan): String {
        val root = JSONObject()
        root.put("originName", plan.originName)
        root.put("destName", plan.destName)
        val ptsArr = JSONArray()
        for (p in plan.points) {
            ptsArr.put(JSONArray().put(p.lat).put(p.lon))
        }
        root.put("points", ptsArr)

        if (plan.elevationsM.size == plan.points.size && plan.points.size >= 2) {
            val slopes = JSONArray()
            for (i in 0 until plan.points.size - 1) {
                val segKm = haversineKm(plan.points[i].lat, plan.points[i].lon, plan.points[i + 1].lat, plan.points[i + 1].lon)
                val dz = plan.elevationsM[i + 1] - plan.elevationsM[i]
                val gradePct = if (segKm > 0.05) (dz / (segKm * 1000.0)) * 100.0 else 0.0
                slopes.put(gradePct)
            }
            root.put("slopes", slopes)
        }

        val chgArr = JSONArray()
        val selectedKeys = plan.selectedStops.map { "${it.name}|${(it.distanceAlongKm).roundToInt()}" }.toSet()
        for (c in (plan.selectedStops + plan.chargers).distinctBy { "${it.name}|${(it.lat * 1000).roundToInt()},${(it.lon * 1000).roundToInt()}" }.take(14)) {
            val isSel = "${c.name}|${c.distanceAlongKm.roundToInt()}" in selectedKeys
            chgArr.put(
                JSONObject()
                    .put("name", c.name)
                    .put("operator", c.operator)
                    .put("lat", c.lat)
                    .put("lon", c.lon)
                    .put("kw", c.powerKw)
                    .put("selected", isSel),
            )
        }
        root.put("chargers", chgArr)
        return root.toString()
    }

    /** Busca una dirección o ciudad con Nominatim (OpenStreetMap). Ejecutar en hilo secundario. */
    fun geocode(query: String): GeoPoint? = geocodeList(query, limit = 1).firstOrNull()

    /**
     * Search box of the Ruta tab: up to [limit] places, nearest-first when [near] is known.
     *
     * Photon (OpenStreetMap, komoot) first, biased to where the car is: plain Nominatim had no position
     * nor country, so «talavera» listed Lleida, the Philippines and Peru before Talavera de la Reina, and
     * streets such as «calle entrada barrio de san juan 1» or «calle albares de la ribera 3» gave nothing
     * (06/12/2026, in the car). Nominatim, also biased, fills in when Photon has nothing.
     */
    fun geocodeList(query: String, limit: Int = 5, near: GeoPoint? = null): List<GeoPoint> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        val n = limit.coerceIn(1, 8)
        val q = URLEncoder.encode(clean, "UTF-8")
        val out = ArrayList<GeoPoint>(n)
        fun addUnique(pt: GeoPoint) {
            if (out.size >= n) return
            if (out.any { it.label.equals(pt.label, ignoreCase = true) && abs(it.lat - pt.lat) < 0.01 && abs(it.lon - pt.lon) < 0.01 }) return
            out.add(pt)
        }

        val bias = near?.let { String.format(Locale.ROOT, "&lat=%.5f&lon=%.5f", it.lat, it.lon) }.orEmpty()
        httpGet("https://photon.komoot.io/api/?q=$q&limit=$n$bias")?.let { body ->
            GeocodeParse.photon(body).map { GeoPoint(it.lat, it.lon, it.label) }.forEach(::addUnique)
        }
        if (out.size < n) {
            val box = near?.let {
                String.format(Locale.ROOT, "&viewbox=%.4f,%.4f,%.4f,%.4f", it.lon - 1.5, it.lat + 1.5, it.lon + 1.5, it.lat - 1.5)
            }.orEmpty()
            httpGet("https://nominatim.openstreetmap.org/search?format=json&limit=$n$box&q=$q")?.let { body ->
                parseNominatim(body, clean).forEach(::addUnique)
            }
        }
        // Si hay resultados a menos de 1500 km del coche, los de otros continentes
        // (Costa Rica, México…) solo estorban: se quitan.
        if (near != null) {
            val close = out.filter { haversineKm(near.lat, near.lon, it.lat, it.lon) <= 1500.0 }
            if (close.isNotEmpty()) return close
        }
        return out
    }

    private fun parseNominatim(body: String, fallbackLabel: String): List<GeoPoint> {
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val out = ArrayList<GeoPoint>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optString("lat").toDoubleOrNull() ?: continue
            val lon = o.optString("lon").toDoubleOrNull() ?: continue
            val parts = o.optString("display_name", fallbackLabel).split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val display = parts.take(3).joinToString(", ").ifEmpty { fallbackLabel }
            out.add(GeoPoint(lat, lon, display))
        }
        return out
    }

    // ==================== Several stops in a row (06/12/2026) ====================

    data class MultiLeg(
        val name: String,
        val distanceKm: Double,
        val durationMin: Double,
        val kwh: Double,
        val startSocPct: Double,
        /** Can go below 0: it then says how short the battery falls. */
        val arriveSocPct: Double,
        val estimated: Boolean,
    )

    data class MultiStopPlan(val legs: List<MultiLeg>) {
        val totalKm: Double get() = legs.sumOf { it.distanceKm }
        val totalMin: Double get() = legs.sumOf { it.durationMin }
        val finalSocPct: Double get() = legs.lastOrNull()?.arriveSocPct ?: Double.NaN
        /** First stop you don't reach without charging (index), or -1. */
        val firstShortLeg: Int get() = legs.indexOfFirst { it.arriveSocPct < 0.0 }
    }

    /** Battery at the start and end of each leg with no charging in between. */
    fun chainSoc(startSocPct: Double, nominalKwh: Double, legKwh: List<Double>): List<Pair<Double, Double>> {
        val nom = if (!nominalKwh.isNaN() && nominalKwh > 20.0) nominalKwh else DEFAULT_BATTERY_KWH
        var soc = if (startSocPct.isNaN()) 80.0 else startSocPct.coerceIn(0.0, 100.0)
        return legKwh.map { kwh ->
            val start = soc
            soc = start - (kwh / nom) * 100.0
            start to soc
        }
    }

    /**
     * Origin → stop 1 → stop 2 → … one after another: distance, time and the battery you reach
     * each stop with, if you don't charge on the way. Same energy maths as [planRoute] (slopes,
     * speed, temperature) but without the charger search, so it stays quick.
     */
    fun planMultiStop(
        origin: GeoPoint,
        stops: List<GeoPoint>,
        startSocPct: Double,
        nominalKwh: Double,
        exteriorTempC: Double,
        profile: ChargeLogEngine.VehicleChargeProfile? = null,
    ): MultiStopPlan {
        val nodes = listOf(origin) + stops
        // Each leg's route and heights only depend on its two ends, so they all run together.
        val legFs = (1 until nodes.size).map { i ->
            val a = nodes[i - 1]
            val b = nodes[i]
            async {
                val url = String.format(
                    Locale.ROOT,
                    "https://router.project-osrm.org/route/v1/driving/%.5f,%.5f;%.5f,%.5f?overview=simplified&geometries=geojson",
                    a.lon, a.lat, b.lon, b.lat,
                )
                var distKm = Double.NaN
                var durMin = Double.NaN
                var pts: List<GeoPoint> = emptyList()
                runCatching {
                    val r = JSONObject(httpGet(url) ?: "").optJSONArray("routes")?.optJSONObject(0)
                    if (r != null) {
                        distKm = r.optDouble("distance", Double.NaN) / 1000.0
                        durMin = r.optDouble("duration", Double.NaN) / 60.0
                        val coords = r.optJSONObject("geometry")?.optJSONArray("coordinates")
                        val raw = ArrayList<GeoPoint>()
                        if (coords != null) for (k in 0 until coords.length()) {
                            val c = coords.getJSONArray(k)
                            raw.add(GeoPoint(c.getDouble(1), c.getDouble(0)))
                        }
                        pts = downsample(raw, 48)
                    }
                }
                val estimated = distKm.isNaN() || distKm <= 0.0
                if (estimated) {
                    distKm = haversineKm(a.lat, a.lon, b.lat, b.lon) * 1.18
                    durMin = (distKm / 92.0) * 60.0
                    pts = interpolatePoints(a, b, 24)
                }
                val elev = runCatching { fetchElevations(pts) }.getOrDefault(emptyList())
                var climb = 0.0
                var descent = 0.0
                for (k in 1 until elev.size) {
                    val d = elev[k] - elev[k - 1]
                    if (d > 0) climb += d else descent += -d
                }
                Triple(Triple(distKm, durMin, estimated), climb, descent)
            }
        }
        val ms = java.util.concurrent.TimeUnit.MILLISECONDS
        val started = android.os.SystemClock.elapsedRealtime()
        val raw = legFs.mapIndexed { i, f ->
            val left = (LOOKUP_BUDGET_MS + 8_000L - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(1L)
            runCatching { f.get(left, ms) }.getOrElse {
                f.cancel(true)
                val a = nodes[i]
                val b = nodes[i + 1]
                val d = haversineKm(a.lat, a.lon, b.lat, b.lon) * 1.18
                Triple(Triple(d, (d / 92.0) * 60.0, true), 0.0, 0.0)
            }
        }
        val temp = if (!exteriorTempC.isNaN()) exteriorTempC else 19.0
        val legKwh = raw.map { (route, climb, descent) ->
            estimateEvEnergy(
                distanceKm = route.first,
                durationMin = route.second,
                climbM = climb,
                descentM = descent,
                startSocPct = 100.0,
                nominalBatteryKwh = nominalKwh,
                exteriorTempC = temp,
                profile = profile,
            ).totalKwh
        }
        // Same battery size estimateEvEnergy uses, so the % match the single-route planner.
        val batKwh = nominalKwh.takeIf { !it.isNaN() && it in 20.0..150.0 } ?: profile?.nominalKwh ?: DEFAULT_BATTERY_KWH
        val socs = chainSoc(startSocPct, batKwh, legKwh)
        val legs = raw.mapIndexed { i, (route, _, _) ->
            MultiLeg(
                name = stops[i].label.ifBlank { "#${i + 1}" },
                distanceKm = route.first,
                durationMin = route.second,
                kwh = legKwh[i],
                startSocPct = socs[i].first,
                arriveSocPct = socs[i].second,
                estimated = route.third,
            )
        }
        AppLog.i("[QU-Route] multi-stop: ${legs.size} legs · ${"%.0f".format(Locale.ROOT, legs.sumOf { it.distanceKm })} km · final ${"%.0f".format(Locale.ROOT, socs.lastOrNull()?.second ?: Double.NaN)}% in ${android.os.SystemClock.elapsedRealtime() - started} ms")
        return MultiStopPlan(legs)
    }

    /** Planifica una ruta EV real (OSRM + Open-Meteo elevación/clima + Overpass cargadores DC). */
    fun planRoute(
        origin: GeoPoint,
        dest: GeoPoint,
        startSocPct: Double,
        nominalKwh: Double,
        exteriorTempC: Double,
        profile: ChargeLogEngine.VehicleChargeProfile? = null,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
    ): RoutePlan {
        // 1. OSRM routing
        val osrmUrl = String.format(
            Locale.ROOT,
            "https://router.project-osrm.org/route/v1/driving/%.5f,%.5f;%.5f,%.5f?overview=simplified&geometries=geojson",
            origin.lon, origin.lat, dest.lon, dest.lat,
        )
        val osrmRaw = httpGet(osrmUrl)
        val distanceKm: Double
        val durationMin: Double
        val points: List<GeoPoint>
        var fallback = false

        if (osrmRaw != null) {
            val root = JSONObject(osrmRaw)
            val routes = root.optJSONArray("routes")
            if (routes != null && routes.length() > 0) {
                val r = routes.getJSONObject(0)
                distanceKm = r.optDouble("distance", 0.0) / 1000.0
                durationMin = r.optDouble("duration", 0.0) / 60.0
                val coords = r.optJSONObject("geometry")?.optJSONArray("coordinates")
                val rawPts = ArrayList<GeoPoint>()
                if (coords != null) {
                    for (i in 0 until coords.length()) {
                        val c = coords.getJSONArray(i)
                        rawPts.add(GeoPoint(c.getDouble(1), c.getDouble(0)))
                    }
                }
                points = downsample(rawPts, 48)
            } else {
                fallback = true
                distanceKm = haversineKm(origin.lat, origin.lon, dest.lat, dest.lon) * 1.18
                durationMin = (distanceKm / 92.0) * 60.0
                points = interpolatePoints(origin, dest, 24)
            }
        } else {
            fallback = true
            distanceKm = haversineKm(origin.lat, origin.lon, dest.lat, dest.lon) * 1.18
            durationMin = (distanceKm / 92.0) * 60.0
            points = interpolatePoints(origin, dest, 24)
        }

        // 2-3 and 5 depend only on the route shape, so they run in parallel.
        val elevationsF = async { fetchElevations(points) }
        val weatherF = async { fetchDestWeather(dest.lat, dest.lon) }
        val chargersF = async { fetchCorridorChargers(points, distanceKm, chargerPrefs) }

        // 2. Elevación en ruta (Open-Meteo Elevation API, hasta 48 puntos)
        val lookupsStartedMs = android.os.SystemClock.elapsedRealtime()
        fun remainingMs(budgetMs: Long) = (budgetMs - (android.os.SystemClock.elapsedRealtime() - lookupsStartedMs)).coerceAtLeast(1L)
        val ms = java.util.concurrent.TimeUnit.MILLISECONDS
        val elevations = runCatching { elevationsF.get(remainingMs(LOOKUP_BUDGET_MS), ms) }.getOrDefault(emptyList())
        var climb = 0.0
        var descent = 0.0
        for (i in 1 until elevations.size) {
            val d = elevations[i] - elevations[i - 1]
            if (d > 0) climb += d else descent += -d
        }

        // 3. Clima en destino (Open-Meteo Forecast)
        val weather = runCatching { weatherF.get(remainingMs(LOOKUP_BUDGET_MS), ms) }.getOrNull()

        // 4. Energía EV real del C10
        val energy = estimateEvEnergy(
            distanceKm = distanceKm,
            durationMin = durationMin,
            climbM = climb,
            descentM = descent,
            startSocPct = startSocPct,
            nominalBatteryKwh = nominalKwh,
            exteriorTempC = if (!exteriorTempC.isNaN()) exteriorTempC else (weather?.tempC ?: 19.0),
            profile = profile,
        )

        // 5. Cargadores rápidos repartidos a lo largo de la ruta (1-4 ventanas según distancia)
        // Public Overpass servers are often slow or down; past the budget the plan goes out with the
        // estimated stops planAutoStops already falls back to, instead of keeping the driver waiting.
        val chargers = runCatching { chargersF.get(remainingMs(CHARGER_BUDGET_MS), ms) }.getOrElse {
            chargersF.cancel(true)
            AppLog.w("[QU-Route] charger search gave up after ${CHARGER_BUDGET_MS} ms: ${it.javaClass.simpleName}")
            builtInCorridorChargers(points, distanceKm, chargerPrefs)
        }
        AppLog.i("[QU-Route] lookups done in ${android.os.SystemClock.elapsedRealtime() - lookupsStartedMs} ms · ${"%.0f".format(Locale.ROOT, distanceKm)} km · chargers=${chargers.size} · elevation=${elevations.size} · weather=${weather != null}")
        val nomBat = if (!nominalKwh.isNaN() && nominalKwh > 20.0) nominalKwh else DEFAULT_BATTERY_KWH
        val cleanStartSoc = if (startSocPct.isNaN()) 80.0 else startSocPct.coerceIn(0.0, 100.0)
        val usedPctTotal = (energy.totalKwh / nomBat) * 100.0

        val (selectedStops, usedFallback) = if (energy.needsChargeStop) {
            planAutoStops(
                points = points,
                elevationsM = elevations,
                distanceKm = distanceKm,
                startSocPct = cleanStartSoc,
                usedPctTotal = usedPctTotal,
                chargers = chargers,
                chargerPrefs = chargerPrefs,
            )
        } else {
            emptyList<ChargerStop>() to false
        }

        val basePlan = RoutePlan(
            originName = origin.label.ifEmpty { com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_current_position) },
            destName = dest.label.ifEmpty { "Destino" },
            distanceKm = distanceKm,
            durationMin = durationMin,
            points = points,
            elevationsM = elevations,
            climbM = climb,
            descentM = descent,
            startSocPct = cleanStartSoc,
            arrivalSocPct = energy.arrivalSocPct,
            estimatedKwh = energy.totalKwh,
            avgKwhPer100 = energy.avgKwhPer100,
            nominalKwh = nomBat,
            recommendedStop = selectedStops.firstOrNull(),
            chargeMinutesEst = energy.recommendedChargeMin,
            chargers = chargers,
            weather = weather,
            isDemoFallback = fallback,
            usedFallbackNetwork = usedFallback,
            deficitKwh = energy.deficitKwh,
            selectedStops = selectedStops,
            finalArrivalSocWithStopsPct = energy.arrivalSocPct,
        )
        return recomputeWithSelectedStops(basePlan, selectedStops, chargerPrefs)
    }

    /**
     * Construye el perfil acumulado de caída de SoC (%) ponderado por pendiente de elevación
     * para compartir exactamente la misma física entre [planAutoStops] y [simulateBatteryCurve].
     */
    private fun buildCumulativeDrop(
        pointCount: Int,
        elevationsM: List<Double>,
        totalKm: Double,
        usedPctTotal: Double,
    ): DoubleArray {
        val hasElev = elevationsM.size == pointCount && pointCount >= 2
        val rawCumulDrop = DoubleArray(if (hasElev) elevationsM.size else 2)
        if (hasElev) {
            val weights = DoubleArray(elevationsM.size - 1)
            val segKm = max(0.05, totalKm / (elevationsM.size - 1))
            var sumW = 0.0
            for (i in 1 until elevationsM.size) {
                val gradePct = ((elevationsM[i] - elevationsM[i - 1]) / (segKm * 1000.0)) * 100.0
                val w = (1.0 + gradePct * 0.09).coerceIn(0.45, 1.85)
                weights[i - 1] = w
                sumW += w
            }
            var acc = 0.0
            rawCumulDrop[0] = 0.0
            for (i in 1 until elevationsM.size) {
                acc += if (sumW > 0.0) (weights[i - 1] / sumW) * usedPctTotal else usedPctTotal / (elevationsM.size - 1)
                rawCumulDrop[i] = acc
            }
        } else {
            rawCumulDrop[0] = 0.0
            rawCumulDrop[1] = usedPctTotal
        }
        return rawCumulDrop
    }

    private fun cumulativeDropAtKm(rawCumulDrop: DoubleArray, totalKm: Double, km: Double): Double {
        val f = (km / max(0.5, totalKm)).coerceIn(0.0, 1.0)
        val last = rawCumulDrop.lastIndex
        val pos = f * last
        val i0 = pos.toInt().coerceIn(0, last)
        val i1 = (i0 + 1).coerceAtMost(last)
        val frac = pos - i0
        return rawCumulDrop[i0] + (rawCumulDrop[i1] - rawCumulDrop[i0]) * frac
    }

    /**
     * Planificador iterativo multi-parada puro: encadena hasta [maxStops] paradas (reales si hay
     * en el corredor o puntos estimados si Overpass no devolvió resultados) hasta garantizar que
     * la llegada al destino sea >= [targetArrivalSocPct].
     */
    fun planAutoStops(
        points: List<GeoPoint>,
        elevationsM: List<Double>,
        distanceKm: Double,
        startSocPct: Double,
        usedPctTotal: Double,
        chargers: List<ChargerStop>,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
        targetArrivalSocPct: Double = 15.0,
        minStopArrivalSocPct: Double = 14.0,
        maxStops: Int = 5,
    ): Pair<List<ChargerStop>, Boolean> {
        val totalKm = max(1.0, distanceKm)
        if (usedPctTotal <= 0.1) return emptyList<ChargerStop>() to false
        val cleanStartSoc = if (startSocPct.isNaN()) 80.0 else startSocPct.coerceIn(0.0, 100.0)
        val rawCumulDrop = buildCumulativeDrop(points.size, elevationsM, totalKm, usedPctTotal)
        fun dropBetween(kmA: Double, kmB: Double): Double =
            (cumulativeDropAtKm(rawCumulDrop, totalKm, kmB) - cumulativeDropAtKm(rawCumulDrop, totalKm, kmA)).coerceAtLeast(0.0)

        fun maxReachKmFrom(fromKm: Double, fromSoc: Double, floorSoc: Double): Double {
            val fullDrop = dropBetween(fromKm, totalKm)
            if (fromSoc - fullDrop >= floorSoc) return totalKm
            var lo = fromKm
            var hi = totalKm
            repeat(18) {
                val mid = (lo + hi) * 0.5
                if (fromSoc - dropBetween(fromKm, mid) >= floorSoc) lo = mid else hi = mid
            }
            return lo
        }

        val chosen = mutableListOf<ChargerStop>()
        var usedFallback = false
        var cursorKm = 0.0
        var cursorSoc = cleanStartSoc

        while (cursorSoc - dropBetween(cursorKm, totalKm) < targetArrivalSocPct &&
            chosen.size < maxStops &&
            totalKm - cursorKm > 25.0
        ) {
            val stopFloor = if (cursorSoc <= minStopArrivalSocPct + 4.0) 6.0 else minStopArrivalSocPct
            val maxReachKm = maxReachKmFrom(cursorKm, cursorSoc, stopFloor)
            val maxKm = min(maxReachKm, totalKm - 15.0).coerceAtLeast((cursorKm + 15.0).coerceAtMost(totalKm - 5.0))
            if (maxKm <= cursorKm + 5.0) break

            val span = (maxKm - cursorKm).coerceAtLeast(15.0)
            val stillNeedsMoreStops = 85.0 - dropBetween(maxKm, totalKm) < targetArrivalSocPct
            val minFrac = if (stillNeedsMoreStops) 0.52 else 0.42
            val minKm = (cursorKm + span * minFrac).coerceAtMost(maxKm - 5.0)

            val chosenKeys = chosen.map { "${it.name}|${it.distanceAlongKm.roundToInt()}" }.toSet()
            val available = chargers.filterNot { "${it.name}|${it.distanceAlongKm.roundToInt()}" in chosenKeys }
            val inPreferredWindow = available.filter { it.distanceAlongKm in minKm..maxKm }
            val inBroadWindow = if (inPreferredWindow.isNotEmpty()) {
                inPreferredWindow
            } else {
                val relaxedMin = (cursorKm + span * 0.25).coerceAtMost(maxKm - 4.0)
                available.filter { it.distanceAlongKm in relaxedMin..maxKm }
            }

            val picked: ChargerStop = if (inBroadWindow.isNotEmpty()) {
                val ranked = com.headqlink.unit.bridge.ChargerPreferences.rankAndSelect(
                    items = inBroadWindow,
                    config = chargerPrefs,
                    latOf = { it.lat },
                    lonOf = { it.lon },
                    kwOf = { it.powerKw },
                    opOf = { it.operator },
                    nameOf = { it.name },
                )
                usedFallback = usedFallback || ranked.usedFallback
                ranked.selected ?: inBroadWindow.maxByOrNull { it.powerKw }!!
            } else {
                val targetKm = min(cursorKm + span * 0.82, totalKm - 20.0)
                    .coerceAtLeast((cursorKm + min(20.0, span * 0.6)).coerceAtMost(maxKm))
                val frac = (targetKm / totalKm).coerceIn(0.05, 0.95)
                val pt = if (points.isNotEmpty()) {
                    points[((points.size - 1) * frac).roundToInt().coerceIn(0, points.lastIndex)]
                } else {
                    GeoPoint(0.0, 0.0)
                }
                ChargerStop(
                    name = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_route_fast_charger, targetKm.roundToInt().toString()),
                    operator = "CCS 2 · Alta potencia",
                    lat = pt.lat,
                    lon = pt.lon,
                    powerKw = 150.0,
                    distanceAlongKm = targetKm,
                )
            }

            chosen.add(picked)
            val arriveSoc = cursorSoc - dropBetween(cursorKm, picked.distanceAlongKm)
            val dropToEnd = dropBetween(picked.distanceAlongKm, totalKm)
            val departSoc = if (85.0 - dropToEnd >= targetArrivalSocPct) {
                (dropToEnd + 18.0).coerceIn(min(max(arriveSoc + 12.0, 45.0), 85.0), 85.0)
            } else {
                val nextShortHorizon = dropBetween(picked.distanceAlongKm, min(totalKm, picked.distanceAlongKm + 220.0))
                if (85.0 - nextShortHorizon < minStopArrivalSocPct) 90.0 else 85.0
            }
            cursorKm = picked.distanceAlongKm
            cursorSoc = max(arriveSoc, departSoc)
        }
        return chosen to usedFallback
    }

    /**
     * Lo que costaría una parada: con el precio que el usuario puso a esa red, ese; si no, el precio ad hoc publicado
     * (solo Alemania, [AdHocPrices]: €/kWh, €/min y lo fijo por carga); si no, el precio de referencia.
     */
    internal fun stopCostEur(
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config,
        stop: ChargerStop,
        chargeKwh: Double,
        chargeMin: Int,
        priceKwh: Double,
    ): Double {
        val netId = com.headqlink.unit.bridge.ChargerPreferences.detectNetworkId(stop.operator, stop.name)
        val custom = netId?.let { chargerPrefs.networkPricesEur[it] }?.takeIf { !it.isNaN() && it > 0.0 }
        if (custom == null) {
            val cost = AdHocPrices.stopCost(adHocPrice(stop), chargeKwh, chargeMin.toDouble())
            if (!cost.isNaN()) return cost
        }
        return chargeKwh * priceKwh
    }

    /** El precio ad hoc de ahora de un cargador (null fuera de Alemania o sin datos). Sin potencia conocida, rápida. */
    fun adHocPrice(c: ChargerStop, nowMs: Long = System.currentTimeMillis()): AdHocPrices.Price? =
        runCatching { AdHocPrices.priceAt(c.lat, c.lon, c.operator, c.name, c.powerKw <= 0.0 || c.powerKw > 22.0, nowMs) }.getOrNull()

    /**
     * Simulación unificada de la curva de batería (% SoC) desde la posición actual (`drivenKm`) y
     * batería actual (`currentSocPct`) hasta el destino pasando por `plan.selectedStops`.
     * Fuente única de verdad para la gráfica, tarjeta `BATERÍA AL LLEGAR` y cartel flotante.
     */
    fun simulateBatteryCurve(
        plan: RoutePlan,
        currentSocPct: Double = plan.startSocPct,
        drivenKm: Double = 0.0,
        fallbackDcEurKwh: Double = 0.42,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
        overrideStops: List<ChargerStop>? = null,
    ): BatteryCurveSimulation {
        val totalKm = max(0.5, plan.distanceKm)
        val startKm = drivenKm.coerceIn(0.0, totalKm)
        val socNow = if (currentSocPct.isNaN()) plan.startSocPct else currentSocPct.coerceIn(0.0, 100.0)
        val batKwh = plan.nominalKwh.takeIf { !it.isNaN() && it > 20.0 } ?: DEFAULT_BATTERY_KWH
        val usedPctTotal = if (plan.estimatedKwh > 0.0) (plan.estimatedKwh / batKwh) * 100.0
        else (plan.startSocPct - plan.arrivalSocPct).coerceAtLeast(0.0)
        val directDropAhead = usedPctTotal * ((totalKm - startKm) / totalKm).coerceIn(0.0, 1.0)
        val directArrival = (socNow - directDropAhead).coerceIn(-40.0, 100.0)

        val maxSimStops = max(com.headqlink.unit.bridge.BridgeConstants.MAX_WAYPOINTS, 5)
        val activeStops = (overrideStops ?: plan.selectedStops)
            .filter { it.distanceAlongKm in (startKm + 1.0)..(totalKm - 1.0) }
            .sortedBy { it.distanceAlongKm }
            .distinctBy { "${it.name}|${it.distanceAlongKm.roundToInt()}" }
            .take(maxSimStops)

        // Construimos pesos de consumo por tramo de elevación normalizados para que el total coincida con usedPctTotal
        val rawCumulDrop = buildCumulativeDrop(plan.points.size, plan.elevationsM, totalKm, usedPctTotal)
        val baseDropAtStart = cumulativeDropAtKm(rawCumulDrop, totalKm, startKm)
        fun dropBetween(kmA: Double, kmB: Double): Double =
            (cumulativeDropAtKm(rawCumulDrop, totalKm, kmB) - cumulativeDropAtKm(rawCumulDrop, totalKm, kmA)).coerceAtLeast(0.0)

        val samples = ArrayList<SocSample>(64)
        val stopLegs = ArrayList<PlannedChargeStop>(activeStops.size)
        var cursorKm = startKm
        var cursorSoc = socNow
        samples.add(SocSample(cursorKm, cursorSoc))

        for (idx in activeStops.indices) {
            val stop = activeStops[idx]
            val stopKm = if (totalKm - cursorKm < 1.0) (cursorKm + totalKm) * 0.5 else stop.distanceAlongKm.coerceIn(cursorKm + 0.5, totalKm - 0.5)
            // Muestras intermedias entre cursorKm y stopKm
            val steps = 6
            for (s in 1 until steps) {
                val kmSample = cursorKm + ((stopKm - cursorKm) * s) / steps
                val socSample = cursorSoc - dropBetween(cursorKm, kmSample)
                samples.add(SocSample(kmSample, socSample))
            }
            val arriveSoc = cursorSoc - dropBetween(cursorKm, stopKm)
            samples.add(SocSample(stopKm, arriveSoc))

            val nextTargetKm = activeStops.getOrNull(idx + 1)?.distanceAlongKm ?: totalKm
            val dropToNext = dropBetween(stopKm, nextTargetKm)
            val capDepart = if (dropToNext + 18.0 > 85.0 && idx < activeStops.lastIndex) 90.0 else 85.0
            val neededDepart = (dropToNext + 18.0).coerceIn(min(max(arriveSoc + 12.0, 45.0), capDepart), capDepart)
            val departSoc = max(arriveSoc, neededDepart)
            val gainedPct = (departSoc - arriveSoc).coerceAtLeast(0.0)
            val chargeKwh = (gainedPct / 100.0) * batKwh
            val effChargeKw = (min(stop.powerKw.coerceAtLeast(50.0), 150.0) * 0.78).coerceAtLeast(35.0)
            val chargeMin = if (chargeKwh > 0.5) ((chargeKwh / effChargeKw) * 60.0).roundToInt().coerceIn(6, 55) else 0
            val priceKwh = com.headqlink.unit.bridge.ChargerPreferences.estimatedPriceEurKwh(
                config = chargerPrefs,
                operator = stop.operator,
                name = stop.name,
                fallbackDcEurKwh = fallbackDcEurKwh,
            )
            stopLegs.add(
                PlannedChargeStop(
                    charger = stop,
                    arriveSocPct = arriveSoc,
                    departSocPct = departSoc,
                    chargeKwh = chargeKwh,
                    chargeMinutes = chargeMin,
                    estCostEur = stopCostEur(chargerPrefs, stop, chargeKwh, chargeMin, priceKwh),
                )
            )
            samples.add(SocSample(stopKm, departSoc))
            cursorKm = stopKm
            cursorSoc = departSoc
        }

        // Tramo final hasta totalKm
        val finalSteps = 10
        for (s in 1..finalSteps) {
            val kmSample = cursorKm + ((totalKm - cursorKm) * s) / finalSteps
            val socSample = cursorSoc - dropBetween(cursorKm, kmSample)
            samples.add(SocSample(kmSample, socSample))
        }
        val finalSoc = (cursorSoc - dropBetween(cursorKm, totalKm)).coerceIn(-40.0, 100.0)
        val totalChargeMin = stopLegs.sumOf { it.chargeMinutes }
        val totalChargeKwh = stopLegs.sumOf { it.chargeKwh }
        val _unused = baseDropAtStart

        return BatteryCurveSimulation(
            samples = samples,
            stopLegs = stopLegs,
            finalArrivalSocPct = finalSoc,
            directArrivalSocPct = directArrival,
            totalChargeMinutes = totalChargeMin,
            totalChargeKwh = totalChargeKwh,
            nextStop = stopLegs.firstOrNull(),
        )
    }

    /** Recalcula los datos agregados de paradas y SoC de llegada de [plan] para la lista [stops] elegida en pantalla. */
    fun recomputeWithSelectedStops(
        plan: RoutePlan,
        stops: List<ChargerStop>,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
        fallbackDcEurKwh: Double = 0.42,
    ): RoutePlan {
        val maxSimStops = max(com.headqlink.unit.bridge.BridgeConstants.MAX_WAYPOINTS, 5)
        val cleanStops = stops
            .sortedBy { it.distanceAlongKm }
            .distinctBy { "${it.name}|${it.distanceAlongKm.roundToInt()}" }
            .take(maxSimStops)
        val sim = simulateBatteryCurve(
            plan = plan,
            currentSocPct = plan.startSocPct,
            drivenKm = 0.0,
            fallbackDcEurKwh = fallbackDcEurKwh,
            chargerPrefs = chargerPrefs,
            overrideStops = cleanStops,
        )
        val first = cleanStops.firstOrNull()
        val usedFallback = if (first != null && chargerPrefs.hasPreferredNetworks) {
            com.headqlink.unit.bridge.ChargerPreferences.effectiveState(
                chargerPrefs, first.lat, first.lon, first.operator, first.name,
            ) != com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED
        } else {
            false
        }
        return plan.copy(
            selectedStops = cleanStops,
            recommendedStop = first,
            chargeMinutesEst = sim.totalChargeMinutes,
            deficitKwh = sim.totalChargeKwh,
            finalArrivalSocWithStopsPct = sim.finalArrivalSocPct,
            usedFallbackNetwork = usedFallback,
        )
    }

    /** Reordena un plan activo en memoria con nuevas preferencias o paradas seleccionadas sin repetir llamadas de red. */
    fun rerankPlan(
        plan: RoutePlan,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config,
        pinnedStop: ChargerStop? = null,
    ): RoutePlan {
        if (pinnedStop != null) {
            return recomputeWithSelectedStops(plan, listOf(pinnedStop), chargerPrefs)
        }
        if (plan.selectedStops.isEmpty() && plan.chargeMinutesEst <= 0) {
            return plan.copy(usedFallbackNetwork = false, finalArrivalSocWithStopsPct = plan.arrivalSocPct)
        }
        val batKwh = plan.nominalKwh.takeIf { !it.isNaN() && it > 20.0 } ?: DEFAULT_BATTERY_KWH
        val usedPctTotal = if (plan.estimatedKwh > 0.0) (plan.estimatedKwh / batKwh) * 100.0
        else (plan.startSocPct - plan.arrivalSocPct).coerceAtLeast(0.0)
        val (chosen, usedFallback) = planAutoStops(
            points = plan.points,
            elevationsM = plan.elevationsM,
            distanceKm = plan.distanceKm,
            startSocPct = plan.startSocPct,
            usedPctTotal = usedPctTotal,
            chargers = plan.chargers,
            chargerPrefs = chargerPrefs,
        )
        return recomputeWithSelectedStops(plan, chosen, chargerPrefs).copy(
            usedFallbackNetwork = usedFallback,
        )
    }

    /** Ruta de demostración instantánea (Madrid → Valencia por la A-3, 356 km) para pruebas/offline. */
    fun demoRouteMadridValencia(
        startSocPct: Double = 82.0,
        nominalKwh: Double = DEFAULT_BATTERY_KWH,
        chargerPrefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
    ): RoutePlan {
        val pts = listOf(
            GeoPoint(40.4168, -3.7038, "Madrid"),
            GeoPoint(40.3012, -3.4418),
            GeoPoint(40.1554, -3.1120),
            GeoPoint(40.0082, -2.7210),
            GeoPoint(39.8490, -2.3560),
            GeoPoint(39.7210, -2.0120),
            GeoPoint(39.5560, -1.5220),
            GeoPoint(39.5035, -1.1025),
            GeoPoint(39.4760, -0.7680),
            GeoPoint(39.4699, -0.3763, "Valencia"),
        )
        val elevs = listOf(667.0, 740.0, 815.0, 795.0, 860.0, 912.0, 810.0, 695.0, 320.0, 15.0)
        var climb = 0.0
        var descent = 0.0
        for (i in 1 until elevs.size) {
            val d = elevs[i] - elevs[i - 1]
            if (d > 0) climb += d else descent += -d
        }
        val energy = estimateEvEnergy(356.0, 228.0, climb, descent, startSocPct.coerceAtLeast(88.0), nominalKwh, 21.0)
        val chargers = listOf(
            ChargerStop("IONITY Honrubia A-3", "IONITY", 39.6132, -2.2814, 350.0, 168.0),
            ChargerStop("Zunder Motilla del Palancar", "Zunder", 39.5612, -1.9110, 180.0, 206.0),
            ChargerStop("Iberdrola Requena A-3", "Iberdrola", 39.4902, -1.1012, 150.0, 286.0),
        )
        val ranked = com.headqlink.unit.bridge.ChargerPreferences.rankAndSelect(
            items = chargers,
            config = chargerPrefs,
            latOf = { it.lat },
            lonOf = { it.lon },
            kwOf = { it.powerKw },
            opOf = { it.operator },
            nameOf = { it.name },
        )
        return RoutePlan(
            originName = "Madrid",
            destName = "Valencia",
            distanceKm = 356.0,
            durationMin = 212.0,
            points = pts,
            elevationsM = elevs,
            climbM = climb,
            descentM = descent,
            startSocPct = startSocPct,
            arrivalSocPct = energy.arrivalSocPct,
            estimatedKwh = energy.totalKwh,
            avgKwhPer100 = energy.avgKwhPer100,
            nominalKwh = nominalKwh,
            recommendedStop = if (energy.needsChargeStop) ranked.selected ?: chargers.first() else null,
            chargeMinutesEst = energy.recommendedChargeMin,
            chargers = chargers,
            weather = DestWeather(tempC = 23.0, windKmh = 14.0, weatherCode = 1),
            isDemoFallback = true,
            usedFallbackNetwork = energy.needsChargeStop && ranked.usedFallback,
            deficitKwh = energy.deficitKwh,
        )
    }

    private fun fetchElevations(points: List<GeoPoint>): List<Double> {
        if (points.isEmpty()) return emptyList()
        return try {
            val lats = points.joinToString(",") { String.format(Locale.ROOT, "%.4f", it.lat) }
            val lons = points.joinToString(",") { String.format(Locale.ROOT, "%.4f", it.lon) }
            val raw = httpGet("https://api.open-meteo.com/v1/elevation?latitude=$lats&longitude=$lons")
            if (raw != null) {
                val arr = JSONObject(raw).optJSONArray("elevation")
                if (arr != null && arr.length() == points.size) {
                    return List(arr.length()) { arr.optDouble(it, 500.0) }
                }
            }
            List(points.size) { 500.0 }
        } catch (_: Exception) {
            List(points.size) { 500.0 }
        }
    }

    private fun fetchDestWeather(lat: Double, lon: Double): DestWeather? {
        return try {
            val url = String.format(
                Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,wind_speed_10m,weather_code",
                lat, lon,
            )
            val raw = httpGet(url) ?: return null
            val cur = JSONObject(raw).optJSONObject("current") ?: return null
            DestWeather(
                tempC = cur.optDouble("temperature_2m", Double.NaN),
                windKmh = cur.optDouble("wind_speed_10m", Double.NaN),
                weatherCode = cur.optInt("weather_code", 1),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun fetchCorridorChargers(
        points: List<GeoPoint>,
        distanceKm: Double,
        prefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
    ): List<ChargerStop> {
        if (points.size < 2) return emptyList()
        // The public servers only return a sample around a few points of the route, so a driver's own
        // network could be missing from it (#227: EnBW in Germany). The built-in list covers it all.
        val builtInF = async { builtInCorridorChargers(points, distanceKm, prefs) }
        val fractions = when {
            distanceKm < 150.0 -> listOf(0.55)
            distanceKm <= 320.0 -> listOf(0.32, 0.68)
            distanceKm <= 520.0 -> listOf(0.24, 0.50, 0.76)
            else -> listOf(0.18, 0.38, 0.58, 0.78)
        }
        val radiusM = when {
            distanceKm < 150.0 -> 20_000
            distanceKm <= 320.0 -> 24_000
            else -> 28_000
        }
        val samplePts = fractions.map { f ->
            val idx = ((points.size - 1) * f).roundToInt().coerceIn(0, points.lastIndex)
            points[idx]
        }

        // Consulta única de unión priorizando cargadores rápidos CCS / grandes redes (nodos, vías y áreas)
        val fastUnion = buildString {
            append("[out:json][timeout:10];(")
            for (pt in samplePts) {
                val latS = String.format(Locale.ROOT, "%.4f", pt.lat)
                val lonS = String.format(Locale.ROOT, "%.4f", pt.lon)
                append("nwr[\"amenity\"=\"charging_station\"][\"socket:type2_combo\"](around:$radiusM,$latS,$lonS);")
                append("nwr[\"amenity\"=\"charging_station\"][\"operator\"~\"IONITY|Tesla|Zunder|Iberdrola|Wenea|Repsol|Endesa|Fastned|Powerdot|Moeve|Cepsa|Allego|Shell|BP|Acciona|Total|EnBW|Aral|Electra|Atlante\",i](around:$radiusM,$latS,$lonS);")
            }
            append(");out center 90;")
        }
        val fastF = async { queryOverpassChargers(fastUnion, points, distanceKm, prefs) }

        // Respaldo amplio por si las estaciones en OSM no tienen etiqueta CCS explícita
        val broadUnion = buildString {
            append("[out:json][timeout:10];(")
            for (pt in samplePts) {
                val latS = String.format(Locale.ROOT, "%.4f", pt.lat)
                val lonS = String.format(Locale.ROOT, "%.4f", pt.lon)
                append("nwr[\"amenity\"=\"charging_station\"](around:$radiusM,$latS,$lonS);")
            }
            append(");out center 60;")
        }
        // The broad fallback starts at the same time instead of after the CCS search has timed out.
        val broadF = async { queryOverpassChargers(broadUnion, points, distanceKm, prefs) }
        val fastChargers = runCatching { fastF.get() }.getOrDefault(emptyList())
        val builtIn = runCatching { builtInF.get() }.getOrDefault(emptyList())
        if (fastChargers.size >= 4) {
            broadF.cancel(true)
            return distributeCorridorChargers(fastChargers + builtIn, distanceKm, prefs)
        }
        val broadChargers = runCatching { broadF.get() }.getOrDefault(emptyList())
        return distributeCorridorChargers(fastChargers + broadChargers + builtIn, distanceKm, prefs)
    }

    /** Fast chargers of the built-in list next to the route. The route points can be tens of km apart, so fill the gaps. */
    internal fun builtInCorridorChargers(
        points: List<GeoPoint>,
        distanceKm: Double,
        prefs: com.headqlink.unit.bridge.ChargerPreferences.Config,
    ): List<ChargerStop> {
        val dense = densify(points, maxGapKm = 6.0)
        val json = ChargerDb.overpassJsonAround(dense, radiusKm = 8.0, dcOnly = true)
        val found = parseOverpassChargers(json, dense, distanceKm, prefs)
        AppLog.i("[QU-Route] ${found.size} chargers from the built-in list")
        return found
    }

    /** The plan with the stations of the networks just marked ⭐, which its list may have left out. Reads files: not for the main thread. */
    fun withOwnNetworks(plan: RoutePlan, prefs: com.headqlink.unit.bridge.ChargerPreferences.Config): RoutePlan =
        if (!prefs.hasPreferredNetworks || plan.points.size < 2) {
            plan
        } else {
            plan.copy(
                chargers = distributeCorridorChargers(
                    plan.chargers + builtInCorridorChargers(plan.points, plan.distanceKm, prefs), plan.distanceKm, prefs,
                ),
            )
        }

    /** Adds points so that no two neighbours are more than [maxGapKm] apart. */
    internal fun densify(points: List<GeoPoint>, maxGapKm: Double): List<GeoPoint> {
        if (points.size < 2) return points
        val out = ArrayList<GeoPoint>(points.size * 2)
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val steps = kotlin.math.ceil(haversineKm(a.lat, a.lon, b.lat, b.lon) / maxGapKm).toInt().coerceIn(1, 200)
            for (k in 0 until steps) {
                val t = k.toDouble() / steps
                out.add(GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
            }
        }
        out.add(points.last())
        return out
    }

    private fun queryOverpassChargers(
        query: String,
        points: List<GeoPoint>,
        distanceKm: Double,
        prefs: com.headqlink.unit.bridge.ChargerPreferences.Config,
    ): List<ChargerStop> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://overpass-api.de/api/interpreter?data=$encoded",
            "https://overpass.kumi.systems/api/interpreter?data=$encoded",
        )
        // Ask both mirrors at once and keep the first non-empty answer; one slow or rate-limited
        // mirror no longer costs its full timeout before the other is tried.
        val done = java.util.concurrent.ExecutorCompletionService<List<ChargerStop>>(lookupPool)
        val pending = endpoints.map { url ->
            done.submit {
                val raw = com.headqlink.unit.bridgehost.UnitHttpBridge.get(urlStr = url, timeoutMs = 12_000)
                if (raw == null) emptyList() else parseOverpassChargers(raw, points, distanceKm, prefs)
            }
        }
        try {
            repeat(pending.size) {
                val parsed = runCatching { done.take().get() }.getOrDefault(emptyList())
                if (parsed.isNotEmpty()) return parsed
            }
        } finally {
            pending.forEach { it.cancel(true) }
        }
        return emptyList()
    }

    /** Puro y testeable: extrae cargadores (nodes + center de ways/relations), los proyecta sobre la ruta y estima kW reales. */
    fun parseOverpassChargers(
        rawJson: String,
        points: List<GeoPoint>,
        distanceKm: Double,
        prefs: com.headqlink.unit.bridge.ChargerPreferences.Config = com.headqlink.unit.bridge.ChargerPreferences.Config.EMPTY,
    ): List<ChargerStop> {
        if (points.size < 2 || rawJson.isBlank()) return emptyList()
        val elems = runCatching { JSONObject(rawJson).optJSONArray("elements") }.getOrNull() ?: return emptyList()
        val cumKm = DoubleArray(points.size)
        for (i in 1 until points.size) {
            cumKm[i] = cumKm[i - 1] + haversineKm(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
        }
        val polyTotal = cumKm.last().coerceAtLeast(0.1)
        val scale = distanceKm / polyTotal

        val all = ArrayList<ChargerStop>(elems.length().coerceAtMost(96))
        for (i in 0 until elems.length()) {
            val el = elems.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val center = el.optJSONObject("center")
            val cLat = el.optDouble("lat", Double.NaN).takeIf { !it.isNaN() }
                ?: center?.optDouble("lat", Double.NaN)
                ?: Double.NaN
            val cLon = el.optDouble("lon", Double.NaN).takeIf { !it.isNaN() }
                ?: center?.optDouble("lon", Double.NaN)
                ?: Double.NaN
            if (cLat.isNaN() || cLon.isNaN()) continue

            var bestIdx = 0
            var bestDist = Double.MAX_VALUE
            for (k in points.indices) {
                val d = haversineKm(cLat, cLon, points[k].lat, points[k].lon)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = k
                }
            }
            if (bestDist > 18.0) continue

            val op = tags.optString("operator", tags.optString("brand", tags.optString("network", com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_charge_point)))).trim()
            val name = tags.optString("name", op.ifEmpty { "Cargador EV" }).trim()
            val kw = parsePowerKw(tags, op, name)
            val realAlongKm = (cumKm[bestIdx] * scale).coerceIn(1.0, max(1.5, distanceKm - 1.0))

            val dupIdx = all.indexOfFirst { haversineKm(it.lat, it.lon, cLat, cLon) < 0.35 }
            val candidate = ChargerStop(name = name, operator = op, lat = cLat, lon = cLon, powerKw = kw, distanceAlongKm = realAlongKm)
            if (dupIdx < 0) {
                all.add(candidate)
            } else if (betterOf(prefs, candidate, all[dupIdx])) {
                all[dupIdx] = candidate
            }
        }
        return distributeCorridorChargers(all, distanceKm, prefs)
    }

    private fun isPreferred(prefs: com.headqlink.unit.bridge.ChargerPreferences.Config, c: ChargerStop): Boolean =
        com.headqlink.unit.bridge.ChargerPreferences.effectiveState(prefs, c.lat, c.lon, c.operator, c.name) == com.headqlink.unit.bridge.ChargerPreferences.STATE_PREFERRED

    /** Two stations side by side: the driver's own network stays, then the more powerful one. */
    private fun betterOf(prefs: com.headqlink.unit.bridge.ChargerPreferences.Config, a: ChargerStop, b: ChargerStop): Boolean {
        val pa = isPreferred(prefs, a)
        return if (pa != isPreferred(prefs, b)) pa else a.powerKw > b.powerKw
    }

    internal fun distributeCorridorChargers(
        items: List<ChargerStop>,
        distanceKm: Double,
        prefs: com.headqlink.unit.bridge.ChargerPreferences.Config,
    ): List<ChargerStop> {
        if (items.isEmpty()) return emptyList()
        val preferred = items.filterTo(HashSet()) { isPreferred(prefs, it) }
        val dedup = ArrayList<ChargerStop>(items.size)
        for (c in items.sortedWith(compareByDescending<ChargerStop> { it in preferred }.thenByDescending { it.powerKw })) {
            if (dedup.none { haversineKm(it.lat, it.lon, c.lat, c.lon) < 0.35 }) {
                dedup.add(c)
            }
        }
        val bucketCount = when {
            distanceKm > 450.0 -> 4
            distanceKm > 200.0 -> 3
            else -> 2
        }
        // Chargers in the town you leave from are no use as a stop on the trip, and a big city
        // filled the whole first stretch with them (Madrid → Barcelona: six at «km 1»).
        val skipStartKm = if (distanceKm > 60.0) min(15.0, distanceKm * 0.1) else 0.0
        val picked = ArrayList<ChargerStop>(40)
        for (b in 0 until bucketCount) {
            val lo = (distanceKm * b) / bucketCount
            val hi = (distanceKm * (b + 1)) / bucketCount
            val candidates = dedup.filter { it.distanceAlongKm >= max(lo, skipStartKm) && it.distanceAlongKm <= hi }
                .sortedByDescending { it.powerKw }
            // The driver's own networks get places of their own: picking only by power left them out (#227).
            val own = ArrayList<ChargerStop>(10)
            for (c in candidates) {
                if (c !in preferred || c.powerKw <= 22.0) continue
                if (own.count { abs(it.distanceAlongKm - c.distanceAlongKm) < 15.0 } >= 3) continue
                own.add(c)
                if (own.size >= 10) break
            }
            picked.addAll(own)
            val inStretch = ArrayList<ChargerStop>(10)
            for (c in candidates) {
                if (c in preferred && c.powerKw > 22.0) continue
                // At most 2 per 15 km, so the list spreads along the route instead of one town.
                if (inStretch.count { abs(it.distanceAlongKm - c.distanceAlongKm) < 15.0 } >= 2) continue
                inStretch.add(c)
                // 10 per stretch (was 6): the full-screen list lets the driver pick among them.
                if (inStretch.size >= 10) break
            }
            picked.addAll(inStretch)
        }
        return picked.distinctBy { "${it.name}|${it.distanceAlongKm.roundToInt()}" }
            .sortedBy { it.distanceAlongKm }
            .take(80)
    }

    fun fetchFastChargersNear(
        lat: Double,
        lon: Double,
        radiusM: Int = 20_000,
        distAlongKm: Double = 0.0,
        dcOnly: Boolean = false,
    ): List<ChargerStop> {
        return try {
            // Enough results to find the nearest ones: Overpass returns an arbitrary subset of the
            // area, so a cap of 18 used to list whatever 18 it picked rather than the closest.
            // dcOnly (low battery warning): only CCS sockets or the big fast networks, so slow
            // street chargers in a town can't fill the list.
            val latS = String.format(Locale.ROOT, "%.5f", lat)
            val lonS = String.format(Locale.ROOT, "%.5f", lon)
            val q = if (dcOnly) {
                "[out:json][timeout:12];(" +
                    "nwr[\"amenity\"=\"charging_station\"][\"socket:type2_combo\"](around:$radiusM,$latS,$lonS);" +
                    "nwr[\"amenity\"=\"charging_station\"][\"operator\"~\"IONITY|Tesla|Zunder|Wenea|Fastned|Powerdot|Moeve|Electra|Atlante|Allego|EnBW|Aral\",i](around:$radiusM,$latS,$lonS);" +
                    ");out center 150;"
            } else {
                "[out:json][timeout:12];nwr[\"amenity\"=\"charging_station\"](around:$radiusM,$latS,$lonS);out center 150;"
            }
            val encoded = URLEncoder.encode(q, "UTF-8")
            // A second public mirror when the main instance is busy, which is what left the guide
            // on its offline reference list.
            val online = OVERPASS_ENDPOINTS.firstNotNullOfOrNull { base -> httpGet("$base?data=$encoded") }
                ?.let { runCatching { JSONObject(it).optJSONArray("elements") }.getOrNull() }
                ?.takeIf { it.length() > 0 }
            // Sin respuesta de Overpass (o vacía): lista interna de Europa. Siempre solo las rápidas:
            // lleva todas las estaciones y en ciudades como Múnich los cargadores lentos de calle
            // llenaban la lista de «rápidos cercanos».
            val elems = online ?: JSONObject(
                ChargerDb.overpassJsonAround(listOf(GeoPoint(lat, lon)), radiusM / 1000.0, dcOnly = true),
            ).optJSONArray("elements") ?: return emptyList()
            val found = nearStops(elems, lat, lon, distAlongKm)
            // In Germany the official register knows about twice the fast chargers OpenStreetMap has (#227).
            val official = if (online == null) emptyList() else JSONObject(ChargerDb.officialJsonAround(GeoPoint(lat, lon), radiusM / 1000.0))
                .optJSONArray("elements")?.let { nearStops(it, lat, lon, distAlongKm) }.orEmpty()
            // Nearest first; the guide's power filters (≥50 / ≥150 kW) narrow it from there.
            nearestOf(found, official)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * The 40 nearest. With [official] stations, those stand in for the same ones of [found], and the fast ones have the
     * 40 places to themselves: in a city the slow street posts would fill them.
     */
    internal fun nearestOf(found: List<ChargerStop>, official: List<ChargerStop>): List<ChargerStop> {
        if (official.isEmpty()) return found.sortedBy { it.distanceAlongKm }.take(40)
        val rest = found.filter { f -> official.none { haversineKm(it.lat, it.lon, f.lat, f.lon) < 0.15 } }
        val (fast, slow) = (official + rest).sortedBy { it.distanceAlongKm }.partition { it.powerKw >= 50.0 }
        return (fast.take(40) + slow.take(20)).sortedBy { it.distanceAlongKm }
    }

    private fun nearStops(elems: org.json.JSONArray, lat: Double, lon: Double, distAlongKm: Double): List<ChargerStop> {
        val out = ArrayList<ChargerStop>()
        for (i in 0 until elems.length()) {
            val el = elems.optJSONObject(i) ?: continue
            val tags = el.optJSONObject("tags") ?: continue
            val center = el.optJSONObject("center")
            val cLat = el.optDouble("lat", Double.NaN).takeIf { !it.isNaN() } ?: center?.optDouble("lat", Double.NaN) ?: Double.NaN
            val cLon = el.optDouble("lon", Double.NaN).takeIf { !it.isNaN() } ?: center?.optDouble("lon", Double.NaN) ?: Double.NaN
            if (cLat.isNaN() || cLon.isNaN()) continue
            val op = tags.optString("operator", tags.optString("brand", com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_charge_point))).trim()
            val name = tags.optString("name", op.ifEmpty { "Cargador EV" }).trim()
            val kw = parsePowerKw(tags, op, name)
            val distKm = if (distAlongKm > 0.0) distAlongKm else haversineKm(lat, lon, cLat, cLon)
            out.add(ChargerStop(name = name, operator = op, lat = cLat, lon = cLon, powerKw = kw, distanceAlongKm = distKm))
        }
        return out
    }

    private fun parsePowerKw(tags: JSONObject, operator: String = "", name: String = ""): Double {
        val dcCandidates = listOf(
            tags.optString("socket:type2_combo:output"),
            tags.optString("socket:ccs:output"),
            tags.optString("socket:chademo:output"),
            tags.optString("output"),
            tags.optString("maxpower"),
            tags.optString("socket:type2:output"),
        )
        for (raw in dcCandidates) {
            val clean = raw.trim()
            if (clean.isEmpty()) continue
            val m = Regex("""(\d+(?:[.,]\d+)?)\s*(kw|kW|KW|w|W)?""").find(clean) ?: continue
            val num = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val kw = if (unit == "w" || (unit.isEmpty() && num >= 1000.0)) num / 1000.0 else num
            if (kw > 1.0) return kw
        }
        val combined = "$operator $name".lowercase(Locale.ROOT)
        val hasCcs = tags.optString("socket:type2_combo").isNotBlank() || tags.optString("socket:ccs").isNotBlank()
        return when {
            // Tesla Destination: cargador lento de hotel o restaurante, no un Supercharger.
            "destination" in combined -> 11.0
            "ionity" in combined -> 350.0
            "fastned" in combined -> 300.0
            "tesla" in combined || "supercharger" in combined -> 250.0
            "zunder" in combined -> 180.0
            listOf("wenea", "iberdrola", "repsol", "endesa", "moeve", "cepsa", "powerdot", "allego", "bp", "shell", "total", "acciona").any { it in combined } ->
                if (hasCcs) 150.0 else 100.0
            hasCcs -> 100.0
            else -> 50.0
        }
    }

    private fun downsample(pts: List<GeoPoint>, maxCount: Int): List<GeoPoint> {
        if (pts.size <= maxCount) return pts
        val out = ArrayList<GeoPoint>(maxCount)
        val step = (pts.size - 1).toDouble() / (maxCount - 1)
        for (i in 0 until maxCount) {
            out.add(pts[(i * step).roundToInt().coerceIn(0, pts.lastIndex)])
        }
        return out
    }

    private fun interpolatePoints(a: GeoPoint, b: GeoPoint, count: Int): List<GeoPoint> {
        val out = ArrayList<GeoPoint>(count)
        for (i in 0 until count) {
            val t = i.toDouble() / (count - 1)
            out.add(GeoPoint(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t))
        }
        return out
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val sinLat = sin(dLat / 2.0)
        val sinLon = sin(dLon / 2.0)
        val a = sinLat * sinLat + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sinLon * sinLon
        return 2.0 * r * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }

    fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap()): String? {
        return com.headqlink.unit.bridgehost.UnitHttpBridge.get(
            urlStr = urlStr,
            headers = headers,
            timeoutMs = TIMEOUT_MS,
        )
    }
}
