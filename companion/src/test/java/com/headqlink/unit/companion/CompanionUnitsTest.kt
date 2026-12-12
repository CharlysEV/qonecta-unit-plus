package com.headqlink.unit.companion

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

/** #169: millas, mi/kWh y libras para el Reino Unido; con km y € no cambia nada. */
class CompanionUnitsTest {
    private lateinit var saved: Locale

    @Before
    fun setUp() {
        saved = Locale.getDefault()
        Locale.setDefault(Locale.UK)
    }

    @After
    fun tearDown() {
        Locale.setDefault(saved)
        CompanionUnits.setForTest(miles = false, currency = CompanionUnits.Currency.EUR)
    }

    @Test
    fun metricAndEurosStayAsTheyWere() {
        CompanionUnits.setForTest(miles = false, currency = CompanionUnits.Currency.EUR)
        assertEquals("320 km", CompanionUnits.distText(320.0))
        assertEquals("16.4 kWh/100 km", CompanionUnits.consText(16.4))
        assertEquals("88 km/h", CompanionUnits.speedText(88.0))
        val s = "To 80%: +20.5 kWh · ~4.10 € home / ~9.84 € DC · 0.20 €/kWh"
        assertEquals(s, CompanionUnits.cur(s))
    }

    @Test
    fun milesAndMilesPerKwh() {
        CompanionUnits.setForTest(miles = true, currency = CompanionUnits.Currency.GBP)
        assertEquals("199 mi", CompanionUnits.distText(320.0))
        assertEquals("12,427 mi", CompanionUnits.distText(20000.0, grouped = true))
        assertEquals("1.2 mi", CompanionUnits.distText(2.0, 1))
        assertEquals("70 mph", CompanionUnits.speedText(112.654))
        // 16 kWh/100 km = 3.9 mi/kWh
        assertEquals("3.9 mi/kWh", CompanionUnits.consText(16.0))
        assertEquals("— mi/kWh", CompanionUnits.consText(0.0))
        assertTrue(CompanionUnits.cons(Double.NaN).isNaN())
    }

    @Test
    fun poundsGoBeforeTheAmount() {
        CompanionUnits.setForTest(miles = true, currency = CompanionUnits.Currency.GBP)
        assertEquals(
            "To 80%: +20.5 kWh · ~£4.10 home / ~£9.84 DC",
            CompanionUnits.cur("To 80%: +20.5 kWh · ~4.10 € home / ~9.84 € DC"),
        )
        assertEquals("£0.25/kWh", CompanionUnits.cur("0.25 €/kWh"))
        assertEquals("💷 Prices: home £0.25/kWh · petrol £1.45/L", CompanionUnits.cur("💶 Prices: home 0.25 €/kWh · petrol 1.45 €/L"))
        assertEquals("Saved vs. Petrol (£1.45/L): +£12.30", CompanionUnits.cur("Saved vs. Petrol (1.45 €/L): +12.30 €"))
        assertEquals("Cost (£)", CompanionUnits.cur("Cost (€)"))
        assertEquals("£12.30", CompanionUnits.money(12.3))
    }

    @Test
    fun ukPhonesStartInMilesAndPounds() {
        assertTrue(CompanionUnits.isUk("GB"))
        assertFalse(CompanionUnits.isUk("ES"))
        assertFalse(CompanionUnits.isUk("IE"))
    }
}
