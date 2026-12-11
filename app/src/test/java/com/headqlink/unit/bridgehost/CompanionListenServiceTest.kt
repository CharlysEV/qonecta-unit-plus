package com.headqlink.unit.bridgehost

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #157: Unit+ listens for Companion on its own only for drivers who switched the bridge on and paired a phone. */
class CompanionListenServiceTest {

    @Test
    fun `listens only with the bridge on and a paired phone`() {
        assertTrue(CompanionListenService.shouldListen(bridgeEnabled = true, pairedPhones = 1))
        assertTrue(CompanionListenService.shouldListen(bridgeEnabled = true, pairedPhones = 3))
        assertFalse(CompanionListenService.shouldListen(bridgeEnabled = false, pairedPhones = 2))
        assertFalse(CompanionListenService.shouldListen(bridgeEnabled = true, pairedPhones = 0))
    }

    @Test
    fun `the manifest wakes it on the car's Bluetooth`() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
            .map(::File).first { it.exists() }.readText()
        assertTrue(manifest.contains("com.headqlink.unit.bridgehost.CompanionListenService"))
        val receiver = manifest.substringAfter("com.headqlink.unit.bridgehost.CompanionWakeReceiver").substringBefore("</receiver>")
        assertTrue(receiver.contains("android.bluetooth.device.action.ACL_CONNECTED"))
    }
}
