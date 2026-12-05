package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Test

/** #100: the prices the driver set in Qonecta Companion decide what a charge cost. */
class ChargeLogPriceTest {

    @Test
    fun `home charges use the synced home price, not the PVPC of the moment`() {
        assertEquals(0.09, ChargeLogEngine.priceFor(false, 0.09, 0.39, pvpcEurKwh = 0.21), 1e-9)
    }

    @Test
    fun `fast charges use the synced fast-charge price`() {
        assertEquals(0.39, ChargeLogEngine.priceFor(true, 0.09, 0.39, pvpcEurKwh = 0.21), 1e-9)
    }

    @Test
    fun `without synced prices home charges keep the PVPC of the moment`() {
        assertEquals(0.21, ChargeLogEngine.priceFor(false, null, null, pvpcEurKwh = 0.21), 1e-9)
    }

    @Test
    fun `without synced prices or PVPC the generic defaults apply`() {
        assertEquals(0.14, ChargeLogEngine.priceFor(false, null, null, pvpcEurKwh = Double.NaN), 1e-9)
        assertEquals(0.45, ChargeLogEngine.priceFor(true, null, null, pvpcEurKwh = Double.NaN), 1e-9)
    }

    @Test
    fun `an absurd synced price is ignored`() {
        assertEquals(0.21, ChargeLogEngine.priceFor(false, 0.0, 9.9, pvpcEurKwh = 0.21), 1e-9)
        assertEquals(0.45, ChargeLogEngine.priceFor(true, 0.0, 9.9, pvpcEurKwh = 0.21), 1e-9)
    }
}
