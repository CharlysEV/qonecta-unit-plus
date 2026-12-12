package com.headqlink.unit.companion

/**
 * Pure: whether a connection to the car opens the encrypted tunnel (#134) or the older plain bridge.
 *
 * #122: pairing always asked for the tunnel. An older Qonecta Unit refuses it, the refusal was answered with an
 * immediate retry that asked for the tunnel again, and the phone span about 70 tries a second for ever: the screen
 * shook and the pairing never finished.
 */
internal object TunnelChoice {

    /**
     * [pairing]: connecting with a pairing code. [qrKeyed]: the pairing QR carried the car's key, so that car can
     * encrypt. [plainPairing]: this pairing already saw the car refuse the tunnel. [carSecure]: this car has spoken
     * encrypted before. [carLegacy]: this car is known to be an older Qonecta Unit.
     */
    fun useTunnel(pairing: Boolean, qrKeyed: Boolean, plainPairing: Boolean, carSecure: Boolean, carLegacy: Boolean): Boolean =
        if (pairing) qrKeyed || carSecure || !plainPairing else carSecure || !carLegacy

    /**
     * The car refused the tunnel: may the phone go on with the plain bridge? Not with a car that has encrypted before
     * or whose QR showed its key: that would let someone on the network strip the encryption.
     */
    fun mayFallBackToPlain(qrKeyed: Boolean, carSecure: Boolean): Boolean = !carSecure && !qrKeyed
}
