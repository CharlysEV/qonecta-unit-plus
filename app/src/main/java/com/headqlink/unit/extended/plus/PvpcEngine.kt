package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.EvRouteEngine
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

/**
 * Motor puro de tarifas **PVPC España** (Red Eléctrica `apidatos.ree.es`, indicador `1001`, sin clave)
 * y cálculo de ventana óptima de carga barata para el Leapmotor C10, más clima local (`Open-Meteo`).
 */
object PvpcEngine {

    private const val REE_URL = "https://apidatos.ree.es/es/datos/mercados/precios-mercados-tiempo-real"
    private const val ID_PVPC = "1001"
    private val MADRID_TZ: TimeZone = TimeZone.getTimeZone("Europe/Madrid")

    data class HourPrice(val hour: Int, val eurPerKwh: Double)

    data class CheapWindowResult(
        val startHour: Int,
        val hours: Int,
        val avgEurPerKwh: Double,
        val estimatedCostEur: Double,
        val kwhNeeded: Double,
    )

    data class LocalWeather(
        val tempC: Double,
        val feelsLikeC: Double,
        val windKmh: Double,
        val humidityPct: Int,
        val weatherCode: Int,
        val hourlySummary: List<Pair<Int, Double>>,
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

    /**
     * Parsea la respuesta JSON oficial de Red Eléctrica (`included[id=="1001"].attributes.values`),
     * devolviendo las 24 horas del día ordenadas (en €/kWh).
     */
    fun parseReePvpcJson(json: String): List<HourPrice> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val inc = root.optJSONArray("included") ?: return emptyList()
        val map = LinkedHashMap<Int, Double>()
        for (i in 0 until inc.length()) {
            val o = inc.optJSONObject(i) ?: continue
            if (o.optString("id") != ID_PVPC) continue
            val values = o.optJSONObject("attributes")?.optJSONArray("values") ?: continue
            for (k in 0 until values.length()) {
                val item = values.optJSONObject(k) ?: continue
                val mwh = item.optDouble("value", Double.NaN)
                if (mwh.isNaN()) continue
                val dt = item.optString("datetime")
                val hour = extractHour(dt) ?: continue
                if (!map.containsKey(hour)) {
                    map[hour] = mwh / 1000.0
                }
            }
        }
        return map.entries.sortedBy { it.key }.map { HourPrice(it.key, it.value) }
    }

    private fun extractHour(isoDatetime: String): Int? {
        val m = Regex("""T(\d{2}):""").find(isoDatetime) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: return null
        return if (h in 0..23) h else null
    }

    /**
     * Encuentra la franja continua de `hoursNeeded` más barata del día y calcula el coste real en €
     * para cargar el C10 desde `currentSocPct` hasta `targetSocPct` (por defecto 80%) a `wallboxKw` (7,4 kW).
     */
    fun findCheapestChargingWindow(
        prices: List<HourPrice>,
        currentSocPct: Double,
        targetSocPct: Double = 80.0,
        nominalBatteryKwh: Double = 69.9,
        wallboxKw: Double = 7.4,
    ): CheapWindowResult? {
        if (prices.isEmpty()) return null
        val sorted = prices.sortedBy { it.hour }
        val soc = if (currentSocPct.isNaN()) 45.0 else currentSocPct.coerceIn(0.0, 100.0)
        val deltaSoc = max(10.0, targetSocPct - soc)
        val kwhNeeded = (deltaSoc / 100.0) * (if (nominalBatteryKwh.isNaN() || nominalBatteryKwh < 20.0) 69.9 else nominalBatteryKwh) * 1.08
        val hrs = min(sorted.size, max(1, kotlin.math.ceil(kwhNeeded / max(1.0, wallboxKw)).toInt()))

        var bestStartIdx = 0
        var bestAvg = Double.MAX_VALUE
        for (i in 0..(sorted.size - hrs)) {
            var sum = 0.0
            for (j in 0 until hrs) sum += sorted[i + j].eurPerKwh
            val avg = sum / hrs
            if (avg < bestAvg) {
                bestAvg = avg
                bestStartIdx = i
            }
        }
        return CheapWindowResult(
            startHour = sorted[bestStartIdx].hour,
            hours = hrs,
            avgEurPerKwh = bestAvg,
            estimatedCostEur = bestAvg * kwhNeeded,
            kwhNeeded = kwhNeeded,
        )
    }

