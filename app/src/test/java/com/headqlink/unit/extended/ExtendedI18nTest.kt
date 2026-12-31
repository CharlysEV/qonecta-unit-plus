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
        assertEquals("Search destination", ExtendedI18n.trLang("nl", "Buscar destino", "Search destination", "Ziel suchen", "Cerca destinazione", "Procurar destino"))
    }

    @Test
    fun frenchComesFromTheCatalogKeyedBySpanish() {
        assertEquals("Rechercher une destination", ExtendedI18n.trLang("fr", "Buscar destino", "Search destination", "Ziel suchen"))
        assertEquals(
            "Aucune borne ≥150 kW sur ce corridor. Appuyez sur « Tous » pour voir les autres.",
            ExtendedI18n.trLang(
                "fr",
                "No hay cargadores ≥150 kW en este corredor. Toca «Todos» para ver los demás.",
                "No chargers ≥150 kW on this corridor. Tap «All» to see the rest.",
                "Keine Ladesäulen ≥150 kW auf dieser Strecke.",
            ),
        )
        // A text the catalog does not know falls back to English.
        assertEquals("Brand new text", ExtendedI18n.trLang("fr", "Texto nuevo", "Brand new text", "Neuer Text"))
    }
}
