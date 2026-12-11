package com.headqlink.unit.companion

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #143: the car's web engine reaches the gateway from its Wi‑Fi address, not the Wi‑Fi Direct one. */
class PhoneGatewayCarAddressesTest {
    @After fun tearDown() = PhoneInternetGateway.stop()

    @Test
    fun reportedCarAddressesAreLetIn() {
        assertFalse(PhoneInternetGateway.isAllowedPeer("192.168.198.143"))
        PhoneInternetGateway.onCarAddresses(listOf("192.168.49.1", "192.168.198.143", "8.8.8.8", "100.70.1.2", "junk"))
        assertTrue(PhoneInternetGateway.isAllowedPeer("192.168.198.143"))
        assertTrue(PhoneInternetGateway.isAllowedPeer("192.168.49.1"))
        // Only private IPv4: a public or Tailscale address sent by mistake isn't let in.
        assertFalse(PhoneInternetGateway.isAllowedPeer("8.8.8.8"))
        assertFalse(PhoneInternetGateway.isAllowedPeer("100.70.1.2"))
        assertFalse(PhoneInternetGateway.isAllowedPeer("192.168.198.144"))
        // Stopping the gateway forgets them.
        PhoneInternetGateway.stop()
        assertFalse(PhoneInternetGateway.isAllowedPeer("192.168.198.143"))
    }
}
