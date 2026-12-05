package com.headqlink.unit.companion

import com.headqlink.unit.companion.ChargingUiFormatter.Phase
import com.headqlink.unit.companion.ChargingUiFormatter.TransitionAction
import com.headqlink.unit.companion.cloud.CompanionCloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class ChargingUiFormatterTest {

    private fun cloudSample(
        socPct: Double = 64.0,
        rangeKm: Double = 285.0,
        charging: Boolean = false,
        pluggedIn: Boolean = false,
        dcPlugged: Boolean = false,
        chargeCompleted: Boolean = false,
        chargePowerKw: Double = Double.NaN,
        chargeRemainMin: Double = Double.NaN,
        batteryVoltage: Double = Double.NaN,
        batteryCurrent: Double = Double.NaN,
        minBatteryTempC: Double = 19.0,
    ) = CompanionCloud.CarData(
        socPct = socPct,
        rangeKm = rangeKm,
        odometerKm = 1234.0,
        interiorTempC = 20.0,
        minBatteryTempC = minBatteryTempC,
        batteryThermalRequest = 0,
        chargeRemainMin = chargeRemainMin,
        locked = true,
        doorsOpen = listOf(false, false, false, false),
        bootOpen = false,
        tyreBars = listOf(2.5, 2.5, 2.5, 2.5),
        tyreWarn = listOf(false, false, false, false),
        charging = charging,
        pluggedIn = pluggedIn,
        chargePowerKw = chargePowerKw,
        carTimeMs = 1_700_000_000_000L,
        dcPlugged = dcPlugged,
        chargeCompleted = chargeCompleted,
        batteryVoltage = batteryVoltage,
        batteryCurrent = batteryCurrent,
    )

    @Test
    fun resolve_normalizesNegativeChargingPowerMagnitude() {
        val state = ChargingUiFormatter.resolve(
            cd = cloudSample(
                charging = true,
                pluggedIn = true,
                dcPlugged = false,
                chargePowerKw = -11.2,
                chargeRemainMin = 75.0,
                batteryVoltage = 402.0,
                batteryCurrent = -27.8,
            ),
            unit = null,
        )
        assertEquals(Phase.CHARGING_AC, state.phase)
        assertTrue(state.isCharging)
        assertEquals(11.2, state.powerKw, 0.01)
        assertEquals(402.0, state.voltageV, 0.01)
        assertEquals(27.8, state.currentA, 0.01)
        assertEquals("75 min -> 1 h 15 min", "1 h 15 min", ChargingUiFormatter.formatDurationMin(state.remainMin))
    }

    @Test
    fun resolve_classifiesDcPausedAndCompletedStates() {
        val dc = ChargingUiFormatter.resolve(
            cd = cloudSample(charging = true, pluggedIn = true, dcPlugged = true, chargePowerKw = 142.5),
            unit = null,
        )
        assertEquals(Phase.CHARGING_DC, dc.phase)
        assertEquals(142.5, dc.powerKw, 0.01)

        val paused = ChargingUiFormatter.resolve(
            cd = cloudSample(charging = false, pluggedIn = true, chargeCompleted = false, chargePowerKw = -0.2),
            unit = null,
        )
        assertEquals(Phase.PLUGGED_PAUSED, paused.phase)
        assertFalse(paused.isCharging)
        assertTrue(paused.powerKw.isNaN())

        val done = ChargingUiFormatter.resolve(
            cd = cloudSample(charging = false, pluggedIn = true, chargeCompleted = true, socPct = 100.0),
            unit = null,
        )
        assertEquals(Phase.COMPLETED, done.phase)
        assertTrue(done.isPlugged)
    }

    @Test
    fun resolve_mergesLiveUnitChargingWithCloudMetadata() {
        val unit = UnitTelemetry.Data(
            receivedAtMs = 1_700_000_050_000L,
            socPct = 72.0,
            rangeKm = 320.0,
            speedKmh = 0.0,
            powerKw = -84.3,
            hvacKw = 0.4,
            auxKw = 0.3,
            acOn = true,
            cabinC = 21.5,
            extC = 14.0,
            charging = true,
            gear = "P",
            tripKm = 0.0,
            tripKwh = 0.0,
            avgKwh100 = 0.0,
        )
        val cloud = cloudSample(
            socPct = 70.0,
            charging = true,
            pluggedIn = true,
            dcPlugged = true,
            chargePowerKw = 80.0,
            chargeRemainMin = 24.0,
            batteryVoltage = 785.0,
            batteryCurrent = 107.4,
            minBatteryTempC = 28.0,
        )
        val state = ChargingUiFormatter.resolve(cloud, unit)
        assertEquals(Phase.CHARGING_DC, state.phase)
        assertTrue(state.fromUnit)
        assertEquals(72.0, state.socPct, 0.01)
        assertEquals(84.3, state.powerKw, 0.01)
        assertEquals(24.0, state.remainMin, 0.01)
        assertEquals(28.0, state.minBatteryTempC, 0.01)
    }

    @Test
    fun formatters_renderPowerEtaAndVoltsAmps() {
        assertEquals("11.2 kW", ChargingUiFormatter.formatPowerKw(-11.24, Locale.US))
        assertEquals("", ChargingUiFormatter.formatPowerKw(0.02, Locale.US))
        assertEquals("42 min", ChargingUiFormatter.formatDurationMin(42.0))
        assertEquals("2 h", ChargingUiFormatter.formatDurationMin(120.0))
        assertEquals("1 h 15 min", ChargingUiFormatter.formatDurationMin(75.0))
        assertEquals("398 V · 28.1 A", ChargingUiFormatter.formatVoltsAmps(398.2, -28.1, Locale.US))

        // 2024-01-01 21:30:00 UTC + 45 min = 22:15 UTC
        val nowUtcMs = 1704144600000L
        assertEquals("22:15", ChargingUiFormatter.formatEtaClock(45.0, nowUtcMs, TimeZone.getTimeZone("UTC")))
        assertEquals("", ChargingUiFormatter.formatEtaClock(0.0, nowUtcMs, TimeZone.getTimeZone("UTC")))
    }

    @Test
    fun adaptivePollingAndTransitionMachine() {
        assertEquals(45_000L, ChargingUiFormatter.nextPollDelayMs(Phase.CHARGING_DC))
        assertEquals(90_000L, ChargingUiFormatter.nextPollDelayMs(Phase.CHARGING_AC))
        assertEquals(300_000L, ChargingUiFormatter.nextPollDelayMs(Phase.PLUGGED_PAUSED))
        assertEquals(0L, ChargingUiFormatter.nextPollDelayMs(Phase.COMPLETED))
        assertEquals(0L, ChargingUiFormatter.nextPollDelayMs(Phase.UNPLUGGED))

        assertEquals(TransitionAction.SHOW_LIVE, ChargingUiFormatter.evaluateTransition(Phase.UNPLUGGED, Phase.CHARGING_AC))
        assertEquals(TransitionAction.SHOW_PAUSED, ChargingUiFormatter.evaluateTransition(Phase.CHARGING_AC, Phase.PLUGGED_PAUSED))
        assertEquals(TransitionAction.NOTIFY_COMPLETED, ChargingUiFormatter.evaluateTransition(Phase.CHARGING_DC, Phase.COMPLETED))
        assertEquals(TransitionAction.CANCEL_LIVE, ChargingUiFormatter.evaluateTransition(Phase.COMPLETED, Phase.COMPLETED))
        assertEquals(TransitionAction.CANCEL_LIVE, ChargingUiFormatter.evaluateTransition(Phase.CHARGING_AC, Phase.UNPLUGGED))
        assertEquals(TransitionAction.NONE, ChargingUiFormatter.evaluateTransition(Phase.UNPLUGGED, Phase.UNPLUGGED))
    }
}
