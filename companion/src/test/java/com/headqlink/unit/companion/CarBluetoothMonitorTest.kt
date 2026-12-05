package com.headqlink.unit.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBluetoothMonitorTest {

    @Test
    fun isCarDeviceName_matchesLeapmotorAndPreferredNamesOnly() {
        assertTrue(CarBluetoothMonitor.isCarDeviceName("Leapmotor C10", null))
        assertTrue(CarBluetoothMonitor.isCarDeviceName("LEAPMOTOR B05", null))
        assertTrue(CarBluetoothMonitor.isCarDeviceName("B03X Audio", null))
        assertTrue(CarBluetoothMonitor.isCarDeviceName("Qonecta-B10", null))
        assertTrue(CarBluetoothMonitor.isCarDeviceName("Leap T03", null))
        assertTrue(CarBluetoothMonitor.isCarDeviceName("Mi Coche Azul", "coche azul"))

        assertFalse(CarBluetoothMonitor.isCarDeviceName(null, null))
        assertFalse(CarBluetoothMonitor.isCarDeviceName("", null))
        assertFalse(CarBluetoothMonitor.isCarDeviceName("AirPods Pro", null))
        assertFalse(CarBluetoothMonitor.isCarDeviceName("Galaxy Buds2 Pro", "Leapmotor C10"))
        assertFalse(CarBluetoothMonitor.isCarDeviceName("JBL Charge 5", null))
        assertFalse(CarBluetoothMonitor.isCarDeviceName("Garmin Fenix 7", null))
    }

    @Test
    fun matchesCarAddressOrName_respectsSavedMacFirst() {
        assertTrue(
            CarBluetoothMonitor.matchesCarAddressOrName(
                savedAddress = "AA:BB:CC:11:22:33",
                deviceAddress = "aa:bb:cc:11:22:33",
                deviceName = "Unknown",
                preferredName = null,
                isCarAudioClass = false,
            )
        )
        assertFalse(
            CarBluetoothMonitor.matchesCarAddressOrName(
                savedAddress = "AA:BB:CC:11:22:33",
                deviceAddress = "11:22:33:44:55:66",
                deviceName = "Leapmotor C10",
                preferredName = "Leapmotor C10",
                isCarAudioClass = true,
            )
        )
        assertTrue(
            CarBluetoothMonitor.matchesCarAddressOrName(
                savedAddress = null,
                deviceAddress = "11:22:33:44:55:66",
                deviceName = "Device",
                preferredName = null,
                isCarAudioClass = true,
            )
        )
    }

    @Test
    fun duplicateEventTracker_suppressesWithinWindowAndSeparatesActions() {
        CarBluetoothMonitor.resetDuplicateTrackerForTest()
        assertFalse(CarBluetoothMonitor.shouldSuppressDuplicateEvent("AA:BB:C", nowMs = 10_000L))
        assertTrue(CarBluetoothMonitor.shouldSuppressDuplicateEvent("AA:BB:C", nowMs = 10_500L))
        assertFalse(CarBluetoothMonitor.shouldSuppressDuplicateEvent("AA:BB:D", nowMs = 10_600L))
        assertFalse(CarBluetoothMonitor.shouldSuppressDuplicateEvent("AA:BB:C", nowMs = 12_000L))
    }

    @Test
    fun carLink_shouldFallbackAutoDiscoverBt_onlyWhenSavedAddressMissing() {
        assertTrue(CarLink.shouldFallbackAutoDiscoverBt(null))
        assertTrue(CarLink.shouldFallbackAutoDiscoverBt(""))
        assertTrue(CarLink.shouldFallbackAutoDiscoverBt("   "))
        assertFalse(CarLink.shouldFallbackAutoDiscoverBt("22:22:B9:35:64:B9"))
    }
}
