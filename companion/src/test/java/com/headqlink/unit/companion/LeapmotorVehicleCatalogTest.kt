package com.headqlink.unit.companion

import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.LeapApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeapmotorVehicleCatalogTest {
    @Test
    fun b03xB05AndB10SpecsMatchOfficialDatasheets() {
        val b03xPro = LeapmotorVehicleCatalog.findById("b03x_pro")!!
        assertEquals(39.8, b03xPro.nominalKwh, 0.01)
        assertEquals(292, b03xPro.wltpRangeKm)
        assertEquals(15.5, b03xPro.wltpKwhPer100, 0.01)
        assertEquals(176, b03xPro.horsePowerCv)
        assertEquals(130.0, b03xPro.motorKw, 0.01)
        assertEquals(200, b03xPro.torqueNm)
        assertEquals("FWD", b03xPro.drivetrain)
        assertEquals(100.0, b03xPro.dcMaxKw, 0.01)
        assertEquals(1920, b03xPro.weightKg)
        assertEquals("4270×1810×1635 mm", b03xPro.dimensionsMm)

        val b03xProMax = LeapmotorVehicleCatalog.findById("b03x_promax")!!
        assertEquals(53.0, b03xProMax.nominalKwh, 0.01)
        assertEquals(382, b03xProMax.wltpRangeKm)
        assertEquals(197, b03xProMax.horsePowerCv)
        assertEquals(145.0, b03xProMax.motorKw, 0.01)
        assertEquals(133.0, b03xProMax.dcMaxKw, 0.01)
        assertEquals(2020, b03xProMax.weightKg)

        val b05Pro = LeapmotorVehicleCatalog.findById("b05_pro")!!
        assertEquals(56.2, b05Pro.nominalKwh, 0.01)
        assertEquals(401, b05Pro.wltpRangeKm)
        assertEquals(15.8, b05Pro.wltpKwhPer100, 0.01)
        assertEquals(218, b05Pro.horsePowerCv)
        assertEquals(160.0, b05Pro.motorKw, 0.01)
        assertEquals(240, b05Pro.torqueNm)
        assertEquals("RWD", b05Pro.drivetrain)
        assertEquals(140.0, b05Pro.dcMaxKw, 0.01)
        assertEquals(1749, b05Pro.weightKg)
        assertEquals("4430×1880×1520 mm", b05Pro.dimensionsMm)

        val b05ProMax = LeapmotorVehicleCatalog.findById("b05_promax")!!
        assertEquals(67.1, b05ProMax.nominalKwh, 0.01)
        assertEquals(482, b05ProMax.wltpRangeKm)
        assertEquals(6.64, b05ProMax.zeroTo100Sec, 0.01)
        assertEquals(168.0, b05ProMax.dcMaxKw, 0.01)
        assertEquals(1837, b05ProMax.weightKg)

        val b10Pro = LeapmotorVehicleCatalog.findById("b10_pro")!!
        assertEquals(60.8, b10Pro.nominalKwh, 0.01)
        assertEquals(400, b10Pro.wltpRangeKm)
        assertEquals(17.5, b10Pro.wltpKwhPer100, 0.01)
        assertEquals(140.0, b10Pro.dcMaxKw, 0.01)
        assertEquals(1780, b10Pro.weightKg)
        assertEquals("4515×1885×1655 mm", b10Pro.dimensionsMm)

        val b10ProMax = LeapmotorVehicleCatalog.findById("b10_promax")!!
        assertEquals(68.7, b10ProMax.nominalKwh, 0.01)
        assertEquals(434, b10ProMax.wltpRangeKm)
        assertEquals(17.8, b10ProMax.wltpKwhPer100, 0.01)
        assertEquals(168.0, b10ProMax.dcMaxKw, 0.01)
        assertEquals(1845, b10ProMax.weightKg)
    }

    @Test
    fun theB10LifeIsInTheCatalogWithItsSmallPack() {
        val life = LeapmotorVehicleCatalog.findById("b10_life")!!
        assertEquals("B10", life.family)
        assertEquals(56.2, life.nominalKwh, 0.01)
        assertEquals(361, life.wltpRangeKm)
        assertEquals(CarCloudStore.PROFILE_B10_LIFE, LeapmotorVehicleCatalog.cloudStoreProfileFor("b10_life"))
    }

    @Test
    fun carCloudStoreCapacitiesAndLeap35StatusPathsWork() {
        assertEquals(39.8, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B03X_PRO, 0.0), 0.01)
        assertEquals(53.0, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B03X_PROMAX, 0.0), 0.01)
        assertEquals(56.2, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B05_PRO, 0.0), 0.01)
        assertEquals(67.1, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B05_PROMAX, 0.0), 0.01)
        assertEquals(60.8, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B10_PRO, 0.0), 0.01)
        assertEquals(68.7, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B10_PROMAX, 0.0), 0.01)
        assertEquals(56.2, CarCloudStore.capacityFor(CarCloudStore.PROFILE_B10_LIFE, 0.0), 0.01)

        assertTrue(CarCloudStore.isB03X("B03X"))
        assertTrue(CarCloudStore.isB05("B05"))
        assertTrue(CarCloudStore.isB10("B10"))
        assertFalse(CarCloudStore.isB05("C10"))

        assertEquals("c10", LeapApi.statusPathForTest("B05"))
        assertEquals("c10", LeapApi.statusPathForTest("B03X"))
        assertEquals("c10", LeapApi.statusPathForTest("B10"))
        assertEquals("t03", LeapApi.statusPathForTest("T03"))
    }

    @Test
    fun recommendedTyrePressuresAndDeviationThresholdsWorkPerModel() {
        val c10 = LeapmotorVehicleCatalog.C10_PROMAX
        assertEquals(2.5, c10.recommendedTyreBar(0), 0.001)
        assertEquals(2.7, c10.recommendedTyreBar(2), 0.001)
        assertEquals(2.7, c10.loadedTyreBar(0), 0.001)
        assertEquals(0, c10.tyreDeviationState(2.45, 0))
        assertEquals(-1, c10.tyreDeviationState(2.15, 0))
        assertEquals(-1, c10.tyreDeviationState(2.35, 2))
        assertEquals(0, c10.tyreDeviationState(2.90, 0))
        assertEquals(1, c10.tyreDeviationState(3.25, 0))

        assertEquals(2.3, LeapmotorVehicleCatalog.B10_PRO.recommendedTyreBar(0), 0.001)
        assertEquals(2.5, LeapmotorVehicleCatalog.B10_PRO.loadedTyreBar(2), 0.001)
        assertEquals(2.3, LeapmotorVehicleCatalog.T03.recommendedTyreBar(0), 0.001)
        assertEquals(2.5, LeapmotorVehicleCatalog.T03.loadedTyreBar(2), 0.001)
        assertEquals(2.5, LeapmotorVehicleCatalog.B05_PRO.recommendedTyreBar(0), 0.001)
        assertEquals(2.7, LeapmotorVehicleCatalog.B05_PRO.loadedTyreBar(2), 0.001)
        assertEquals(2.4, LeapmotorVehicleCatalog.B03X_PRO.recommendedTyreBar(0), 0.001)
        assertEquals(2.6, LeapmotorVehicleCatalog.B03X_PRO.loadedTyreBar(2), 0.001)
    }
}
