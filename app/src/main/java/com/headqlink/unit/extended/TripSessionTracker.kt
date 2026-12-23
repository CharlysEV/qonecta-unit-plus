package com.headqlink.unit.extended

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Modelo físico ligero y registro local de sesión/viajes para las pestañas Conducción, Viajes y
 * Eficiencia de Qonecta Unit Extended (sin GPS de fondo ni red: solo recibe muestras de las sondas
 * de solo lectura de [SafeLeapBatteryProbe] mientras la interfaz está abierta).
 */
class TripSessionTracker {

    data class EnergySplit(
        val airKwh: Double = 0.0,
        val rollingKwh: Double = 0.0,
        val accelKwh: Double = 0.0,
        val hvacKwh: Double = 0.0,
        val electronicsKwh: Double = 0.0,
        val recoveredKwh: Double = 0.0,
    ) {
        val totalUsedKwh: Double
            get() = airKwh + rollingKwh + accelKwh + hvacKwh + electronicsKwh

        val netKwh: Double
            get() = (totalUsedKwh - recoveredKwh).coerceAtLeast(0.0)
    }

    data class TripRecord(
        val id: Long,
        val startTimeMs: Long,
        val endTimeMs: Long,
        val distanceKm: Double,
        val durationSec: Long,
        val avgSpeedKmh: Double,
        val maxSpeedKmh: Double,
        val energyKwh: Double,
        val recoveredKwh: Double,
        val avgKwh100: Double,
        val startSoc: Double = Double.NaN,
        val endSoc: Double = Double.NaN,
        val sparkline: List<Float> = emptyList(),
        val elevationGainM: Double = 0.0,
        val elevationLossM: Double = 0.0,
        val gpsTrack: List<Pair<Double, Double>> = emptyList(),
        val airKwh: Double = 0.0,
        val rollingKwh: Double = 0.0,
        val accelKwh: Double = 0.0,
        val hvacKwh: Double = 0.0,
        val elecKwh: Double = 0.0,
    ) {
        /** Devuelve el reparto energético real guardado o, para viajes previos a v0.6.4, una desagregación física coherente. */
        fun effectiveEnergySplit(): EnergySplit {
            val savedSum = airKwh + rollingKwh + accelKwh + hvacKwh + elecKwh
            if (savedSum > 0.01) {
                return EnergySplit(airKwh, rollingKwh, accelKwh, hvacKwh, elecKwh, recoveredKwh)
            }
            val gross = (energyKwh + recoveredKwh).coerceAtLeast(0.0)
            if (gross <= 0.005) return EnergySplit(recoveredKwh = recoveredKwh)
            val highSpeed = avgSpeedKmh >= 75.0
            val wAir = if (highSpeed) 0.42 else 0.18
            val wRoll = if (highSpeed) 0.28 else 0.32
            val wAccel = if (highSpeed) 0.14 else 0.24
            val wHvac = 0.16
            val wElec = (1.0 - wAir - wRoll - wAccel - wHvac).coerceAtLeast(0.04)
            return EnergySplit(
                airKwh = gross * wAir,
                rollingKwh = gross * wRoll,
                accelKwh = gross * wAccel,
                hvacKwh = gross * wHvac,
                electronicsKwh = gross * wElec,
                recoveredKwh = recoveredKwh,
            )
        }
    }

    data class SessionMetrics(
        val instantPowerKw: Double = Double.NaN,
        val instantKwh100: Double = Double.NaN,
        val hvacPowerKw: Double = Double.NaN,
        val powerHistoryKw: List<Float> = emptyList(),
        val tripDistanceKm: Double = 0.0,
        val tripDurationSec: Long = 0L,
        val tripAvgSpeedKmh: Double = 0.0,
        val tripMaxSpeedKmh: Double = 0.0,
        val tripEnergyKwh: Double = 0.0,
        val tripRecoveredKwh: Double = 0.0,
        val tripAvgKwh100: Double = Double.NaN,
        val tripStartSoc: Double = Double.NaN,
        val tripElevationGainM: Double = 0.0,
        val tripElevationLossM: Double = 0.0,
        val energySplit: EnergySplit = EnergySplit(),
        val savedTrips: List<TripRecord> = emptyList(),
        val dailyKm14: FloatArray = FloatArray(DAYS_14),
    )

