package com.headqlink.unit.companion

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Foro #5 (Orzo): en italiano solo la primera pantalla salía traducida; el resto, en inglés. */
class CompanionI18nItTest {
    @After
    fun reset() {
        CompanionI18n.prefCode = ""
    }

    @Test
    fun italianNeverFallsBackToEnglish() {
        CompanionI18n.prefCode = "it"
        assertEquals("Annulla", CompanionI18n.tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"))
        assertEquals(
            "Installazione Qonecta Unit · C10",
            CompanionI18n.trFor(
                CompanionI18n.Lang.IT,
                "Instalador Qonecta Unit · C10",
                "Qonecta Unit Installer · C10",
                "Qonecta Unit Installer · C10",
                "Installazione Qonecta Unit · C10",
                "Instalador Qonecta Unit · C10",
            ),
        )
    }
}
