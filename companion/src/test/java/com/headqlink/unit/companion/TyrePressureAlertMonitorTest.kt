package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CompanionCloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TyrePressureAlertMonitorTest {

    private fun carWithTyres(
        bars: List<Double>,
        warn: List<Boolean> = listOf(false, false, false, false),
    ) = CompanionCloud.CarData(
        socPct = 72.0,
        rangeKm = 300.0,
        odometerKm = 1234.0,
        interiorTempC = 20.0,
        locked = true,
        doorsOpen = listOf(false, false, false, false),
        bootOpen = false,
        tyreBars = bars,
        tyreWarn = warn,
        charging = false,
        pluggedIn = false,
        chargePowerKw = 0.0,
        carTimeMs = 1_700_000_000_000L,
    )

    @Test
    fun evaluateDetectsLowColdPressureAndTpmsWarningsPerAxle() {
        val c10 = LeapmotorVehicleCatalog.C10_PROMAX // Del. 2.5 (< 2.20 baja), Tras. 2.7 (< 2.40 baja)

        val ok = TyrePressureAlertMonitor.evaluate("VIN1", carWithTyres(listOf(2.45, 2.50, 2.65, 2.70)), c10)
        assertTrue(ok.issues.isEmpty())
        assertEquals("", ok.signature)

        val frontLow = TyrePressureAlertMonitor.evaluate("VIN1", carWithTyres(listOf(2.15, 2.50, 2.65, 2.70)), c10)
        assertEquals(1, frontLow.issues.size)
        assertEquals(0, frontLow.issues[0].index)
        assertTrue(frontLow.issues[0].isLow)
        assertEquals("VIN1|0", frontLow.signature)

        val rearLow = TyrePressureAlertMonitor.evaluate("VIN1", carWithTyres(listOf(2.50, 2.50, 2.35, 2.70)), c10)
        assertEquals(1, rearLow.issues.size)
        assertEquals(2, rearLow.issues[0].index)
        assertEquals(2.7, rearLow.issues[0].recommendedBar, 0.001)
        assertEquals("VIN1|2", rearLow.signature)

        val tpmsOnly = TyrePressureAlertMonitor.evaluate(
            "VIN1",
            carWithTyres(listOf(2.45, 2.45, 2.65, 2.65), listOf(false, false, false, true)),
            c10,
        )
        assertEquals(1, tpmsOnly.issues.size)
        assertEquals(3, tpmsOnly.issues[0].index)
        assertTrue(tpmsOnly.issues[0].tpmsAlert)
        assertFalse(tpmsOnly.issues[0].isLow)
    }

    @Test
    fun shouldNotifyRespectsCooldownAndWheelChanges() {
        val t0 = 1_700_000_000_000L
        assertFalse(TyrePressureAlertMonitor.shouldNotify("", 0L, "", t0))
        assertTrue(TyrePressureAlertMonitor.shouldNotify("", 0L, "VIN1|0", t0))
        assertFalse(TyrePressureAlertMonitor.shouldNotify("VIN1|0", t0, "VIN1|0", t0 + 3600_000L))
        assertTrue(TyrePressureAlertMonitor.shouldNotify("VIN1|0", t0, "VIN1|0,2", t0 + 3600_000L))
        assertTrue(TyrePressureAlertMonitor.shouldNotify("VIN1|0", t0, "VIN1|0", t0 + 6L * 3600_000L))
    }
}
