package com.headqlink.unit.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionPairingTest {
    @Test
    fun anotherCarIsDetected() {
        assertTrue(CompanionPairing.isOtherCar("Leapmotor C10", "Leapmotor B10"))
    }

    @Test
    fun sameCarIsKept() {
        assertFalse(CompanionPairing.isOtherCar("Leapmotor C10", "leapmotor c10"))
        assertFalse(CompanionPairing.isOtherCar("Leapmotor C10 (1234)", "Leapmotor C10"))
    }

    @Test
    fun keyFingerprintDecidesWhenBothAreKnown() {
        // Mismo nombre genérico, clave distinta: otro coche (un B10 que se presenta como «Leapmotor»).
        assertTrue(CompanionPairing.isOtherCar("Leapmotor C10", "Leapmotor", "AA11", "BB22"))
        // Nombre distinto pero misma clave: el mismo coche con el nombre cambiado.
        assertFalse(CompanionPairing.isOtherCar("Mi coche", "Leapmotor C10", "AA11", "aa11"))
    }

    @Test
    fun nothingSavedIsNotAnotherCar() {
        assertFalse(CompanionPairing.isOtherCar(null, "Leapmotor B10"))
        assertFalse(CompanionPairing.isOtherCar("", "Leapmotor B10"))
        assertFalse(CompanionPairing.isOtherCar("Leapmotor C10", ""))
    }
}
