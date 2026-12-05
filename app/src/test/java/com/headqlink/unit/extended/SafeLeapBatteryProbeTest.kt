package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLeapBatteryProbeTest {

    @Test
    fun whitelistContainsOnlyKnownReadOnlyAutoSdkCodes() {
        val expectedStatic = setOf(17, 18, 20, 21, 22, 23)
        val expectedLive = setOf(
            24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45,
        )
        assertEquals(expectedStatic, SafeLeapBatteryProbe.STATIC_PROBES.map { it.txCode }.toSet())
        assertEquals(expectedLive, SafeLeapBatteryProbe.LIVE_PROBES.map { it.txCode }.toSet())
        // Callback codes must all be unique and non-null for live probes
        val cbCodes = SafeLeapBatteryProbe.LIVE_PROBES.mapNotNull { it.cbCode }
        assertEquals(expectedLive.size, cbCodes.toSet().size)
    }

    @Test
    fun parsesNmeaGgaAndRmcSentencesCleanly() {
        val gga = SafeLeapBatteryProbe.parseNmeaSentence(
            "\$GPGGA,123519,4025.0050,N,00342.2268,W,1,08,0.9,654.2,M,46.9,M,,*47",
            nowMs = 1000L,
        )
        assertTrue(gga != null)
        assertEquals(40.41675, gga!!.lat, 0.0005)
        assertEquals(-3.70378, gga.lon, 0.0005)
        assertEquals(654.2, gga.altitudeM, 0.01)

        val rmc = SafeLeapBatteryProbe.parseNmeaSentence(
            "\$GNRMC,123519,A,4025.0050,N,00342.2268,W,022.4,084.4,230394,003.1,W*6A",
            nowMs = 2000L,
        )
        assertTrue(rmc != null)
        assertEquals(40.41675, rmc!!.lat, 0.0005)
        assertEquals(-3.70378, rmc.lon, 0.0005)

        // Void / invalid fix must return null
        assertTrue(
            SafeLeapBatteryProbe.parseNmeaSentence(
                "\$GPRMC,123519,V,4025.0050,N,00342.2268,W,000.0,000.0,230394,,,N*7F",
            ) == null,
        )
    }

    @Test
    fun hvacZeroWhenAcOffAndSlopePhysicsReflectsClimbAndDescent() {
        assertEquals(0.0, TripSessionTracker.estimateHvacKw(22.0, 5.0, acOn = false), 0.0001)
        assertTrue(TripSessionTracker.estimateHvacKw(22.0, 5.0, acOn = true) > 0.5)

        val flat = TripSessionTracker.estimatePowerBreakdown(90.0, 0.0, 0.5, gradeRatio = 0.0)
        val climb = TripSessionTracker.estimatePowerBreakdown(90.0, 0.0, 0.5, gradeRatio = 0.06)
        val descent = TripSessionTracker.estimatePowerBreakdown(90.0, 0.0, 0.5, gradeRatio = -0.06)
        assertTrue("Climbing 6% must draw more kW than flat", climb.netKw > flat.netKw + 20.0)
        assertTrue("Descending 6% must regenerate or draw much less than flat", descent.netKw < flat.netKw - 15.0)
    }

    @Test
    fun deviceSensorsMathComputesAltitudeDewPointPitchRollAndAlerts() {
        // Sea level pressure = 0 m, ~946 hPa ≈ 580 m (Madrid)
        assertEquals(0.0, SafeDeviceSensorsProbe.computeBarometricAltitudeM(1013.25), 1.0)
        assertEquals(580.0, SafeDeviceSensorsProbe.computeBarometricAltitudeM(946.0), 15.0)

        // Dew point at 20°C and 50% RH ≈ 9.3°C
        assertEquals(9.3, SafeDeviceSensorsProbe.computeDewPointC(20.0, 50.0), 0.5)

        // Frost & fog detection
        assertEquals(
            SafeDeviceSensorsProbe.EnvironmentalAlert.FROST_RISK,
            SafeDeviceSensorsProbe.detectEnvironmentalAlert(extTempC = 2.0, cabinTempC = 21.0, humidityPct = 40.0),
        )
        assertEquals(
            SafeDeviceSensorsProbe.EnvironmentalAlert.FOG_RISK,
            SafeDeviceSensorsProbe.detectEnvironmentalAlert(extTempC = 14.0, cabinTempC = 18.0, humidityPct = 90.0),
        )
        assertEquals(
            SafeDeviceSensorsProbe.EnvironmentalAlert.NONE,
            SafeDeviceSensorsProbe.detectEnvironmentalAlert(extTempC = 22.0, cabinTempC = 21.0, humidityPct = 45.0),
        )

        // Passive AA speed & gear encoding
        assertEquals(25_000, com.andrerinas.openheadunit.aap.protocol.messages.CarSpeedSensorEvent.encodeSpeedMmPerSec(90.0))
        assertEquals(
            com.andrerinas.openheadunit.aap.protocol.proto.Sensors.SensorBatch.GearData.GEAR.DRIVE,
            com.andrerinas.openheadunit.aap.protocol.messages.GearSensorEvent.mapAutoSdkGear(4),
        )
        assertEquals(
            com.andrerinas.openheadunit.aap.protocol.proto.Sensors.SensorBatch.GearData.GEAR.PARK,
            com.andrerinas.openheadunit.aap.protocol.messages.GearSensorEvent.mapAutoSdkGear(0),
        )
    }

    @Test
    fun calibratesLeapmotorC10ClusterSpeedExactly() {
        assertEquals(120.0, SafeLeapBatteryProbe.calibrateSpeedKmh(124.0, Double.NaN), 0.001)
        assertEquals(0.0, SafeLeapBatteryProbe.calibrateSpeedKmh(0.5, Double.NaN), 0.001)
        assertEquals(60.0, SafeLeapBatteryProbe.calibrateSpeedKmh(Double.NaN, 62.0), 0.001)
        assertTrue(SafeLeapBatteryProbe.calibrateSpeedKmh(Double.NaN, Double.NaN).isNaN())
    }

    @Test
    fun decodesBothIeeeFloatAndSmallIntParcelBits() {
        assertEquals(0f, SafeLeapBatteryProbe.decodeSmartFloatBits(0), 0.0001f)
        assertEquals(82f, SafeLeapBatteryProbe.decodeSmartFloatBits(82), 0.0001f)
        val ieeeBits = java.lang.Float.floatToIntBits(69.9f)
        assertEquals(69.9f, SafeLeapBatteryProbe.decodeSmartFloatBits(ieeeBits), 0.001f)
        assertEquals(0f, SafeLeapBatteryProbe.decodeSmartFloatBits(java.lang.Float.floatToIntBits(Float.NaN)), 0.0001f)
    }

    @Test
    fun computesUsableKwhAndRejectsInvalidValues() {
        assertEquals(57.318, SafeLeapBatteryProbe.computeUsableKwh(82.0, 69.9), 0.01)
        assertTrue(SafeLeapBatteryProbe.computeUsableKwh(Double.NaN, 69.9).isNaN())
        assertTrue(SafeLeapBatteryProbe.computeUsableKwh(82.0, Double.NaN).isNaN())
        assertTrue(SafeLeapBatteryProbe.computeUsableKwh(120.0, 69.9).isNaN())
    }

    @Test
    fun normalizesCabinAndExteriorTemperaturesHonestly() {
        assertEquals(22.0, SafeLeapBatteryProbe.normalizeCabinTemp(22.0), 0.001)
        assertEquals(22.5, SafeLeapBatteryProbe.normalizeCabinTemp(225.0), 0.001)
        assertTrue(SafeLeapBatteryProbe.normalizeCabinTemp(0.0).isNaN())

        assertTrue(SafeLeapBatteryProbe.normalizeExteriorTemp(0.0, allZeroStub = true).isNaN())
        assertEquals(0.0, SafeLeapBatteryProbe.normalizeExteriorTemp(0.0, allZeroStub = false), 0.001)
        assertEquals(18.5, SafeLeapBatteryProbe.normalizeExteriorTemp(185.0, allZeroStub = false), 0.001)
    }

    @Test
    fun snapshotReportsHonestDefaultsAndReevDetection() {
        val empty = SafeLeapBatteryProbe.VehicleSnapshot()
        assertFalse(empty.hasBatteryData)
        assertFalse(empty.hasAnyCarData)
        assertFalse(empty.isReev)
        assertEquals(PanelFormat.NONE, empty.gearCode)

        val reev = SafeLeapBatteryProbe.VehicleSnapshot(
            powertrainType = 2,
            socPct = 64.0,
            fuelPct = 75.0,
            fuelRangeKm = 610.0,
            gear = 4,
            speedKmh = 85.0,
        )
        assertTrue(reev.hasBatteryData)
        assertTrue(reev.isReev)
        assertTrue(reev.isMoving)
        assertEquals("D", reev.gearCode)
    }

    @Test
    fun normalizesDriveModeAndRegenModeWithoutFalseComfortStub() {
        // Real EU C10 AutoSDK returns 0 on tx 24 / tx 26 even when in Sport mode — must map to -1 (unknown)
        assertEquals(-1, SafeLeapBatteryProbe.normalizeDriveMode(0))
        assertEquals(-1, SafeLeapBatteryProbe.normalizeDriveMode(-5))
        assertEquals(-1, SafeLeapBatteryProbe.normalizeDriveMode(9))
        assertEquals(1, SafeLeapBatteryProbe.normalizeDriveMode(1))
        assertEquals(2, SafeLeapBatteryProbe.normalizeDriveMode(2))
        assertEquals(3, SafeLeapBatteryProbe.normalizeDriveMode(3))
        assertEquals(4, SafeLeapBatteryProbe.normalizeDriveMode(4))

        assertEquals(-1, SafeLeapBatteryProbe.normalizeRegenMode(0))
        assertEquals(-1, SafeLeapBatteryProbe.normalizeRegenMode(5))
        assertEquals(1, SafeLeapBatteryProbe.normalizeRegenMode(1))
        assertEquals(2, SafeLeapBatteryProbe.normalizeRegenMode(2))
        assertEquals(3, SafeLeapBatteryProbe.normalizeRegenMode(3))

        val demo = SafeLeapBatteryProbe.demoSnapshot()
        assertEquals("DEMO snapshot must use 1-based Sport (3)", 3, demo.driveMode)
        assertEquals("DEMO snapshot must use 1-based Standard regen (2)", 2, demo.regenMode)
    }
}