    private val powerRing = ArrayDeque<Float>(POWER_HISTORY_MAX)
    private val sparkSamples = ArrayDeque<Float>(SPARK_MAX)
    private val gpsTrackPoints = ArrayDeque<Pair<Double, Double>>(GPS_TRACK_MAX)

    private var savedTrips: MutableList<TripRecord> = mutableListOf()
    private var loadedFromDisk = false

    private var lastSampleElapsedMs = 0L
    private var lastSpeedKmh = Double.NaN
    private var lastSpeedSampleElapsedMs = 0L
    private var lastMeasuredSpeedKmh = Double.NaN
    private var lastChangedSpeedElapsedMs = 0L
    private var smoothedAccelMs2 = 0.0
    private var lastPowerPushElapsedMs = -1L
    private var lastAltitudeM = Double.NaN
    private var lastGpsLat = Double.NaN
    private var lastGpsLon = Double.NaN
    private var tripStartWallMs = 0L
    private var tripActive = false
    private var parkedSinceElapsedMs = 0L

    private var distKm = 0.0
    private var durSec = 0.0
    private var maxSpeed = 0.0
    private var startSoc = Double.NaN
    private var lastSoc = Double.NaN
    private var elevGainM = 0.0
    private var elevLossM = 0.0
    private var airKwh = 0.0
    private var rollingKwh = 0.0
    private var accelKwh = 0.0
    private var hvacKwh = 0.0
    private var elecKwh = 0.0
    private var recovKwh = 0.0
    private var lastPowerKw = Double.NaN
    private var lastHvacKw = Double.NaN
    private var lastInstKwh100 = Double.NaN

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loadedFromDisk) return
        loadedFromDisk = true
        savedTrips = loadTrips(context).toMutableList()
    }

    @Synchronized
    fun deleteTripsByStartTime(context: Context, startTimes: Set<Long>): Boolean {
        if (startTimes.isEmpty()) return false
        ensureLoaded(context)
        val before = savedTrips.size
        savedTrips.removeAll { it.startTimeMs in startTimes || it.id in startTimes }
        if (savedTrips.size != before) {
            saveTrips(context, savedTrips)
            return true
        }
        return false
    }

    @Synchronized
    fun currentSavedTrips(context: Context): List<TripRecord> {
        ensureLoaded(context)
        return savedTrips.toList()
    }

    @Synchronized
    fun onSample(
        context: Context?,
        elapsedMs: Long,
        wallMs: Long,
        speedKmh: Double,
        socPct: Double,
        gear: Int,
        cabinTempC: Double,
        extTempC: Double,
        acOn: Boolean? = null,
        altitudeM: Double = Double.NaN,
        gpsLat: Double = Double.NaN,
        gpsLon: Double = Double.NaN,
        speedSampleFresh: Boolean = true,
    ): SessionMetrics {
        if (context != null && !loadedFromDisk) ensureLoaded(context)

        val validSpeed = !speedKmh.isNaN() && speedKmh >= 0.0
        val spd = if (validSpeed) speedKmh else 0.0
        val dtSec = if (lastSampleElapsedMs > 0L) {
            ((elapsedMs - lastSampleElapsedMs) / 1000.0).coerceIn(0.0, 15.0)
        } else {
            0.0
        }

        val hvacKw = estimateHvacKw(cabinTempC, extTempC, acOn)
        lastHvacKw = hvacKw

        // Pendiente real a partir del barómetro / altitud NMEA
        var gradeRatio = 0.0
        var deltaAltM = 0.0
        if (!altitudeM.isNaN() && altitudeM in -500.0..6000.0) {
            if (!lastAltitudeM.isNaN() && dtSec > 0.25 && spd >= 3.0) {
                val rawDh = altitudeM - lastAltitudeM
                val horizM = (spd / 3.6) * dtSec
                if (abs(rawDh) <= 40.0 && horizM >= 1.5) {
                    deltaAltM = rawDh
                    gradeRatio = (rawDh / horizM).coerceIn(-0.18, 0.18)
                }
            }
            lastAltitudeM = altitudeM
        }

        if (validSpeed) {
            if (speedSampleFresh) {
                if (lastMeasuredSpeedKmh.isNaN() || lastSpeedSampleElapsedMs <= 0L) {
                    smoothedAccelMs2 = 0.0
                    lastMeasuredSpeedKmh = spd
                    lastChangedSpeedElapsedMs = elapsedMs
                    lastSpeedSampleElapsedMs = elapsedMs
                } else if (abs(spd - lastMeasuredSpeedKmh) >= 0.05) {
                    val changedGapMs = elapsedMs - lastChangedSpeedElapsedMs
                    val dtSpeedSec = if (lastChangedSpeedElapsedMs > 0L && changedGapMs in 120L..6_000L) {
                        changedGapMs / 1000.0
                    } else {
                        ((elapsedMs - lastSpeedSampleElapsedMs) / 1000.0).coerceIn(0.18, 6.0)
                    }
                    val rawAccel = (((spd - lastMeasuredSpeedKmh) / 3.6) / dtSpeedSec).coerceIn(-4.5, 4.5)
                    smoothedAccelMs2 = if (dtSpeedSec >= 1.5) {
                        rawAccel
                    } else {
                        (ACCEL_NEW_SAMPLE_WEIGHT * rawAccel + (1.0 - ACCEL_NEW_SAMPLE_WEIGHT) * smoothedAccelMs2).coerceIn(-4.5, 4.5)
                    }
                    lastMeasuredSpeedKmh = spd
                    lastChangedSpeedElapsedMs = elapsedMs
                    lastSpeedSampleElapsedMs = elapsedMs
                } else {
                    val staleSec = if (lastChangedSpeedElapsedMs > 0L) {
                        (elapsedMs - lastChangedSpeedElapsedMs) / 1000.0
                    } else {
                        99.0
                    }
                    when {
                        spd < 0.8 -> smoothedAccelMs2 = 0.0
                        staleSec < 0.85 -> smoothedAccelMs2 *= 0.82
                        staleSec < 2.0 -> {
                            smoothedAccelMs2 *= 0.45
                            if (abs(smoothedAccelMs2) < 0.05) smoothedAccelMs2 = 0.0
                        }
                        else -> smoothedAccelMs2 = 0.0
                    }
                    lastSpeedSampleElapsedMs = elapsedMs
                }
            }
            val accelMs2 = smoothedAccelMs2

            val parts = estimatePowerBreakdown(spd, accelMs2, hvacKw, gradeRatio)
            lastPowerKw = parts.netKw
            if (lastPowerPushElapsedMs < 0L || elapsedMs - lastPowerPushElapsedMs >= 1_000L) {
                pushPower(parts.netKw.toFloat())
                lastPowerPushElapsedMs = elapsedMs
            }
            lastInstKwh100 = if (spd >= 5.0) ((parts.netKw / spd) * 100.0).coerceIn(-60.0, 99.9) else Double.NaN

            val moving = spd >= 1.5
            if (moving) {
                if (!tripActive) {
                    tripActive = true
                    tripStartWallMs = wallMs
                    startSoc = socPct
                }
                parkedSinceElapsedMs = 0L
                if (spd > maxSpeed) maxSpeed = spd
            } else if (tripActive) {
                if (parkedSinceElapsedMs == 0L) parkedSinceElapsedMs = elapsedMs
                val shouldArchive = (gear == 0 && distKm >= MIN_SAVE_TRIP_KM) ||
                    (elapsedMs - parkedSinceElapsedMs >= AUTO_ARCHIVE_IDLE_MS && distKm >= MIN_SAVE_TRIP_KM)
                if (shouldArchive) {
                    archiveCurrentTrip(context, wallMs)
                }
            }

            if (tripActive && dtSec > 0.0) {
                val dtHours = dtSec / 3600.0
                distKm += spd * dtHours
                durSec += dtSec
                if (deltaAltM > 0.4) elevGainM += deltaAltM
                else if (deltaAltM < -0.4) elevLossM += -deltaAltM
                airKwh += parts.airKw * dtHours
                rollingKwh += parts.rollingKw * dtHours
                if (parts.accelKw > 0.0) accelKwh += parts.accelKw * dtHours
                hvacKwh += parts.hvacKw * dtHours
                elecKwh += parts.elecKw * dtHours
                if (parts.regenKw > 0.0) recovKwh += parts.regenKw * dtHours
                if (sparkSamples.isEmpty() || durSec.toInt() % 10 == 0) {
                    if (sparkSamples.size >= SPARK_MAX) sparkSamples.removeFirst()
                    sparkSamples.addLast(spd.toFloat())
                }
                if (!gpsLat.isNaN() && !gpsLon.isNaN() && gpsLat in -90.0..90.0 && gpsLon in -180.0..180.0) {
                    lastGpsLat = gpsLat
                    lastGpsLon = gpsLon
                    val lastPt = gpsTrackPoints.lastOrNull()
                    if (lastPt == null || approxDistanceM(lastPt.first, lastPt.second, gpsLat, gpsLon) >= GPS_MIN_STEP_M) {
                        if (gpsTrackPoints.size >= GPS_TRACK_MAX) gpsTrackPoints.removeFirst()
                        gpsTrackPoints.addLast(gpsLat to gpsLon)
                    }
                }
            }
            if (!socPct.isNaN()) lastSoc = socPct
            lastSpeedKmh = spd
        }
        lastSampleElapsedMs = elapsedMs
        return snapshot(wallMs)
    }

    @Synchronized
    fun snapshot(nowWallMs: Long = System.currentTimeMillis()): SessionMetrics {
        val split = EnergySplit(
            airKwh = airKwh,
            rollingKwh = rollingKwh,
            accelKwh = accelKwh,
            hvacKwh = hvacKwh,
            electronicsKwh = elecKwh,
            recoveredKwh = recovKwh,
        )
        val netKwh = split.netKwh
        val avgKwh100 = if (distKm >= 0.25) ((netKwh / distKm) * 100.0).coerceIn(3.0, 65.0) else Double.NaN
        val avgSpd = if (durSec >= 5.0) (distKm / (durSec / 3600.0)).coerceAtLeast(0.0) else 0.0
        val copyTrips = savedTrips.toList()
        return SessionMetrics(
            instantPowerKw = lastPowerKw,
            instantKwh100 = lastInstKwh100,
            hvacPowerKw = lastHvacKw,
            powerHistoryKw = powerRing.toList(),
            tripDistanceKm = distKm,
            tripDurationSec = durSec.toLong(),
            tripAvgSpeedKmh = avgSpd,
            tripMaxSpeedKmh = maxSpeed,
            tripEnergyKwh = netKwh,
            tripRecoveredKwh = recovKwh,
            tripAvgKwh100 = avgKwh100,
            tripStartSoc = startSoc,
            tripElevationGainM = elevGainM,
            tripElevationLossM = elevLossM,
            energySplit = split,
            savedTrips = copyTrips,
            dailyKm14 = computeDailyKm14(copyTrips, distKm, nowWallMs),
        )
    }

    private fun pushPower(kw: Float) {
        if (powerRing.size >= POWER_HISTORY_MAX) powerRing.removeFirst()
        powerRing.addLast(kw)
    }

    private fun archiveCurrentTrip(context: Context?, nowWallMs: Long) {
        val split = EnergySplit(airKwh, rollingKwh, accelKwh, hvacKwh, elecKwh, recovKwh)
        val net = split.netKwh
        val avg100 = if (distKm > 0.1) ((net / distKm) * 100.0).coerceIn(4.0, 65.0) else 16.0
        val avgSpd = if (durSec > 1.0) distKm / (durSec / 3600.0) else 0.0
        if (!lastGpsLat.isNaN() && !lastGpsLon.isNaN()) {
            val lastPt = gpsTrackPoints.lastOrNull()
            if (lastPt == null || approxDistanceM(lastPt.first, lastPt.second, lastGpsLat, lastGpsLon) >= 10.0) {
                if (gpsTrackPoints.size >= GPS_TRACK_MAX) gpsTrackPoints.removeFirst()
                gpsTrackPoints.addLast(lastGpsLat to lastGpsLon)
            }
        }
        val rec = TripRecord(
            id = nowWallMs,
            startTimeMs = if (tripStartWallMs > 0L) tripStartWallMs else nowWallMs - (durSec.toLong() * 1000L),
            endTimeMs = nowWallMs,
            distanceKm = distKm,
            durationSec = durSec.toLong(),
            avgSpeedKmh = avgSpd,
            maxSpeedKmh = maxSpeed,
            energyKwh = net,
            recoveredKwh = recovKwh,
            avgKwh100 = avg100,
            startSoc = startSoc,
            endSoc = lastSoc,
            sparkline = sparkSamples.toList(),
            elevationGainM = elevGainM,
            elevationLossM = elevLossM,
            gpsTrack = gpsTrackPoints.toList(),
            airKwh = airKwh,
            rollingKwh = rollingKwh,
            accelKwh = accelKwh,
            hvacKwh = hvacKwh,
            elecKwh = elecKwh,
        )
        savedTrips.add(0, rec)
        while (savedTrips.size > MAX_SAVED_TRIPS) savedTrips.removeAt(savedTrips.lastIndex)
        if (context != null) saveTrips(context, savedTrips)

        // Reset active trip cleanly
        tripActive = false
        tripStartWallMs = 0L
        parkedSinceElapsedMs = 0L
        smoothedAccelMs2 = 0.0
        distKm = 0.0
        durSec = 0.0
        maxSpeed = 0.0
        startSoc = Double.NaN
        elevGainM = 0.0
        elevLossM = 0.0
        airKwh = 0.0
        rollingKwh = 0.0
        accelKwh = 0.0
        hvacKwh = 0.0
        elecKwh = 0.0
        recovKwh = 0.0
        sparkSamples.clear()
        gpsTrackPoints.clear()
    }

    data class PowerBreakdown(
        val airKw: Double,
        val rollingKw: Double,
        val accelKw: Double,
        val hvacKw: Double,
        val elecKw: Double,
        val regenKw: Double,
        val netKw: Double,
    )

    companion object {
        const val POWER_HISTORY_MAX = 120
        const val SPARK_MAX = 32
        const val GPS_TRACK_MAX = 180
        const val GPS_MIN_STEP_M = 35.0
        const val MAX_SAVED_TRIPS = 30
        const val DAYS_14 = 14

        /**
         * Weight of each new speed-derivative sample in the acceleration filter. The car gives no
         * real motor power, so the power/regen bar is estimated from speed changes; a heavier filter
         * made the bar trail the cluster by about a second (#112).
         */
        const val ACCEL_NEW_SAMPLE_WEIGHT = 0.75

        /** Share of the braking power at the wheels that the estimate counts as regeneration. */
        const val REGEN_EFFICIENCY = 0.82
        const val MIN_SAVE_TRIP_KM = 0.3
        private const val AUTO_ARCHIVE_IDLE_MS = 180_000L

        const val DEFAULT_ELEC_EUR_KWH = 0.16
        const val DEFAULT_PETROL_L_100 = 7.0
        const val DEFAULT_PETROL_EUR_L = 1.62
        const val DEFAULT_CO2_G_PER_KM = 162.0

        private const val PREFS_TRIPS = "qu_extended_trips_v1"
        private const val KEY_TRIPS_JSON = "trips_json"

        fun estimateHvacKw(cabinTempC: Double, extTempC: Double, acOn: Boolean? = null): Double {
            if (acOn == false) return 0.0
            val tCab = if (!cabinTempC.isNaN() && cabinTempC in 14.0..34.0) cabinTempC else 22.0
            val tExt = if (!extTempC.isNaN() && extTempC in -40.0..55.0) extTempC else 18.0
            val delta = abs(tCab - tExt).coerceIn(0.0, 26.0)
            return (0.35 + delta * 0.024).coerceIn(0.35, 1.65)
        }

        /** Modelo físico C10 (1980 kg, CdA ~ 0.73 m², Crr 0.0105, rendimiento 90%, regen 68%, + pendiente real). */
        fun estimatePowerBreakdown(
            speedKmh: Double,
            accelMs2: Double,
            hvacKw: Double,
            gradeRatio: Double = 0.0,
        ): PowerBreakdown {
            val elecKw = 0.14
            if (speedKmh < 1.0) {
                return PowerBreakdown(0.0, 0.0, 0.0, hvacKw, elecKw, 0.0, hvacKw + elecKw)
            }
            val v = speedKmh / 3.6
            val massKg = 1980.0
            val airW = 0.5 * 1.225 * 0.28 * 2.62 * v * v * v
            val rollW = massKg * 9.80665 * 0.0105 * v
            val gradeW = massKg * 9.80665 * gradeRatio.coerceIn(-0.18, 0.18) * v
            val inertiaW = massKg * accelMs2 * v + gradeW
            val rawTractiveW = airW + rollW + inertiaW

            val airKw = (airW / 0.90) / 1000.0
            val rollKw = (rollW / 0.90) / 1000.0
            val accelPosKw = if (inertiaW > 0.0) (inertiaW / 0.90) / 1000.0 else 0.0
            val regenKw = if (rawTractiveW < 0.0) (-rawTractiveW * REGEN_EFFICIENCY) / 1000.0 else 0.0
            val tractiveNetKw = if (rawTractiveW >= 0.0) (rawTractiveW / 0.90) / 1000.0 else -regenKw
            val net = (tractiveNetKw + hvacKw + elecKw).coerceIn(-65.0, 170.0)
            return PowerBreakdown(airKw, rollKw, accelPosKw, hvacKw, elecKw, regenKw, net)
        }

        /**
         * Decide si usar potencia de nube o estimación física en tiempo real.
         * La telemetría Cloud del C10 se refresca cada varios minutos y NUNCA sirve en conducción
         * ni aparcado sin carga (congelaría la barra en un valor antiguo). Solo se usa durante carga activa.
         */
        fun selectCloudPowerKw(
            isMoving: Boolean,
            chargingStatus: Int,
            cloudPowerKw: Double,
            cloudAgeMs: Long,
            maxCloudAgeMs: Long = 90_000L,
        ): Double? {
            if (!ChargeState.isCharging(chargingStatus) || isMoving) return null
            if (cloudPowerKw.isNaN() || cloudAgeMs !in 0L..maxCloudAgeMs) return null
            if (!ChargeState.plausibleCloudKw(chargingStatus, kotlin.math.abs(cloudPowerKw))) return null
            return cloudPowerKw
        }

        private fun approxDistanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = (lat2 - lat1) * 111_320.0
            val dLon = (lon2 - lon1) * 111_320.0 * cos(Math.toRadians((lat1 + lat2) * 0.5))
            return kotlin.math.sqrt(dLat * dLat + dLon * dLon)
        }

        fun electricCostEur(kwh: Double, eurPerKwh: Double = DEFAULT_ELEC_EUR_KWH): Double =
            (kwh.coerceAtLeast(0.0)) * eurPerKwh

        fun petrolCostEur(
            distanceKm: Double,
            litersPer100: Double = DEFAULT_PETROL_L_100,
            eurPerLiter: Double = DEFAULT_PETROL_EUR_L,
        ): Double = (distanceKm.coerceAtLeast(0.0) / 100.0) * litersPer100 * eurPerLiter

        fun co2AvoidedKg(distanceKm: Double, gramsPerKm: Double = DEFAULT_CO2_G_PER_KM): Double =
            (distanceKm.coerceAtLeast(0.0) * gramsPerKm) / 1000.0

        /** Reparte los km de los viajes guardados (+ el viaje activo de hoy) en 14 barras diarias [0=hace 13 d .. 13=hoy]. */
        fun computeDailyKm14(trips: List<TripRecord>, activeTodayKm: Double, nowWallMs: Long): FloatArray {
            val out = FloatArray(DAYS_14)
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowWallMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val todayStartMs = cal.timeInMillis
            val dayMs = 86_400_000L
            for (t in trips) {
                val diffDays = ((todayStartMs - t.endTimeMs + dayMs - 1L) / dayMs).toInt()
                val idx = when {
                    t.endTimeMs >= todayStartMs -> DAYS_14 - 1
                    diffDays in 1 until DAYS_14 -> (DAYS_14 - 1) - diffDays
                    else -> -1
                }
                if (idx in 0 until DAYS_14) {
                    out[idx] += t.distanceKm.toFloat()
                }
            }
            if (activeTodayKm > 0.0) {
                out[DAYS_14 - 1] += activeTodayKm.toFloat()
            }
            return out
        }

        fun avgConsumptionAllTrips(trips: List<TripRecord>): Double {
            val totalKm = trips.sumOf { it.distanceKm }
            val totalKwh = trips.sumOf { it.energyKwh }
            return if (totalKm >= 0.5) (totalKwh / totalKm) * 100.0 else Double.NaN
        }

        private fun loadTrips(context: Context): List<TripRecord> {
            val raw = runCatching {
                context.getSharedPreferences(PREFS_TRIPS, Context.MODE_PRIVATE).getString(KEY_TRIPS_JSON, null)
            }.getOrNull() ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val sp = mutableListOf<Float>()
                        val spArr = o.optJSONArray("sp")
                        if (spArr != null) {
                            for (k in 0 until spArr.length()) sp.add(spArr.optDouble(k, 0.0).toFloat())
                        }
                        val tr = mutableListOf<Pair<Double, Double>>()
                        val trArr = o.optJSONArray("tr")
                        if (trArr != null) {
                            for (k in 0 until trArr.length()) {
                                val pair = trArr.optJSONArray(k) ?: continue
                                if (pair.length() >= 2) {
                                    tr.add(pair.optDouble(0, 0.0) to pair.optDouble(1, 0.0))
                                }
                            }
                        }
                        add(
                            TripRecord(
                                id = o.optLong("id", i.toLong()),
                                startTimeMs = o.optLong("st", 0L),
                                endTimeMs = o.optLong("et", 0L),
                                distanceKm = o.optDouble("km", 0.0),
                                durationSec = o.optLong("dur", 0L),
                                avgSpeedKmh = o.optDouble("as", 0.0),
                                maxSpeedKmh = o.optDouble("ms", 0.0),
                                energyKwh = o.optDouble("kwh", 0.0),
                                recoveredKwh = o.optDouble("rec", 0.0),
                                avgKwh100 = o.optDouble("avg", 0.0),
                                startSoc = o.optDouble("ss", Double.NaN),
                                endSoc = o.optDouble("es", Double.NaN),
                                sparkline = sp,
                                elevationGainM = o.optDouble("eg", 0.0),
                                elevationLossM = o.optDouble("el", 0.0),
                                gpsTrack = tr,
                                airKwh = o.optDouble("air", 0.0),
                                rollingKwh = o.optDouble("rol", 0.0),
                                accelKwh = o.optDouble("acc", 0.0),
                                hvacKwh = o.optDouble("hva", 0.0),
                                elecKwh = o.optDouble("elc", 0.0),
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        private fun saveTrips(context: Context, list: List<TripRecord>) {
            runCatching {
                val arr = JSONArray()
                for (t in list) {
                    val o = JSONObject().apply {
                        put("id", t.id)
                        put("st", t.startTimeMs)
                        put("et", t.endTimeMs)
                        put("km", t.distanceKm)
                        put("dur", t.durationSec)
                        put("as", t.avgSpeedKmh)
                        put("ms", t.maxSpeedKmh)
                        put("kwh", t.energyKwh)
                        put("rec", t.recoveredKwh)
                        put("avg", t.avgKwh100)
                        if (!t.startSoc.isNaN()) put("ss", t.startSoc)
                        if (!t.endSoc.isNaN()) put("es", t.endSoc)
                        if (t.elevationGainM > 0.0) put("eg", t.elevationGainM)
                        if (t.elevationLossM > 0.0) put("el", t.elevationLossM)
                        if (t.airKwh > 0.0) put("air", t.airKwh)
                        if (t.rollingKwh > 0.0) put("rol", t.rollingKwh)
                        if (t.accelKwh > 0.0) put("acc", t.accelKwh)
                        if (t.hvacKwh > 0.0) put("hva", t.hvacKwh)
                        if (t.elecKwh > 0.0) put("elc", t.elecKwh)
                        val spArr = JSONArray()
                        t.sparkline.forEach { spArr.put(it.toDouble()) }
                        put("sp", spArr)
                        if (t.gpsTrack.isNotEmpty()) {
                            val trArr = JSONArray()
                            t.gpsTrack.forEach { (lat, lon) ->
                                trArr.put(JSONArray().put(lat).put(lon))
                            }
                            put("tr", trArr)
                        }
                    }
                    arr.put(o)
                }
                context.getSharedPreferences(PREFS_TRIPS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_TRIPS_JSON, arr.toString())
                    .apply()
            }
        }

        /** Sesión DEMO rica y realista para pruebas y capturas (solo cuando `panelDemo == true`). */
        fun demoMetrics(nowWallMs: Long = System.currentTimeMillis()): SessionMetrics {
            val dayMs = 86_400_000L
            val history = List(POWER_HISTORY_MAX) { idx ->
                val t = idx.toDouble()
                val v = when {
                    idx < 26 -> 46.0 - idx * 0.55 + sin(t * 0.5) * 4.5
                    idx < 64 -> 24.0 - (idx - 26) * 0.18 + cos(t * 0.35) * 3.2
                    idx < 86 -> 16.0 - (idx - 64) * 1.35 + sin(t * 0.6) * 2.1
                    idx < 104 -> -11.5 + sin(t * 0.5) * 2.4
                    else -> 18.4 + cos(t * 0.45) * 2.0
                }
                v.toFloat()
            }
            val demoTrips = listOf(
                TripRecord(
                    id = 1L,
                    startTimeMs = nowWallMs - 6 * 3_600_000L,
                    endTimeMs = nowWallMs - 5 * 3_600_000L,
                    distanceKm = 42.8,
                    durationSec = 2520L,
                    avgSpeedKmh = 61.1,
                    maxSpeedKmh = 120.0,
                    energyKwh = 6.38,
                    recoveredKwh = 0.86,
                    avgKwh100 = 14.9,
                    startSoc = 91.0,
                    endSoc = 82.0,
                    sparkline = listOf(12f, 38f, 65f, 92f, 118f, 112f, 88f, 54f, 76f, 102f, 68f, 22f, 0f),
                    elevationGainM = 240.0,
                    elevationLossM = 195.0,
                    gpsTrack = listOf(
                        40.4168 to -3.7038,
                        40.4250 to -3.6900,
                        40.4400 to -3.6700,
                        40.4580 to -3.6520,
                        40.4780 to -3.6350,
                        40.4960 to -3.6120,
                        40.5150 to -3.5950,
                    ),
                ),
                TripRecord(
                    id = 2L,
                    startTimeMs = nowWallMs - dayMs - 3 * 3_600_000L,
                    endTimeMs = nowWallMs - dayMs - 2 * 3_600_000L,
                    distanceKm = 18.4,
                    durationSec = 1380L,
                    avgSpeedKmh = 48.0,
                    maxSpeedKmh = 94.0,
                    energyKwh = 2.48,
                    recoveredKwh = 0.44,
                    avgKwh100 = 13.5,
                    startSoc = 78.0,
                    endSoc = 74.0,
                    sparkline = listOf(8f, 34f, 56f, 72f, 88f, 62f, 45f, 68f, 82f, 40f, 15f, 0f),
                ),
                TripRecord(
                    id = 3L,
                    startTimeMs = nowWallMs - 3 * dayMs,
                    endTimeMs = nowWallMs - 3 * dayMs + 3900_000L,
                    distanceKm = 86.5,
                    durationSec = 3900L,
                    avgSpeedKmh = 79.8,
                    maxSpeedKmh = 122.0,
                    energyKwh = 14.36,
                    recoveredKwh = 1.42,
                    avgKwh100 = 16.6,
                    startSoc = 95.0,
                    endSoc = 74.0,
                    sparkline = listOf(18f, 55f, 98f, 120f, 116f, 118f, 105f, 120f, 114f, 84f, 42f, 0f),
                ),
            )
            val daily = floatArrayOf(
                24f, 0f, 48f, 32f, 18f, 62f, 14f, // semana anterior
                36f, 19f, 54f, 86.5f, 22f, 18.4f, 67.4f, // últimos 7 días
            )
            return SessionMetrics(
                instantPowerKw = 18.4,
                instantKwh100 = 15.6,
                hvacPowerKw = 0.46,
                powerHistoryKw = history,
                tripDistanceKm = 24.6,
                tripDurationSec = 1860L,
                tripAvgSpeedKmh = 47.6,
                tripMaxSpeedKmh = 118.0,
                tripEnergyKwh = 3.74,
                tripRecoveredKwh = 0.54,
                tripAvgKwh100 = 15.2,
                tripStartSoc = 87.0,
                energySplit = EnergySplit(
                    airKwh = 1.48,
                    rollingKwh = 1.24,
                    accelKwh = 0.92,
                    hvacKwh = 0.44,
                    electronicsKwh = 0.20,
                    recoveredKwh = 0.54,
                ),
                savedTrips = demoTrips,
                dailyKm14 = daily,
            )
        }
    }
}
