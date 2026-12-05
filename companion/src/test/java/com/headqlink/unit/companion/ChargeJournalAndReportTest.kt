package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CompanionCloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeJournalAndReportTest {

    private fun sampleCar(soc: Double = 64.0) = CompanionCloud.CarData(
        socPct = soc,
        rangeKm = 290.0,
        odometerKm = 7350.0,
        interiorTempC = 19.0,
        minBatteryTempC = 14.0,
        locked = true,
        doorsOpen = listOf(false, false, false, false),
        bootOpen = false,
        tyreBars = listOf(2.50, 2.15, 2.70, 2.72),
        tyreWarn = listOf(false, false, false, false),
        charging = false,
        pluggedIn = false,
        chargePowerKw = 0.0,
        carTimeMs = 1_700_000_000_000L,
    )

    @Test
    fun estimateToTargetAndSoonReachedAlertsWork() {
        val est = ChargeSessionJournal.estimateToTarget(
            currentSoc = 50.0,
            targetPct = 80,
            nominalKwh = 81.9,
            homeEurKwh = 0.16,
            dcEurKwh = 0.42,
        )!!
        assertEquals(30.0, est.missingPct, 0.01)
        assertEquals(24.57, est.missingKwh, 0.05)
        assertEquals(3.93, est.homeCostEur, 0.05)
        assertEquals(10.32, est.dcCostEur, 0.05)

        val active = ChargeSessionJournal.ActiveSession(
            vinTail = "8395",
            startMs = 1_700_000_000_000L,
            startSoc = 40.0,
            lastSoc = 76.0,
            lastMs = 1_700_001_000_000L,
            peakKw = 120.0,
            isDc = true,
            nominalKwh = 81.9,
        )
        // Quedan 4% (~3.28 kWh) a 40 kW -> ~5 min: debe disparar notifySoon
        val soon = ChargeSessionJournal.evaluateTargetAlert(active, 76.0, 40.0, 80, isCharging = true)
        assertTrue(soon.notifySoon)
        assertFalse(soon.notifyReached)
        assertTrue(soon.etaMinToTarget in 4..6)

        val reached = ChargeSessionJournal.evaluateTargetAlert(active, 80.5, 25.0, 80, isCharging = true)
        assertFalse(reached.notifySoon)
        assertTrue(reached.notifyReached)

        // Al 100 % no avisa objetivo intermedio
        val target100 = ChargeSessionJournal.evaluateTargetAlert(active, 99.0, 10.0, 100, isCharging = true)
        assertFalse(target100.notifySoon)
        assertFalse(target100.notifyReached)

        // Objetivo exacto personalizado (p. ej. 87 %)
        val est87 = ChargeSessionJournal.estimateToTarget(80.0, 87, 81.9, 0.16, 0.42)!!
        assertEquals(7.0, est87.missingPct, 0.01)
        val soon87 = ChargeSessionJournal.evaluateTargetAlert(active, 85.0, 22.0, 87, isCharging = true)
        assertTrue(soon87.notifySoon)
        assertFalse(soon87.notifyReached)
        val reached87 = ChargeSessionJournal.evaluateTargetAlert(active, 87.2, 22.0, 87, isCharging = true)
        assertTrue(reached87.notifyReached)
    }

    @Test
    fun finalizeSessionFiltersNoiseAndComputesAcDcSummary() {
        val activeDc = ChargeSessionJournal.ActiveSession(
            vinTail = "8395",
            startMs = 1_700_000_000_000L,
            startSoc = 30.0,
            lastSoc = 80.0,
            lastMs = 1_700_001_500_000L,
            peakKw = 165.0,
            isDc = true,
            nominalKwh = 81.9,
        )
        assertNull(ChargeSessionJournal.finalizeSessionIfMeaningful(activeDc, 1_700_000_060_000L, 30.5, 0.16, 0.42))

        val rec = ChargeSessionJournal.finalizeSessionIfMeaningful(activeDc, 1_700_001_500_000L, 80.0, 0.16, 0.42)
        assertNotNull(rec)
        assertEquals(40.95, rec!!.addedKwh, 0.05)
        assertEquals(17.20, rec.costEur, 0.05)

        val summary = ChargeSessionJournal.summarizeLastDays(listOf(rec), 1_700_002_000_000L, 30)
        assertEquals(1, summary.sessions)
        assertEquals(0, summary.acCount)
        assertEquals(1, summary.dcCount)
        assertEquals(40.95, summary.totalKwh, 0.05)
        assertEquals(17.20, summary.totalCostEur, 0.05)
    }

    @Test
    fun parkingMemoRemainingMinutesAndReportCsvExportWork() {
        val t0 = 1_700_000_000_000L
        val memo = ParkingMemoStore.ParkingMemo("Planta -2 · B14", parkedAtMs = t0, durationMin = 60)
        assertEquals(15, ParkingMemoStore.remainingMinutes(memo, t0 + 45L * 60_000L))
        assertEquals(-5, ParkingMemoStore.remainingMinutes(memo, t0 + 65L * 60_000L))
        assertEquals(Int.MIN_VALUE, ParkingMemoStore.remainingMinutes(memo.copy(durationMin = 0), t0 + 10_000L))

        val session = ChargeSessionJournal.ChargeSessionRecord(
            id = 1L,
            vinTail = "8395",
            startMs = t0 - 3600_000L,
            endMs = t0,
            startSoc = 50.0,
            endSoc = 80.0,
            addedKwh = 24.57,
            peakKw = 11.0,
            isDc = false,
            unitEurKwh = 0.16,
            costEur = 3.93,
        )
        val trips = VehicleReportExporter.TripStatsSnapshot(tripCount = 12, totalKm = 340.5, totalKwh = 56.2, totalCostEur = 8.99)
        val csv = VehicleReportExporter.buildCsv(LeapmotorVehicleCatalog.C10_PROMAX, sampleCar(), listOf(session), trips, t0)
        assertTrue(csv.startsWith("\uFEFFsection,item,value,unit,notes"))
        assertTrue(csv.contains("Leapmotor C10 ProMax"))
        assertTrue(csv.contains("tyres,FR,2.15,bar,rec=2.5 status=low"))
        assertTrue(csv.contains("1,"))
        assertTrue(csv.contains("8395"))

        val txt = VehicleReportExporter.buildTextSummary(LeapmotorVehicleCatalog.C10_PROMAX, sampleCar(), listOf(session), trips, t0)
        assertTrue(txt.contains("Qonecta Companion"))
        assertTrue(txt.contains("340.5 km"))
    }

    @Test
    fun estimateRangeAtTargetKmScalesAndValidatesInputs() {
        assertEquals(368, MyCarTab.estimateRangeAtTargetKm(78.5, 328.0, 88, 420))
        assertEquals(418, MyCarTab.estimateRangeAtTargetKm(78.5, 328.0, 100, 420))
        // Clamped target range to [50, 100]
        assertEquals(209, MyCarTab.estimateRangeAtTargetKm(78.5, 328.0, 30, 420))
        assertEquals(418, MyCarTab.estimateRangeAtTargetKm(78.5, 328.0, 120, 420))
        // Capped at 1.5x WLTP range
        assertEquals(630, MyCarTab.estimateRangeAtTargetKm(10.0, 100.0, 100, 420))
        // Null on missing, NaN, low SOC (< 5%), or non-positive range
        assertNull(MyCarTab.estimateRangeAtTargetKm(null, 328.0, 80, 420))
        assertNull(MyCarTab.estimateRangeAtTargetKm(Double.NaN, 328.0, 80, 420))
        assertNull(MyCarTab.estimateRangeAtTargetKm(4.9, 20.0, 80, 420))
        assertNull(MyCarTab.estimateRangeAtTargetKm(50.0, null, 80, 420))
        assertNull(MyCarTab.estimateRangeAtTargetKm(50.0, Double.NaN, 80, 420))
        assertNull(MyCarTab.estimateRangeAtTargetKm(50.0, 0.0, 80, 420))
    }
}
