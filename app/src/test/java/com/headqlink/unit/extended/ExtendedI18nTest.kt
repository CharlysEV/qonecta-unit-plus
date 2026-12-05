package com.headqlink.unit.extended

import org.junit.Assert.assertEquals
import org.junit.Test

class ExtendedI18nTest {

    @Test
    fun selectsGermanSpanishItalianPortugueseOrEnglishFallback() {
        assertEquals("Ziel suchen", ExtendedI18n.trLang("de", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
        assertEquals("Buscar destino", ExtendedI18n.trLang("ES", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
        assertEquals("Cerca destinazione", ExtendedI18n.trLang("it", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
        assertEquals("Procurar destino", ExtendedI18n.trLang("pt", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
        assertEquals("Search destination", ExtendedI18n.trLang("fr", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
    }
}