    /** Descarga en vivo las 24 h del PVPC de hoy desde Red Eléctrica (sin clave). */
    fun fetchTodayPvpc(nowMs: Long = System.currentTimeMillis()): Pair<List<HourPrice>, Boolean> {
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { timeZone = MADRID_TZ }
        val dayStr = dayFmt.format(Date(nowMs))
        val url = "$REE_URL?start_date=${dayStr}T00:00&end_date=${dayStr}T23:59&time_trunc=hour"
        val body = EvRouteEngine.httpGet(url)
        if (body != null) {
            val parsed = parseReePvpcJson(body)
            if (parsed.size >= 12) return parsed to true
        }
        return SAMPLE_PVPC_CURVE to false
    }

    fun currentMadridHour(nowMs: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance(MADRID_TZ).apply { timeInMillis = nowMs }
        return cal.get(Calendar.HOUR_OF_DAY)
    }

    /** Descarga el tiempo actual + próximas 6 horas de Open-Meteo (sin clave). */
    fun fetchLocalWeather(lat: Double, lon: Double): LocalWeather? {
        return try {
            val url = String.format(
                Locale.ROOT,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code&hourly=temperature_2m&forecast_days=1&timezone=auto",
                lat, lon,
            )
            val raw = EvRouteEngine.httpGet(url) ?: return null
            val root = JSONObject(raw)
            val cur = root.optJSONObject("current") ?: return null
            val hourly = root.optJSONObject("hourly")
            val times = hourly?.optJSONArray("time")
            val temps = hourly?.optJSONArray("temperature_2m")
            val curH = currentMadridHour()
            val next = ArrayList<Pair<Int, Double>>()
            if (times != null && temps != null) {
                for (i in 0 until min(times.length(), temps.length())) {
                    val h = extractHour(times.optString(i)) ?: continue
                    if (h >= curH && next.size < 6) {
                        next.add(h to temps.optDouble(i, Double.NaN))
                    }
                }
            }
            LocalWeather(
                tempC = cur.optDouble("temperature_2m", Double.NaN),
                feelsLikeC = cur.optDouble("apparent_temperature", Double.NaN),
                windKmh = cur.optDouble("wind_speed_10m", Double.NaN),
                humidityPct = cur.optInt("relative_humidity_2m", 0),
                weatherCode = cur.optInt("weather_code", 1),
                hourlySummary = next,
            )
        } catch (_: Exception) {
            null
        }
    }

    /** Curva típica española 2.0TD (valle solar/nocturno + puntas de tarde) si no hay red en este instante. */
    val SAMPLE_PVPC_CURVE: List<HourPrice> = listOf(
        HourPrice(0, 0.089), HourPrice(1, 0.078), HourPrice(2, 0.071), HourPrice(3, 0.068),
        HourPrice(4, 0.069), HourPrice(5, 0.074), HourPrice(6, 0.088), HourPrice(7, 0.112),
        HourPrice(8, 0.139), HourPrice(9, 0.145), HourPrice(10, 0.128), HourPrice(11, 0.095),
        HourPrice(12, 0.076), HourPrice(13, 0.064), HourPrice(14, 0.059), HourPrice(15, 0.061),
        HourPrice(16, 0.072), HourPrice(17, 0.098), HourPrice(18, 0.152), HourPrice(19, 0.186),
        HourPrice(20, 0.214), HourPrice(21, 0.198), HourPrice(22, 0.146), HourPrice(23, 0.109),
    )
}
