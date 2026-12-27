package com.headqlink.unit.aa

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.aap.AapTransport
import com.andrerinas.openheadunit.aap.protocol.messages.EnergyModelSensorEvent
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.ChargeLogEngine
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Keeps Google Maps up to date with the car's battery while Android Auto is connected: sends the [AaEnergyModel] as
 * soon as the phone asks for it and there is a reading, and again when the battery or the weather change. Only reads
 * the car, never commands it. Fully electric cars only: Maps would send a REEV to charge every hundred kilometres.
 */
object AaEnergyFeed {
    /** Battery % that Maps has now, null when it has none. For the row in the settings. */
    val sentPct: Int? get() = sent?.takeIf { transport?.isAlive == true }?.let { (it.energyWh * 100.0 / it.capacityWh).roundToInt() }

    @Volatile
    var lastForecast: AaEnergyForecast? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    @Volatile
    private var transport: AapTransport? = null
    private var settings: Settings? = null
    @Volatile
    private var sent: Sent? = null
    private var probing = false
    private var waitingLogged = false
    private var lastForecastLog = ""

    private data class Sent(val energyWh: Int, val capacityWh: Int, val outsideC: Double, val atMs: Long)

    private val tick = object : Runnable {
        override fun run() {
            val current = transport ?: return
            if (!current.isAlive) return stop()
            sendIfNeeded(current)
            handler.postDelayed(this, if (sent == null) WAIT_MS else TICK_MS)
        }
    }

    /** The phone has asked for the car's energy sheet. */
    fun onRequested(context: Context, settings: Settings, transport: AapTransport) {
        AppLog.i("[QU-Energy] Android Auto asks for the car's energy model")
        handler.post {
            this.settings = settings
            this.transport = transport
            sent = null
            waitingLogged = false
            lastForecast = null
            lastForecastLog = ""
            if (!probing) {
                // The panel may be hidden, and then nobody else is reading the battery.
                probing = true
                SafeLeapBatteryProbe.acquire(context.applicationContext)
            }
            handler.removeCallbacks(tick)
            tick.run()
        }
    }

    private fun stop() {
        handler.removeCallbacks(tick)
        transport = null
        sent = null
        lastForecast = null
        if (probing) {
            probing = false
            SafeLeapBatteryProbe.release()
        }
    }

    private fun sendIfNeeded(transport: AapTransport) {
        val settings = settings ?: return
        if (!settings.mapsBatteryEnabled) return
        val snap = snapshot()
        val soc = snap.socPct
        if (!snap.hasBatteryData || soc <= 0.0) {
            if (!waitingLogged) AppLog.i("[QU-Energy] no battery reading from the car yet, waiting")
            waitingLogged = true
            return
        }
        val profile = ChargeLogEngine.resolveProfile(settings.c10Variant, snap.nominalBatteryKwh, snap.isReev)
        // Announced before the car had answered: a REEV that turned up later still gets nothing.
        if (profile.isReev) return
        val capacity = capacityWh(profile, snap.nominalBatteryKwh)
        val energy = (capacity * soc / 100.0).roundToInt()
        val outside = snap.effectiveExteriorTempC
        val now = SystemClock.elapsedRealtime()
        if (!isDue(sent?.energyWh, sent?.outsideC ?: Double.NaN, now - (sent?.atMs ?: 0L), energy, outside)) return
        val bytes = AaEnergyModel.build(profile, capacity, energy, outside)
        if (!transport.send(EnergyModelSensorEvent(bytes))) return
        sent = Sent(energy, capacity, outside, now)
        AppLog.i(
            "[QU-Energy] sent to Maps: ${soc.roundToInt()} % = $energy of $capacity Wh, " +
                "outside ${if (outside.isNaN()) "?" else outside.roundToInt()} C, ${profile.id}, ${bytes.size} bytes",
        )
    }

    /** Navigation message 0x8008: how Maps thinks the battery will do on the route. */
    fun onForecast(data: ByteArray, offset: Int, length: Int) {
        val forecast = AaEnergyForecast.parse(data, offset, length)
        lastForecast = forecast ?: lastForecast
        val capacity = sent?.capacityWh ?: 0
        val text = forecast?.let { describe(it, capacity) } ?: "empty"
        if (text != lastForecastLog) {
            lastForecastLog = text
            AppLog.i("[QU-Energy] Maps answers: $text")
        }
    }

    internal fun describe(forecast: AaEnergyForecast, capacityWh: Int): String {
        val stops = forecast.stops.joinToString(", ") { stop ->
            val left = when {
                stop.energyWh == null -> "?"
                capacityWh > 0 -> "${(stop.energyWh * 100.0 / capacityWh).roundToInt()} %"
                else -> "${stop.energyWh} Wh"
            }
            val charge = if (stop.chargerWatts > 0) {
                " (charge ${stop.chargeSeconds / 60} min at ${stop.chargerWatts / 1000} kW)"
            } else {
                ""
            }
            "$left in ${stop.meters / 1000} km$charge"
        }
        val empty = forecast.emptyAtMeters?.let { " · empty in ${it / 1000} km" }.orEmpty()
        return (stops + empty).ifBlank { "nothing" }
    }

    internal fun capacityWh(profile: ChargeLogEngine.VehicleChargeProfile, reportedKwh: Double): Int =
        ((if (!reportedKwh.isNaN() && reportedKwh in 20.0..150.0) reportedKwh else profile.nominalKwh) * 1000).roundToInt()

    /** At once if something changed, and every so often anyway in case the phone lost it. */
    internal fun isDue(sentWh: Int?, sentC: Double, ageMs: Long, energyWh: Int, outsideC: Double): Boolean {
        if (sentWh == null || ageMs >= REPEAT_MS) return true
        if (abs(energyWh - sentWh) >= MIN_CHANGE_WH) return true
        return !outsideC.isNaN() && (sentC.isNaN() || abs(outsideC - sentC) >= MIN_CHANGE_C)
    }

    /** On the PC's emulator there is no car: the lab uses the demo one, to try it against the real Android Auto. */
    private fun snapshot(): SafeLeapBatteryProbe.VehicleSnapshot {
        val real = SafeLeapBatteryProbe.snapshot.value
        val emulator = Build.HARDWARE.contains("ranchu") || Build.HARDWARE.contains("goldfish")
        return if (BuildConfig.CAR_LAB && emulator && !real.hasBatteryData) SafeLeapBatteryProbe.demoSnapshot() else real
    }

    private const val TICK_MS = 5_000L
    private const val WAIT_MS = 2_000L
    private const val REPEAT_MS = 30_000L
    private const val MIN_CHANGE_WH = 100
    private const val MIN_CHANGE_C = 2.0
}
