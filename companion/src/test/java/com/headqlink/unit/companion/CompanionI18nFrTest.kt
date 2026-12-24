package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CompanionI18nFrTest {
    @Test
    fun acceptLanguageAndSystemLocaleDetectFrench() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            assertEquals(CompanionI18n.Lang.FR, CompanionI18n.fromAcceptLanguageOrCurrent("en-US,en;q=0.9", "fr"))
            assertEquals(CompanionI18n.Lang.FR, CompanionI18n.fromAcceptLanguageOrCurrent("fr-FR,fr;q=0.9,en;q=0.8", null))
            Locale.setDefault(Locale.FRANCE)
            assertEquals(CompanionI18n.Lang.FR, CompanionI18n.systemLang())
            assertEquals("Français", CompanionI18n.Lang.FR.nativeName)
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun trForTranslatesFixedTextsAndTemplates() {
        val fr = CompanionI18n.Lang.FR
        assertEquals("Connexion", CompanionI18n.trFor(fr, "Conexión", "Connect", "Verbindung", "Ligação"))
        assertEquals("il y a 5 min", CompanionI18n.trFor(fr, "hace 5 min", "5 min ago", "vor 5 Min", "há 5 min"))
        // Runtime values that are Spanish words are translated too.
        assertEquals(
            "Porte Avant gauche OUVERTE sur le modèle 3D",
            CompanionI18n.trFor(fr, "Puerta Avant gauche ABIERTA en el modelo 3D", "", "", ""),
        )
    }

    @Test
    fun unknownTextFallsBackToEnglish() {
        assertEquals(
            "Brand new text",
            CompanionI18n.trFor(CompanionI18n.Lang.FR, "Texto nuevo", "Brand new text", "Neuer Text", "Texto novo"),
        )
    }
}
