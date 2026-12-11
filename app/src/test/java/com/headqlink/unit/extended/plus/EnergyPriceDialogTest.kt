package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Precio de la energía editado en el coche (Telegram 11-12, CarPlay sin Companion). */
class EnergyPriceDialogTest {
    @Test
    fun commaDotAndEuroSignAreAccepted() {
        assertEquals(0.1543, EnergyPriceDialog.parse("0,1543", 0.01, 2.5)!!, 1e-9)
        assertEquals(0.16, EnergyPriceDialog.parse(" 0.16 € ", 0.01, 2.5)!!, 1e-9)
    }

    @Test
    fun outOfRangeOrTextIsRejected() {
        assertNull(EnergyPriceDialog.parse("", 0.01, 2.5))
        assertNull(EnergyPriceDialog.parse("abc", 0.01, 2.5))
        assertNull(EnergyPriceDialog.parse("16", 0.01, 2.5))
        assertNull(EnergyPriceDialog.parse("0", 0.01, 2.5))
    }

    @Test
    fun priceIsShownWithoutTrailingZeros() {
        assertEquals("0.16", EnergyPriceDialog.format(0.16))
        assertEquals("0.1543", EnergyPriceDialog.format(0.1543))
        assertEquals("1.0", EnergyPriceDialog.format(1.0))
    }
}
