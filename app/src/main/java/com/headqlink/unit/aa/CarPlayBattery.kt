package com.headqlink.unit.aa

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.ChargeLogEngine
import com.headqlink.unit.extended.ChargeState
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.shilapi.xcertplay.transport.Iap2ElectricVehicle
import com.shilapi.xcertplay.transport.Iap2VehicleProvider
import com.shilapi.xcertplay.transport.Iap2VehicleStatus
import kotlin.math.roundToInt

/**
 * Tells the iPhone, over CarPlay, that this is an electric car and what is left in its battery, for Apple Maps.
 * Experimental and off unless the driver turns it on: it changes how we introduce ourselves to the phone, so if three
 * introductions in a row get no answer it stops trying on its own and CarPlay connects as it always has.
 * Fully electric cars only, like [AaEnergyFeed].
 */
class CarPlayBattery(context: Context) : Iap2VehicleProvider {
    private val context = context.applicationContext
    private val settings = Settings(this.context)
    private val handler = Handler(Looper.getMainLooper())
    private var probing = false

    override fun vehicle(): Iap2ElectricVehicle? {
        if (!settings.carPlayBatteryEnabled || !settings.extendedMode) return null
        val snap = SafeLeapBatteryProbe.snapshot.value
        val profile = ChargeLogEngine.resolveProfile(settings.c10Variant, snap.nominalBatteryKwh, snap.isReev)
        if (profile.isReev) return null
        val unanswered = settings.carPlayBatteryUnanswered
        if (unanswered >= MAX_UNANSWERED) {
            AppLog.w("[QU-CarPlayBattery] the iPhone did not take the car $unanswered times, not trying again")
            return null
        }
        settings.carPlayBatteryUnanswered = unanswered + 1
        return Iap2ElectricVehicle(
            name = "Leapmotor ${profile.modelFamily}",
            ccs2Watts = (profile.peakKw * 1000).roundToInt(),
            type2Watts = (profile.obcMaxKw * 1000).roundToInt(),
        )
    }

    override fun onIdentified(accepted: Boolean) {
        AppLog.i("[QU-CarPlayBattery] the iPhone ${if (accepted) "accepts" else "refuses"} the car")
        settings.carPlayBatteryUnanswered = if (accepted) 0 else MAX_UNANSWERED
    }

    override fun start() {
        AppLog.i("[QU-CarPlayBattery] the iPhone asks for the car's battery")
        handler.post {
            // The panel may be hidden, and then nobody else is reading the battery.
            if (!probing) {
                probing = true
                SafeLeapBatteryProbe.acquire(context)
            }
        }
    }

    override fun stop() {
        sentPct = null
        handler.post {
            if (probing) {
                probing = false
                SafeLeapBatteryProbe.release()
            }
        }
    }

    override fun latest(): Iap2VehicleStatus? {
        val snap = SafeLeapBatteryProbe.snapshot.value
        val status = status(
            profile = ChargeLogEngine.resolveProfile(settings.c10Variant, snap.nominalBatteryKwh, snap.isReev),
            snap = snap,
        ) ?: return null
        val pct = status.batteryPct.roundToInt()
        if (pct != sentPct) AppLog.i("[QU-CarPlayBattery] $status")
        sentPct = pct
        return status
    }

    companion object {
        const val MAX_UNANSWERED = 3
        private const val LOW_PCT = 15.0

        /** Battery % the iPhone has now, null when it has none. For the row in the settings. */
        @Volatile
        var sentPct: Int? = null
            private set

        internal fun status(
            profile: ChargeLogEngine.VehicleChargeProfile,
            snap: SafeLeapBatteryProbe.VehicleSnapshot,
        ): Iap2VehicleStatus? {
            val soc = snap.socPct
            if (profile.isReev || !snap.hasBatteryData || soc <= 0.0) return null
            val capacity = AaEnergyFeed.capacityWh(profile, snap.nominalBatteryKwh)
            val range = snap.evRangeKm.takeIf { !it.isNaN() && it > 0.0 }
            return Iap2VehicleStatus(
                energyWh = (capacity * soc / 100.0).roundToInt(),
                capacityWh = capacity,
                batteryPct = soc,
                rangeKm = range?.roundToInt(),
                // The car only says what it can do with what is left; near empty that says little about a full one.
                fullRangeKm = if (range != null && soc >= 20.0) (range / soc * 10.0).roundToInt() * 10 else profile.wltpRangeKm,
                outsideC = snap.effectiveExteriorTempC.takeIf { !it.isNaN() }?.roundToInt(),
                batteryLow = soc <= LOW_PCT,
                charging = if (snap.chargingStatus >= 0) ChargeState.isCharging(snap.chargingStatus) else null,
            )
        }
    }
}
