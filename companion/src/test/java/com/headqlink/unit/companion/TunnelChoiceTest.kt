package com.headqlink.unit.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #122: pairing with an older Qonecta Unit must end, not spin asking for the tunnel for ever. */
class TunnelChoiceTest {

    @Test
    fun pairingTriesTheTunnelFirst() {
        assertTrue(TunnelChoice.useTunnel(pairing = true, qrKeyed = false, plainPairing = false, carSecure = false, carLegacy = false))
        // Even if an earlier car was an old one.
        assertTrue(TunnelChoice.useTunnel(pairing = true, qrKeyed = false, plainPairing = false, carSecure = false, carLegacy = true))
    }

    @Test
    fun afterTheRefusalThePairingGoesOnInPlain() {
        assertTrue(TunnelChoice.mayFallBackToPlain(qrKeyed = false, carSecure = false))
        // The retry must not ask for the tunnel again: that was the endless loop.
        assertFalse(TunnelChoice.useTunnel(pairing = true, qrKeyed = false, plainPairing = true, carSecure = false, carLegacy = true))
    }

    @Test
    fun aCarThatCanEncryptIsNeverDowngraded() {
        assertFalse(TunnelChoice.mayFallBackToPlain(qrKeyed = true, carSecure = false))
        assertFalse(TunnelChoice.mayFallBackToPlain(qrKeyed = false, carSecure = true))
        assertTrue(TunnelChoice.useTunnel(pairing = true, qrKeyed = true, plainPairing = true, carSecure = false, carLegacy = true))
        assertTrue(TunnelChoice.useTunnel(pairing = true, qrKeyed = false, plainPairing = true, carSecure = true, carLegacy = false))
    }

    @Test
    fun aPairedPhoneBehavesAsBefore() {
        assertTrue(TunnelChoice.useTunnel(pairing = false, qrKeyed = false, plainPairing = false, carSecure = false, carLegacy = false))
        assertFalse(TunnelChoice.useTunnel(pairing = false, qrKeyed = false, plainPairing = false, carSecure = false, carLegacy = true))
        assertTrue(TunnelChoice.useTunnel(pairing = false, qrKeyed = false, plainPairing = false, carSecure = true, carLegacy = true))
    }
}
