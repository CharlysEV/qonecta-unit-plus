package com.headqlink.unit.extended

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.andrerinas.openheadunit.utils.AppLog
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Sonda estrictamente de SOLO LECTURA para los sensores hardware Android estándar de la pantalla
 * del vehículo ([SensorManager]) y estado de conectividad pasivo ([ConnectivityManager]).
 *
 * Garantías de seguridad LeapOS / AAOS:
 * - Cero permisos adicionales, cero Binder OEM, cero llamadas a `CarControl` o `AudioRecord`.
 * - Ciclo de vida acoplado al ref-count `acquire()` / `release()` de [SafeLeapBatteryProbe]:
 *   NUNCA se registra desde `App.onCreate()` y libera todos los listeners al instante al quedar a 0.
 * - Si el coche no expone un sensor físico concreto, mantiene `NaN` / `false` (honesto).
 */
object SafeDeviceSensorsProbe {

    enum class EnvironmentalAlert {
        NONE,
        FROST_RISK,
        FOG_RISK,
    }

    data class DeviceSensorSnapshot(
        val hasAccelerometer: Boolean = false,
        val hasGyroscope: Boolean = false,
        val hasBarometer: Boolean = false,
        val hasAmbientTemp: Boolean = false,
        val hasHumidity: Boolean = false,
        val hasCompass: Boolean = false,
        val hasProximity: Boolean = false,
        val lateralG: Float = 0f,
        val longitudinalG: Float = 0f,
        val pitchDeg: Double = Double.NaN,
        val rollDeg: Double = Double.NaN,
        val yawRateDegPerSec: Double = Double.NaN,
        val compassHeadingDeg: Double = Double.NaN,
        val proximityNear: Boolean? = null,
        val pressureHpa: Double = Double.NaN,
        val barometricAltitudeM: Double = Double.NaN,
        val ambientTempC: Double = Double.NaN,
        val relativeHumidityPct: Double = Double.NaN,
        val dewPointC: Double = Double.NaN,
        val networkSummary: String = "",
        val lastImuSampleMs: Long = 0L,
    ) {
        val activeHardwareCount: Int
            get() = listOf(
                hasAccelerometer,
                hasGyroscope,
                hasBarometer,
                hasAmbientTemp,
                hasHumidity,
                hasCompass,
                hasProximity,
            ).count { it }
    }

    private val refCount = AtomicInteger(0)

    @Volatile
    private var sensorManager: SensorManager? = null

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var currentSnapshot = DeviceSensorSnapshot()

    @Volatile
    private var hasAccel = false

    @Volatile
    private var hasGyro = false

    @Volatile
    private var hasBaro = false

    @Volatile
    private var hasAmbTemp = false

    @Volatile
    private var hasHumid = false

    @Volatile
    private var hasCompassSensor = false

    @Volatile
    private var hasProximitySensor = false

    // Filtro pasa-bajos de gravedad para separar aceleración lineal (G) e inclinación (pitch/roll)
    private var gravInitialized = false
    private var gx = 0.0
    private var gy = 0.0
    private var gz = 9.81
    private var zeroPitchDeg = 0.0
    private var zeroRollDeg = 0.0
    private var zeroCalibrated = false

    private var smoothLatG = 0f
    private var smoothLongG = 0f
    private var lastPitchDeg = Double.NaN
    private var lastRollDeg = Double.NaN
    private var lastYawDegS = Double.NaN
    private var lastCompassHeadingDeg = Double.NaN
    private var lastProximityNear: Boolean? = null
    private var lastPressureHpa = Double.NaN
    private var lastBaroAltM = Double.NaN
    private var lastAmbientTempC = Double.NaN
    private var lastHumidityPct = Double.NaN
    private var lastImuMs = 0L
    private var lastNetCheckMs = 0L
    private var lastNetSummary = ""

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = System.currentTimeMillis()
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    val ax = event.values.getOrNull(0)?.toDouble() ?: return
                    val ay = event.values.getOrNull(1)?.toDouble() ?: return
                    val az = event.values.getOrNull(2)?.toDouble() ?: return
                    if (!gravInitialized) {
                        gx = ax; gy = ay; gz = az
                        gravInitialized = true
                    } else {
                        val alpha = 0.86
                        gx = alpha * gx + (1.0 - alpha) * ax
                        gy = alpha * gy + (1.0 - alpha) * ay
                        gz = alpha * gz + (1.0 - alpha) * az
                    }
                    // Aceleración lineal (sin gravedad), convertida a unidades G
                    val linX = ((ax - gx) / 9.80665).coerceIn(-2.5, 2.5).toFloat()
                    val linZ = ((az - gz) / 9.80665).coerceIn(-2.5, 2.5).toFloat()
                    smoothLatG = smoothLatG * 0.72f + linX * 0.28f
                    smoothLongG = smoothLongG * 0.72f + linZ * 0.28f

