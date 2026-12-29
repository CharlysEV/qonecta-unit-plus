package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RadioStartTest {
    @Test fun favouritesComeFirstWhenThereAreAny() {
        assertEquals("FAV", RadioStart.filter(true, Locale.GERMANY))
        assertEquals("DE", RadioStart.filter(false, Locale.GERMANY))
    }

    @Test fun theRegionWinsOverTheLanguage() {
        assertEquals("AT", RadioStart.country(Locale("de", "AT")))
        assertEquals("DE", RadioStart.country(Locale("en", "DE")))
    }

    @Test fun aLanguageWithoutRegionStillFindsItsCountry() {
        assertEquals("DE", RadioStart.country(Locale("de")))
        assertEquals("GB", RadioStart.country(Locale("en", "US")))
        assertEquals("PT", RadioStart.country(Locale("pt", "BR")))
    }

    @Test fun anythingElseKeepsTheOldStart() {
        assertEquals("ES", RadioStart.country(Locale("zh", "CN")))
        assertEquals("ES", RadioStart.country(Locale("")))
    }
}
