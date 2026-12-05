package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSessionTrackerTest {

    @Test
    fun physicsModelProducesPositivePowerCruisingAndNegativeRegenBraking() {
        val cruise = TripSessionTracker.estimatePowerBreakdown(speedKmh = 100.0, accelMs2 = 0.0, hvacKw = 0.5)
        assertTrue("Cruising at 100 km/h should consume ~15..25 kW, got ${cruise.netKw}", cruise.netKw in 12.0..28.0)
        assertEquals(0.0, cruise.regenKw, 0.001)

        val brake = TripSessionTracker.estimatePowerBreakdown(speedKmh = 90.0, accelMs2 = -2.2, hvacKw = 0.5)
        assertTrue("Braking hard at 90 km/h should regenerate energy, got ${brake.netKw}", brake.netKw < -10.0)
        assertTrue("regenKw should be positive during braking", brake.regenKw > 15.0)
    }

    @Test
    fun liftOffAtCityPaceShowsMeaningfulRegen() {
        // Lifting off at 50 km/h (about -0.8 m/s²) regenerates roughly 15 kW on the C10 cluster (#112).
        val liftOff = TripSessionTracker.estimatePowerBreakdown(speedKmh = 50.0, accelMs2 = -0.8, hvacKw = 0.0)
        assertTrue("got ${liftOff.regenKw}", liftOff.regenKw in 13.0..17.0)
    }

    @Test
    fun integratesDriveAndArchivesTripOnPark() {
        val tracker = TripSessionTracker()
        var elapsed = 10_000L
        var wall = 1_760_000_000_000L
        // Simulate 45 seconds of cruising at 72 km/h (= 0.9 km)
        for (i in 0..9) {
            tracker.onSample(
                context = null,
                elapsedMs = elapsed,
                wallMs = wall,
                speedKmh = 72.0,
                socPct = 80.0 - i * 0.1,
                gear = 4,
                cabinTempC = 22.0,
                extTempC = 18.0,
            )
            elapsed += 5_000L
            wall += 5_000L
        }
        val active = tracker.snapshot(wall)
        assertTrue("Active trip distance should be ~0.9 km, got ${active.tripDistanceKm}", active.tripDistanceKm in 0.8..1.05)
        assertTrue("Active trip energy should be positive", active.tripEnergyKwh > 0.05)
        assertEquals(0, active.savedTrips.size)

        // Shift to P at 0 km/h -> auto-archives trip locally
        val parked = tracker.onSample(
            context = null,
            elapsedMs = elapsed,
            wallMs = wall,
            speedKmh = 0.0,
            socPct = 79.0,
            gear = 0,
            cabinTempC = 22.0,
            extTempC = 18.0,
        )
        assertEquals(1, parked.savedTrips.size)
        assertTrue(parked.savedTrips[0].distanceKm >= 0.8)
        assertEquals(0.0, parked.tripDistanceKm, 0.001)
    }

    @Test
    fun computesCostSavingsCo2And14DayDistribution() {
        assertEquals(1.60, TripSessionTracker.electricCostEur(10.0), 0.01)
        assertEquals(11.34, TripSessionTracker.petrolCostEur(100.0), 0.02)
        assertEquals(16.2, TripSessionTracker.co2AvoidedKg(100.0), 0.05)

        val demo = TripSessionTracker.demoMetrics()
        assertEquals(TripSessionTracker.POWER_HISTORY_MAX, demo.powerHistoryKw.size)
        assertEquals(TripSessionTracker.DAYS_14, demo.dailyKm14.size)
        assertEquals(3, demo.savedTrips.size)
        assertTrue(demo.energySplit.totalUsedKwh > 3.0)
        assertTrue(demo.energySplit.recoveredKwh > 0.2)
    }

    @Test
    fun tracksElevationGainAndNmeaGpsPointsAndZerosHvacWhenAcOff() {
        val tracker = TripSessionTracker()
        var elapsed = 5_000L
        var wall = 1_760_000_000_000L
        for (i in 0..8) {
            tracker.onSample(
                context = null,
                elapsedMs = elapsed,
                wallMs = wall,
                speedKmh = 72.0,
                socPct = 80.0 - i * 0.1,
                gear = 4,
                cabinTempC = 22.0,
                extTempC = 8.0,
                acOn = false,
                altitudeM = 600.0 + i * 5.0,
                gpsLat = 40.4168 + i * 0.002,
                gpsLon = -3.7038,
            )
            elapsed += 5_000L
            wall += 5_000L
        }
        val active = tracker.snapshot(wall)
        assertEquals(0.0, active.hvacPowerKw, 0.001)
        assertEquals(0.0, active.energySplit.hvacKwh, 0.001)
        assertTrue("Elevation gain should be ~40m, got ${active.tripElevationGainM}", active.tripElevationGainM in 35.0..45.0)

        val parked = tracker.onSample(
            context = null,
            elapsedMs = elapsed,
            wallMs = wall,
            speedKmh = 0.0,
            socPct = 79.0,
            gear = 0,
            cabinTempC = 22.0,
            extTempC = 8.0,
            acOn = false,
        )
        assertEquals(1, parked.savedTrips.size)
        assertTrue(parked.savedTrips[0].elevationGainM >= 35.0)
        assertTrue("Should capture multiple spaced GPS track points", parked.savedTrips[0].gpsTrack.size >= 4)
        assertTrue("Archived trip must preserve non-empty energy split", parked.savedTrips[0].effectiveEnergySplit().totalUsedKwh > 0.0)
    }

    @Test
    fun legacyTripRecordComputesProportionalEnergySplitFallback() {
        val legacy = TripSessionTracker.TripRecord(
            id = 1L,
            startTimeMs = 1_760_000_000_000L,
            endTimeMs = 1_760_000_300_000L,
            distanceKm = 5.0,
            durationSec = 300L,
            avgSpeedKmh = 60.0,
            maxSpeedKmh = 85.0,
            energyKwh = 0.85,
            recoveredKwh = 0.12,
            avgKwh100 = 17.0,
            startSoc = 70.0,
            endSoc = 69.0,
        )
        val split = legacy.effectiveEnergySplit()
        assertEquals(0.85 + 0.12, split.totalUsedKwh, 0.02)
        assertEquals(0.12, split.recoveredKwh, 0.001)
        assertTrue(split.airKwh > 0.0 && split.rollingKwh > 0.0 && split.accelKwh > 0.0)
    }

    @Test
    fun nmeaCallbacksBetweenSpeedSamplesDoNotZeroRegeneration() {
        val tracker = TripSessionTracker()
        var elapsed = 10_000L
        var wall = 1_760_000_000_000L
        val speeds = listOf(80.0, 78.0, 76.0, 74.0, 72.0)

        for ((idx, spd) in speeds.withIndex()) {
            val speedSnap = tracker.onSample(
                context = null,
                elapsedMs = elapsed,
                wallMs = wall,
                speedKmh = spd,
                socPct = 70.0,
                gear = 4,
                cabinTempC = 22.0,
                extTempC = 18.0,
                speedSampleFresh = true,
            )
            if (idx >= 1) {
                assertTrue(
                    "Braking speed sample $spd should stay regenerating, got ${speedSnap.instantPowerKw}",
                    speedSnap.instantPowerKw < -10.0,
                )
            }
            if (idx >= 1) {
                // Two NMEA callbacks between 250ms speed polls with speedSampleFresh = false
                for (nmeaStep in 1..2) {
                    val nmeaSnap = tracker.onSample(
                        context = null,
                        elapsedMs = elapsed + nmeaStep * 80L,
                        wallMs = wall + nmeaStep * 80L,
                        speedKmh = spd,
                        socPct = 70.0,
                        gear = 4,
                        cabinTempC = 22.0,
                        extTempC = 18.0,
                        altitudeM = 600.0,
                        gpsLat = 40.4168,
                        gpsLon = -3.7038,
                        speedSampleFresh = false,
                    )
                    assertTrue(
                        "NMEA pulse must not zero regeneration, got ${nmeaSnap.instantPowerKw}",
                        nmeaSnap.instantPowerKw < -10.0,
                    )
                }
            }
            elapsed += 250L
            wall += 250L
        }
        val fin = tracker.snapshot(wall)
        assertTrue("Recovered energy should accumulate during braking, got ${fin.tripRecoveredKwh}", fin.tripRecoveredKwh > 0.0)
    }

    @Test
    fun quantizedSpeedRegenDoesNotFlickerToZeroAndCruisingDecaysToPositive() {
        val tracker = TripSessionTracker()
        var elapsed = 10_000L
        var wall = 1_760_000_000_000L
        val quantizedBraking = listOf(70.0, 70.0, 68.0, 68.0, 66.0, 66.0, 64.0, 64.0)

        for ((idx, spd) in quantizedBraking.withIndex()) {
            val snap = tracker.onSample(
                context = null,
                elapsedMs = elapsed,
                wallMs = wall,
                speedKmh = spd,
                socPct = 70.0,
                gear = 4,
                cabinTempC = 22.0,
                extTempC = 18.0,
                speedSampleFresh = true,
            )
            if (idx >= 2) {
                assertTrue(
                    "Quantized braking at idx=$idx (spd=$spd) should keep regenerating, got ${snap.instantPowerKw}",
                    snap.instantPowerKw < 0.0,
                )
            }
            elapsed += 250L
            wall += 250L
        }

        // Hold constant cruise speed for 3 seconds (12 * 250ms) -> regen decays cleanly back to positive cruise power
        var cruiseSnap = tracker.snapshot(wall)
        for (i in 0 until 12) {
            cruiseSnap = tracker.onSample(
                context = null,
                elapsedMs = elapsed,
                wallMs = wall,
                speedKmh = 64.0,
                socPct = 70.0,
                gear = 4,
                cabinTempC = 22.0,
                extTempC = 18.0,
                speedSampleFresh = true,
            )
            elapsed += 250L
            wall += 250L
        }
        assertTrue(
            "Steady cruise after braking must return to positive power, got ${cruiseSnap.instantPowerKw}",
            cruiseSnap.instantPowerKw > 4.0,
        )
    }

    @Test
    fun selectCloudPowerKwNeverOverridesDrivingOrIdleParkedPower() {
        assertNull(TripSessionTracker.selectCloudPowerKw(isMoving = true, chargingStatus = 0, cloudPowerKw = 11.6, cloudAgeMs = 1_000L))
        assertNull(TripSessionTracker.selectCloudPowerKw(isMoving = true, chargingStatus = 1, cloudPowerKw = 11.6, cloudAgeMs = 1_000L))
        assertNull(TripSessionTracker.selectCloudPowerKw(isMoving = false, chargingStatus = 0, cloudPowerKw = 11.6, cloudAgeMs = 1_000L))
        assertNull(TripSessionTracker.selectCloudPowerKw(isMoving = false, chargingStatus = 1, cloudPowerKw = 11.6, cloudAgeMs = 95_000L))
        assertEquals(7.4, TripSessionTracker.selectCloudPowerKw(isMoving = false, chargingStatus = 1, cloudPowerKw = 7.4, cloudAgeMs = 5_000L)!!, 0.001)
        assertEquals(-11.2, TripSessionTracker.selectCloudPowerKw(isMoving = false, chargingStatus = 2, cloudPowerKw = -11.2, cloudAgeMs = 5_000L)!!, 0.001)
    }
}