                    val (rawPitch, rawRoll) = computePitchRollDeg(gx, gy, gz)
                    if (!zeroCalibrated && !rawPitch.isNaN() && !rawRoll.isNaN()) {
                        zeroPitchDeg = rawPitch
                        zeroRollDeg = rawRoll
                        zeroCalibrated = true
                    }
                    lastPitchDeg = (rawPitch - zeroPitchDeg).coerceIn(-45.0, 45.0)
                    lastRollDeg = (rawRoll - zeroRollDeg).coerceIn(-45.0, 45.0)
                    lastImuMs = now
                    refreshSnapshot()
                }
                Sensor.TYPE_GYROSCOPE -> {
                    val rz = event.values.getOrNull(2)?.toDouble() ?: return
                    lastYawDegS = Math.toDegrees(rz).coerceIn(-180.0, 180.0)
                    lastImuMs = now
                    refreshSnapshot()
                }
                Sensor.TYPE_PRESSURE -> {
                    val hpa = event.values.getOrNull(0)?.toDouble() ?: return
                    if (hpa in 300.0..1150.0) {
                        lastPressureHpa = hpa
                        lastBaroAltM = computeBarometricAltitudeM(hpa)
                        refreshSnapshot()
                    }
                }
                Sensor.TYPE_AMBIENT_TEMPERATURE -> {
                    val t = event.values.getOrNull(0)?.toDouble() ?: return
                    if (t in -45.0..75.0) {
                        lastAmbientTempC = t
                        refreshSnapshot()
                    }
                }
                Sensor.TYPE_RELATIVE_HUMIDITY -> {
                    val rh = event.values.getOrNull(0)?.toDouble() ?: return
                    if (rh in 0.0..100.0) {
                        lastHumidityPct = rh
                        refreshSnapshot()
                    }
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    val mx = event.values.getOrNull(0)?.toDouble() ?: return
                    val my = event.values.getOrNull(1)?.toDouble() ?: return
                    val mz = event.values.getOrNull(2)?.toDouble() ?: return
                    val heading = computeCompassHeadingDeg(gx, gy, gz, mx, my, mz, gravInitialized)
                    if (!heading.isNaN()) {
                        lastCompassHeadingDeg = heading
                        refreshSnapshot()
                    }
                }
                Sensor.TYPE_PROXIMITY -> {
                    val dist = event.values.getOrNull(0) ?: return
                    val maxRange = event.sensor.maximumRange.coerceAtLeast(1f)
                    lastProximityNear = dist < maxRange && dist < 5f
                    refreshSnapshot()
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun snapshot(): DeviceSensorSnapshot {
        maybeRefreshNetworkSummary()
        return currentSnapshot
    }

    /** Re-calibra el cero de inclinación (Pitch/Roll = 0,0°) con el coche en llano. */
    fun calibrateZero() {
        if (gravInitialized) {
            val (rawPitch, rawRoll) = computePitchRollDeg(gx, gy, gz)
            if (!rawPitch.isNaN() && !rawRoll.isNaN()) {
                zeroPitchDeg = rawPitch
                zeroRollDeg = rawRoll
                zeroCalibrated = true
                lastPitchDeg = 0.0
                lastRollDeg = 0.0
                refreshSnapshot()
            }
        }
    }

    fun acquire(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (refCount.incrementAndGet() == 1) {
            startInternal(ctx)
        }
    }

    fun release() {
        if (refCount.decrementAndGet() <= 0) {
            refCount.set(0)
            stopInternal()
        }
    }

    private fun startInternal(ctx: Context) {
        val sm = runCatching {
            ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull()
        sensorManager = sm
        if (sm == null) {
            maybeRefreshNetworkSummary(force = true)
            refreshSnapshot()
            return
        }

        fun registerIfPresent(type: Int, delay: Int): Boolean {
            val sensor = runCatching { sm.getDefaultSensor(type) }.getOrNull() ?: return false
            return runCatching { sm.registerListener(listener, sensor, delay) }.getOrDefault(false)
        }

        hasAccel = registerIfPresent(Sensor.TYPE_ACCELEROMETER, SensorManager.SENSOR_DELAY_UI)
        hasGyro = registerIfPresent(Sensor.TYPE_GYROSCOPE, SensorManager.SENSOR_DELAY_UI)
        hasBaro = registerIfPresent(Sensor.TYPE_PRESSURE, SensorManager.SENSOR_DELAY_NORMAL)
        hasAmbTemp = registerIfPresent(Sensor.TYPE_AMBIENT_TEMPERATURE, SensorManager.SENSOR_DELAY_NORMAL)
        hasHumid = registerIfPresent(Sensor.TYPE_RELATIVE_HUMIDITY, SensorManager.SENSOR_DELAY_NORMAL)
        hasCompassSensor = registerIfPresent(Sensor.TYPE_MAGNETIC_FIELD, SensorManager.SENSOR_DELAY_UI)
        hasProximitySensor = registerIfPresent(Sensor.TYPE_PROXIMITY, SensorManager.SENSOR_DELAY_NORMAL)

        maybeRefreshNetworkSummary(force = true)
        refreshSnapshot()
        AppLog.i(
            "[QU-Sensors] Hardware sensors started (accel=$hasAccel gyro=$hasGyro baro=$hasBaro temp=$hasAmbTemp humid=$hasHumid compass=$hasCompassSensor prox=$hasProximitySensor net=$lastNetSummary)",
        )
    }

    private fun stopInternal() {
        val sm = sensorManager
        sensorManager = null
        if (sm != null) {
            runCatching { sm.unregisterListener(listener) }
        }
        hasAccel = false
        hasGyro = false
        hasBaro = false
        hasAmbTemp = false
        hasHumid = false
        hasCompassSensor = false
        hasProximitySensor = false
        AppLog.i("[QU-Sensors] Hardware sensors stopped cleanly")
    }

    private fun maybeRefreshNetworkSummary(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNetCheckMs < 15_000L) return
        lastNetCheckMs = now
        val ctx = appContext ?: return
        val next = readPassiveNetworkSummary(ctx)
        if (next != lastNetSummary) {
            lastNetSummary = next
            refreshSnapshot()
        }
    }

    private fun refreshSnapshot() {
        val dew = computeDewPointC(lastAmbientTempC, lastHumidityPct)
        currentSnapshot = DeviceSensorSnapshot(
            hasAccelerometer = hasAccel,
            hasGyroscope = hasGyro,
            hasBarometer = hasBaro,
            hasAmbientTemp = hasAmbTemp,
            hasHumidity = hasHumid,
            hasCompass = hasCompassSensor,
            hasProximity = hasProximitySensor,
            lateralG = smoothLatG,
            longitudinalG = smoothLongG,
            pitchDeg = lastPitchDeg,
            rollDeg = lastRollDeg,
            yawRateDegPerSec = lastYawDegS,
            compassHeadingDeg = lastCompassHeadingDeg,
            proximityNear = lastProximityNear,
            pressureHpa = lastPressureHpa,
            barometricAltitudeM = lastBaroAltM,
            ambientTempC = lastAmbientTempC,
            relativeHumidityPct = lastHumidityPct,
            dewPointC = dew,
            networkSummary = lastNetSummary,
            lastImuSampleMs = lastImuMs,
        )
    }

    // ------------------------------------------------------------------ Helpers puros (testeables en JVM)

    /** Fórmula hipsométrica estándar ISA (presión a nivel del mar 1013,25 hPa → altitud en metros). */
    fun computeBarometricAltitudeM(pressureHpa: Double, seaLevelHpa: Double = 1013.25): Double {
        if (pressureHpa.isNaN() || pressureHpa !in 300.0..1150.0) return Double.NaN
        return 44330.0 * (1.0 - (pressureHpa / seaLevelHpa).pow(1.0 / 5.255))
    }

    /** Fórmula de Magnus-Tetens para punto de rocío (°C). */
    fun computeDewPointC(tempC: Double, relativeHumidityPct: Double): Double {
        if (tempC.isNaN() || relativeHumidityPct.isNaN()) return Double.NaN
        if (tempC !in -45.0..65.0 || relativeHumidityPct !in 1.0..100.0) return Double.NaN
        val a = 17.625
        val b = 243.04
        val gamma = ln(relativeHumidityPct / 100.0) + (a * tempC) / (b + tempC)
        return (b * gamma) / (a - gamma)
    }

    /** Calcula ángulos Pitch (pendiente) y Roll (inclinación lateral) en grados a partir del vector gravedad. */
    fun computePitchRollDeg(gx: Double, gy: Double, gz: Double): Pair<Double, Double> {
        val norm = sqrt(gx * gx + gy * gy + gz * gz)
        if (norm < 1.0) return Double.NaN to Double.NaN
        val pitch = Math.toDegrees(atan2(-gz, sqrt(gx * gx + gy * gy)))
        val roll = Math.toDegrees(atan2(gx, sqrt(gy * gy + gz * gz)))
        return pitch to roll
    }

    /**
     * Rumbo magnético en grados `[0.0, 360.0)` compensado por inclinación cuando hay gravedad válida
     * (producto vectorial clásico E = M × G, N = G × E) o plano XY en fallback.
     */
    fun computeCompassHeadingDeg(
        gx: Double,
        gy: Double,
        gz: Double,
        mx: Double,
        my: Double,
        mz: Double,
        hasGravity: Boolean,
    ): Double {
        if (mx.isNaN() || my.isNaN() || mz.isNaN()) return Double.NaN
        val mNorm = sqrt(mx * mx + my * my + mz * mz)
        if (mNorm < 1.0) return Double.NaN
        val deg = if (hasGravity) {
            val gNorm = sqrt(gx * gx + gy * gy + gz * gz)
            if (gNorm < 1.0) {
                Math.toDegrees(atan2(-my, mx))
            } else {
                val hx = my * gz - mz * gy
                val hy = mz * gx - mx * gz
                val hz = mx * gy - my * gx
                val hNorm = sqrt(hx * hx + hy * hy + hz * hz)
                if (hNorm < 0.05) return Double.NaN
                val invH = 1.0 / hNorm
                val invG = 1.0 / gNorm
                val ehx = hx * invH
                val ehy = hy * invH
                val ehz = hz * invH
                val ugx = gx * invG
                val ugy = gy * invG
                val ugz = gz * invG
                val nx = ugy * ehz - ugz * ehy
                val ny = ugz * ehx - ugx * ehz
                val _nz = ugx * ehy - ugy * ehx
                val ay = ny
                val ax = ehy
                // Proyección sobre el eje Y del dispositivo en plano horizontal
                Math.toDegrees(atan2(ehx * 0.0 + ehy * 1.0 + ehz * 0.0, nx * 0.0 + ny * 1.0 + _nz * 0.0)).let { raw ->
                    if (raw.isNaN()) Math.toDegrees(atan2(ax, ay)) else raw
                }
            }
        } else {
            Math.toDegrees(atan2(-my, mx))
        }
        return ((deg % 360.0) + 360.0) % 360.0
    }

    /** Detecta riesgo de hielo en calzada (`<= 3 °C`) o vaho en parabrisas (humedad alta cerca del punto de rocío). */
    fun detectEnvironmentalAlert(
        extTempC: Double,
        cabinTempC: Double,
        humidityPct: Double,
    ): EnvironmentalAlert {
        if (!extTempC.isNaN() && extTempC <= 3.0) return EnvironmentalAlert.FROST_RISK
        if (!humidityPct.isNaN() && humidityPct >= 80.0) {
            val refTemp = when {
                !cabinTempC.isNaN() -> cabinTempC
                !extTempC.isNaN() -> extTempC
                else -> Double.NaN
            }
            val dew = computeDewPointC(refTemp, humidityPct)
            if (!dew.isNaN() && !refTemp.isNaN() && abs(refTemp - dew) <= 3.5) {
                return EnvironmentalAlert.FOG_RISK
            }
        }
        return EnvironmentalAlert.NONE
    }

    fun readPassiveNetworkSummary(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return ""
            val active = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(active) ?: return "Offline"
            val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val kind = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "4G/5G"
                else -> "Red"
            }
            if (internet) kind else "$kind (local)"
        }.getOrDefault("")
    }

    fun demoSnapshot(): DeviceSensorSnapshot = DeviceSensorSnapshot(
        hasAccelerometer = true,
        hasGyroscope = true,
        hasBarometer = true,
        hasAmbientTemp = true,
        hasHumidity = true,
        lateralG = 0.08f,
        longitudinalG = 0.05f,
        pitchDeg = 1.8,
        rollDeg = -0.6,
        yawRateDegPerSec = 2.4,
        pressureHpa = 946.2,
        barometricAltitudeM = 582.0,
        ambientTempC = 19.0,
        relativeHumidityPct = 48.0,
        dewPointC = 7.7,
        networkSummary = "4G/5G",
        lastImuSampleMs = System.currentTimeMillis(),
    )
}
