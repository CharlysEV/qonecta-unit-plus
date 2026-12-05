package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CompanionCloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSafetyAlertMonitorTest {

    private fun car(
        socPct: Double = 70.0,
        locked: Boolean? = true,
        doorsOpen: List<Boolean?> = listOf(false, false, false, false),
        bootOpen: Boolean? = false,
        windowsOpen: List<Boolean?> = listOf(false, false, false, false),
        anyWindowOpen: Boolean? = false,
        powerOn: Boolean? = false,
        gear: Int? = 0,
        speedKmh: Double = 0.0,
        charging: Boolean = false,
        pluggedIn: Boolean = false,
        chargeCompleted: Boolean = false,
        climateActive: Boolean? = false,
    ) = CompanionCloud.CarData(
        socPct = socPct,
        rangeKm = 280.0,
        odometerKm = 5000.0,
        interiorTempC = 21.0,
        locked = locked,
        doorsOpen = doorsOpen,
        bootOpen = bootOpen,
        tyreBars = listOf(2.5, 2.5, 2.7, 2.7),
        tyreWarn = listOf(false, false, false, false),
        charging = charging,
        pluggedIn = pluggedIn,
        chargePowerKw = if (charging) 11.0 else 0.0,
        carTimeMs = 1_700_000_000_000L,
        chargeCompleted = chargeCompleted,
        speedKmh = speedKmh,
        gear = gear,
        powerOn = powerOn,
        windowsOpen = windowsOpen,
        anyWindowOpen = anyWindowOpen,
        climateActive = climateActive,
    )

    @Test
    fun a1_openCarEvaluatesLockedStateSuppressedWhenDrivingAndRespects5MinGrace() {
        val clean = VehicleSafetyAlertMonitor.evaluateOpenCar("V1", car(), null)
        assertFalse(clean.hasIssue)
        assertEquals("", clean.signature)

        val driving = VehicleSafetyAlertMonitor.evaluateOpenCar(
            "V1",
            car(locked = false, powerOn = true, gear = 1, speedKmh = 32.0),
            null,
        )
        assertFalse(driving.hasIssue)

        val openParked = VehicleSafetyAlertMonitor.evaluateOpenCar(
            "V1",
            car(locked = false, anyWindowOpen = true, bootOpen = true),
            null,
        )
        assertTrue(openParked.hasIssue)
        assertTrue(openParked.unlocked)
        assertTrue(openParked.windowsOpen)
        assertTrue(openParked.bootOpen)

        val t0 = 1_700_000_000_000L
        val first = VehicleSafetyAlertMonitor.shouldAlertAfterGrace(
            "", 0L, "", 0L, openParked.signature, t0,
            VehicleSafetyAlertMonitor.OPEN_GRACE_MS, VehicleSafetyAlertMonitor.OPEN_COOLDOWN_MS,
        )
        assertEquals(VehicleSafetyAlertMonitor.GraceAction.RECORD_FIRST_SEEN, first.action)

        val tooSoon = VehicleSafetyAlertMonitor.shouldAlertAfterGrace(
            openParked.signature, t0, "", 0L, openParked.signature, t0 + 120_000L,
            VehicleSafetyAlertMonitor.OPEN_GRACE_MS, VehicleSafetyAlertMonitor.OPEN_COOLDOWN_MS,
        )
        assertEquals(VehicleSafetyAlertMonitor.GraceAction.WAIT, tooSoon.action)

        val afterGrace = VehicleSafetyAlertMonitor.shouldAlertAfterGrace(
            openParked.signature, t0, "", 0L, openParked.signature, t0 + 5L * 60_000L,
            VehicleSafetyAlertMonitor.OPEN_GRACE_MS, VehicleSafetyAlertMonitor.OPEN_COOLDOWN_MS,
        )
        assertEquals(VehicleSafetyAlertMonitor.GraceAction.NOTIFY, afterGrace.action)

        val cooldown = VehicleSafetyAlertMonitor.shouldAlertAfterGrace(
            openParked.signature, t0, openParked.signature, t0 + 5L * 60_000L, openParked.signature, t0 + 30L * 60_000L,
            VehicleSafetyAlertMonitor.OPEN_GRACE_MS, VehicleSafetyAlertMonitor.OPEN_COOLDOWN_MS,
        )
        assertEquals(VehicleSafetyAlertMonitor.GraceAction.WAIT, cooldown.action)
    }

    @Test
    fun a2_chargeInterruptedAlertsBelow80AndClearsOnCompletionOrResume() {
        val paused52 = ChargingUiFormatter.resolve(car(socPct = 52.0, charging = false, pluggedIn = true), null)
        val dcStop = VehicleSafetyAlertMonitor.evaluateChargeInterrupted(ChargingUiFormatter.Phase.CHARGING_DC, paused52)
        assertTrue(dcStop.shouldAlert)
        assertTrue(dcStop.wasDc)

        val paused90 = ChargingUiFormatter.resolve(car(socPct = 90.0, charging = false, pluggedIn = true), null)
        val highStop = VehicleSafetyAlertMonitor.evaluateChargeInterrupted(ChargingUiFormatter.Phase.CHARGING_AC, paused90)
        assertFalse(highStop.shouldAlert)
        assertTrue(highStop.shouldClear)

        val completed = ChargingUiFormatter.resolve(car(socPct = 95.0, charging = false, pluggedIn = true, chargeCompleted = true), null)
        val doneEval = VehicleSafetyAlertMonitor.evaluateChargeInterrupted(ChargingUiFormatter.Phase.CHARGING_AC, completed)
        assertFalse(doneEval.shouldAlert)
        assertTrue(doneEval.shouldClear)

        val unplugged = ChargingUiFormatter.resolve(car(socPct = 52.0, charging = false, pluggedIn = false), null)
        val unplugEval = VehicleSafetyAlertMonitor.evaluateChargeInterrupted(ChargingUiFormatter.Phase.CHARGING_DC, unplugged)
        assertFalse(unplugEval.shouldAlert)
        assertTrue(unplugEval.shouldClear)
    }

    @Test
    fun a3_climateLeftOnAndLowReserveLogic() {
        val pluggedClimate = VehicleSafetyAlertMonitor.evaluateClimateLeftOn(
            "V1",
            car(socPct = 20.0, pluggedIn = true, climateActive = true),
            null,
            remoteClimateActive = true,
        )
        assertFalse(pluggedClimate.shouldAlert)

        val unpluggedNormal = VehicleSafetyAlertMonitor.evaluateClimateLeftOn(
            "V1",
            car(socPct = 60.0, pluggedIn = false, climateActive = true),
            null,
            remoteClimateActive = false,
        )
        assertTrue(unpluggedNormal.shouldAlert)
        assertFalse(unpluggedNormal.immediate)

        val unpluggedLow = VehicleSafetyAlertMonitor.evaluateClimateLeftOn(
            "V1",
            car(socPct = 22.0, pluggedIn = false, climateActive = true),
            null,
            remoteClimateActive = false,
        )
        assertTrue(unpluggedLow.shouldAlert)
        assertTrue(unpluggedLow.immediate)

        assertEquals("V1|reserve", VehicleSafetyAlertMonitor.evaluateLowReserve("V1", car(socPct = 13.0), null))
        assertEquals("", VehicleSafetyAlertMonitor.evaluateLowReserve("V1", car(socPct = 13.0, pluggedIn = true), null))
        assertEquals("", VehicleSafetyAlertMonitor.evaluateLowReserve("V1", car(socPct = 20.0), null))
    }

    @Test
    fun staleCloudReadIsNotTrustedForAlerts() {
        val now = 1_800_000_000_000L
        assertTrue(VehicleSafetyAlertMonitor.isCloudReadFresh(now - 2 * 60_000L, now))
        assertFalse(VehicleSafetyAlertMonitor.isCloudReadFresh(now - 18 * 60_000L, now))
        assertFalse(VehicleSafetyAlertMonitor.isCloudReadFresh(0L, now))
    }

    @Test
    fun climateOnInAnOldReportIsNotARunningClimate() {
        val now = 1_800_000_000_000L
        assertTrue(VehicleSafetyAlertMonitor.isClimateReportFresh(now - 5 * 60_000L, now))
        assertFalse(VehicleSafetyAlertMonitor.isClimateReportFresh(now - 40 * 60_000L, now))
        assertTrue("unknown report time is accepted", VehicleSafetyAlertMonitor.isClimateReportFresh(0L, now))
    }
}
