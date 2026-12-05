package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CompanionCloud
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Normalización pura de estado, potencia, tiempo restante y máquina de transiciones de carga
 * para la app, el widget y la notificación en tiempo real (sin dependencias Android).
 */
object ChargingUiFormatter {

    enum class Phase {
        UNPLUGGED,
        CHARGING_AC,
        CHARGING_DC,
        PLUGGED_PAUSED,
        COMPLETED,
    }

    enum class TransitionAction {
        SHOW_LIVE,
        SHOW_PAUSED,
        NOTIFY_COMPLETED,
        CANCEL_LIVE,
        NONE,
    }

    data class ChargingViewState(
        val phase: Phase,
        val socPct: Double,
        val rangeKm: Double,
        val powerKw: Double,
        val voltageV: Double,
        val currentA: Double,
        val remainMin: Double,
        val minBatteryTempC: Double,
        val preconditioning: Boolean,
        val updatedAtMs: Long,
        val fromUnit: Boolean,
    ) {
        val isCharging: Boolean get() = phase == Phase.CHARGING_AC || phase == Phase.CHARGING_DC
        val isPlugged: Boolean get() = phase != Phase.UNPLUGGED
    }

    private const val MIN_MEANINGFUL_KW = 0.05
    const val POLL_DC_MS = 45_000L
    const val POLL_AC_MS = 90_000L
    const val POLL_PAUSED_MS = 300_000L

    fun resolve(cd: CompanionCloud.CarData?, unit: UnitTelemetry.Data?): ChargingViewState {
        val unitCharging = unit != null && unit.charging
        if (unitCharging && unit != null) {
            val phase = if (cd?.dcPlugged == true) Phase.CHARGING_DC else Phase.CHARGING_AC
            val soc = validOrFallback(unit.socPct, cd?.socPct)
            val range = validOrFallback(unit.rangeKm, cd?.rangeKm)
            val kw = normalizePowerKw(unit.powerKw, cd?.chargePowerKw ?: Double.NaN)
            val volts = cd?.batteryVoltage?.takeUnless { it.isNaN() || it <= 0.0 } ?: Double.NaN
            val amps = cd?.batteryCurrent?.takeUnless { it.isNaN() }?.let { abs(it) }?.takeIf { it >= 0.05 } ?: Double.NaN
            return ChargingViewState(
                phase = phase,
                socPct = soc,
                rangeKm = range,
                powerKw = kw,
                voltageV = volts,
                currentA = amps,
                remainMin = cd?.chargeRemainMin ?: Double.NaN,
                minBatteryTempC = cd?.minBatteryTempC ?: Double.NaN,
                preconditioning = (cd?.batteryThermalRequest ?: 0) > 0,
                updatedAtMs = unit.receivedAtMs,
                fromUnit = true,
            )
        }

        val phase = when {
            cd == null -> Phase.UNPLUGGED
            cd.charging && cd.dcPlugged -> Phase.CHARGING_DC
            cd.charging -> Phase.CHARGING_AC
            cd.pluggedIn && cd.chargeCompleted -> Phase.COMPLETED
            cd.pluggedIn -> Phase.PLUGGED_PAUSED
            else -> Phase.UNPLUGGED
        }
        val soc = validOrFallback(unit?.socPct ?: Double.NaN, cd?.socPct)
        val range = validOrFallback(unit?.rangeKm ?: Double.NaN, cd?.rangeKm)
        val isActivelyCharging = phase == Phase.CHARGING_AC || phase == Phase.CHARGING_DC
        val kw = if (isActivelyCharging) {
            normalizePowerKw(cd?.chargePowerKw ?: Double.NaN, Double.NaN)
        } else {
            Double.NaN
        }
        val volts = if (isActivelyCharging) {
            cd?.batteryVoltage?.takeUnless { it.isNaN() || it <= 0.0 } ?: Double.NaN
        } else {
            Double.NaN
        }
        val amps = if (isActivelyCharging) {
            cd?.batteryCurrent?.takeUnless { it.isNaN() }?.let { abs(it) }?.takeIf { it >= 0.05 } ?: Double.NaN
        } else {
            Double.NaN
        }
        val ts = listOfNotNull(cd?.carTimeMs?.takeIf { it > 0L }, unit?.receivedAtMs?.takeIf { it > 0L }).maxOrNull() ?: 0L
        return ChargingViewState(
            phase = phase,
            socPct = soc,
            rangeKm = range,
            powerKw = kw,
            voltageV = volts,
            currentA = amps,
            remainMin = if (isActivelyCharging) cd?.chargeRemainMin ?: Double.NaN else Double.NaN,
            minBatteryTempC = cd?.minBatteryTempC ?: Double.NaN,
            preconditioning = (cd?.batteryThermalRequest ?: 0) > 0,
            updatedAtMs = ts,
            fromUnit = false,
        )
    }

