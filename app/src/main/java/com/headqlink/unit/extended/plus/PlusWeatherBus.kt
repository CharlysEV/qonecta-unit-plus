package com.headqlink.unit.extended.plus

import android.os.SystemClock
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Bus ligero de temperatura exterior local (`Open-Meteo` por GPS real del coche o móvil,
 * nunca ubicación fija por defecto).
 *
 * En el Leapmotor C10 europeo, AutoSDK `tx 40` suele devolver `0.0°C` sin poblar; este bus rellena
 * automáticamente la temperatura exterior en la barra lateral (`63% · -2°`) y en `Coche › Estado`
 * cuando hay coordenadas GPS válidas (NMEA AutoSDK o última ubicación real), con caché de 5 minutos
 * o invalidación si el vehículo se desplaza > ~3 km (`0.03°`).
 */
object PlusWeatherBus {

    private const val TTL_MS = 5 * 60_000L
    private const val MAX_ZONE_DELTA_DEG = 0.03
    private const val LEAPMOTOR_FACTORY_STUB_LAT = 32.0864169
    private val io = Executors.newSingleThreadExecutor()
    private val fetching = AtomicBoolean(false)

    data class LocalWeather(
        val tempC: Double = Double.NaN,
        val emoji: String = "",
        val updatedElapsedMs: Long = 0L,
        val sourceLat: Double = Double.NaN,
        val sourceLon: Double = Double.NaN,
    ) {
        val hasTemp: Boolean get() = !tempC.isNaN()
    }

    private val _weather = MutableStateFlow(LocalWeather())
    val weather: StateFlow<LocalWeather> = _weather.asStateFlow()

    val latestTempC: Double get() = _weather.value.tempC

    fun isValidCoord(lat: Double, lon: Double): Boolean {
        if (lat.isNaN() || lon.isNaN() || lat.isInfinite() || lon.isInfinite()) return false
        if (lat == 0.0 && lon == 0.0) return false
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        // Excluir el stub de fábrica de Leapmotor China (~32.0864)
        if (abs(lat - LEAPMOTOR_FACTORY_STUB_LAT) <= 0.05) return false
        return true
    }

    /** Prioriza GPS NMEA real del coche (AutoSDK) y luego `settings.lastKnownLocation`. Nunca inventa Madrid. */
    fun resolveGpsCoordinates(
        settings: Settings,
        nmeaFix: SafeLeapBatteryProbe.NmeaFix? = SafeLeapBatteryProbe.snapshot.value.nmeaFix,
    ): Pair<Double, Double>? {
        if (nmeaFix != null && isValidCoord(nmeaFix.lat, nmeaFix.lon)) {
            return nmeaFix.lat to nmeaFix.lon
        }
        val loc = settings.lastKnownLocation
        if (isValidCoord(loc.latitude, loc.longitude)) {
            return loc.latitude to loc.longitude
        }
        return null
    }

    fun normalizeTempC(tempC: Double): Double =
        if (abs(tempC) < 0.05) 0.0 else tempC

    fun publish(
        tempC: Double,
        emoji: String = "",
        sourceLat: Double = Double.NaN,
        sourceLon: Double = Double.NaN,
    ) {
        if (tempC.isNaN() || tempC.isInfinite()) return
        _weather.value = LocalWeather(
            tempC = normalizeTempC(tempC),
            emoji = emoji,
            updatedElapsedMs = SystemClock.elapsedRealtime(),
            sourceLat = sourceLat,
            sourceLon = sourceLon,
        )
    }

    internal fun isCacheFresh(
        cur: LocalWeather,
        lat: Double,
        lon: Double,
        nowElapsedMs: Long,
    ): Boolean {
        if (!cur.hasTemp) return false
        if (cur.sourceLat.isNaN() || cur.sourceLon.isNaN()) return false
        val sameZone = abs(lat - cur.sourceLat) < MAX_ZONE_DELTA_DEG &&
            abs(lon - cur.sourceLon) < MAX_ZONE_DELTA_DEG
        return sameZone && (nowElapsedMs - cur.updatedElapsedMs) < TTL_MS
    }

    /** Refresca en segundo plano si hay GPS real válido y la caché caducó o cambió la zona. Nunca bloquea UI. */
    fun refreshIfStale(
        settings: Settings,
        nmeaFix: SafeLeapBatteryProbe.NmeaFix? = SafeLeapBatteryProbe.snapshot.value.nmeaFix,
    ) {
        val coords = resolveGpsCoordinates(settings, nmeaFix) ?: return
        val cur = _weather.value
        val now = SystemClock.elapsedRealtime()
        if (isCacheFresh(cur, coords.first, coords.second, now)) return
        if (!fetching.compareAndSet(false, true)) return

        io.execute {
            try {
                val w = PvpcEngine.fetchLocalWeather(coords.first, coords.second)
                if (w != null && !w.tempC.isNaN()) {
                    publish(w.tempC, w.emoji(), coords.first, coords.second)
                }
            } finally {
                fetching.set(false)
            }
        }
    }
}