    private fun validOrFallback(primary: Double, fallback: Double?): Double {
        if (!primary.isNaN() && !primary.isInfinite()) return primary
        if (fallback != null && !fallback.isNaN() && !fallback.isInfinite()) return fallback
        return Double.NaN
    }

    private fun normalizePowerKw(primary: Double, fallback: Double): Double {
        if (!primary.isNaN() && !primary.isInfinite()) {
            val mag = abs(primary)
            if (mag >= MIN_MEANINGFUL_KW) return mag
        }
        if (!fallback.isNaN() && !fallback.isInfinite()) {
            val mag = abs(fallback)
            if (mag >= MIN_MEANINGFUL_KW) return mag
        }
        return Double.NaN
    }

    fun formatPowerKw(kw: Double, locale: Locale = Locale.getDefault()): String {
        if (kw.isNaN() || kw.isInfinite() || abs(kw) < MIN_MEANINGFUL_KW) return ""
        return String.format(locale, "%.1f kW", abs(kw))
    }

    fun formatDurationMin(remainMin: Double): String {
        if (remainMin.isNaN() || remainMin.isInfinite() || remainMin <= 0.0) return ""
        val total = remainMin.roundToInt().coerceAtLeast(1)
        if (total < 60) return "$total min"
        val h = total / 60
        val m = total % 60
        return if (m == 0) "$h h" else "$h h $m min"
    }

    fun formatEtaClock(
        remainMin: Double,
        nowMs: Long,
        tz: TimeZone = TimeZone.getDefault(),
    ): String {
        if (remainMin.isNaN() || remainMin.isInfinite() || remainMin <= 0.0 || remainMin > 72.0 * 60.0 || nowMs <= 0L) {
            return ""
        }
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMs + (remainMin.roundToInt().toLong() * 60_000L)
        }
        return String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    fun formatVoltsAmps(
        voltageV: Double,
        currentA: Double,
        locale: Locale = Locale.getDefault(),
    ): String {
        val hasV = !voltageV.isNaN() && !voltageV.isInfinite() && voltageV > 0.0
        val hasA = !currentA.isNaN() && !currentA.isInfinite() && abs(currentA) >= 0.05
        return when {
            hasV && hasA -> String.format(locale, "%.0f V · %.1f A", voltageV, abs(currentA))
            hasV -> String.format(locale, "%.0f V", voltageV)
            hasA -> String.format(locale, "%.1f A", abs(currentA))
            else -> ""
        }
    }

    fun nextPollDelayMs(phase: Phase): Long = when (phase) {
        Phase.CHARGING_DC -> POLL_DC_MS
        Phase.CHARGING_AC -> POLL_AC_MS
        Phase.PLUGGED_PAUSED -> POLL_PAUSED_MS
        Phase.COMPLETED, Phase.UNPLUGGED -> 0L
    }

    fun evaluateTransition(prev: Phase, next: Phase): TransitionAction = when (next) {
        Phase.CHARGING_AC, Phase.CHARGING_DC -> TransitionAction.SHOW_LIVE
        Phase.PLUGGED_PAUSED -> TransitionAction.SHOW_PAUSED
        Phase.COMPLETED -> {
            if (prev == Phase.CHARGING_AC || prev == Phase.CHARGING_DC) {
                TransitionAction.NOTIFY_COMPLETED
            } else {
                TransitionAction.CANCEL_LIVE
            }
        }
        Phase.UNPLUGGED -> {
            if (prev != Phase.UNPLUGGED) TransitionAction.CANCEL_LIVE else TransitionAction.NONE
        }
    }
}
