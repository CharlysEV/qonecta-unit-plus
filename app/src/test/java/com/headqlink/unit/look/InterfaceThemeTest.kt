package com.headqlink.unit.look

import com.headqlink.unit.extended.PanelLook
import org.junit.Assert.*
import org.junit.Test

class InterfaceThemeTest {
    @Test fun previousSelectionRemainsValidInBothPickers() {
        for (catalogue in listOf(QonectaThemes.HOME, QonectaThemes.PANEL)) {
            assertEquals(1, catalogue.count { it.id == "companion" })
            assertTrue(catalogue.containsAll(QonectaThemes.ALL))
            assertEquals(catalogue.size, catalogue.distinctBy { it.id }.size)
            assertEquals(QonectaThemes.byId("companion"), catalogue.single { it.id == "companion" })
        }
    }

    @Test fun mintHasIndependentDayAndNightColors() {
        val theme = requireNotNull(QonectaThemes.byId("companion"))
        val mint = PanelLook.PRESETS.single { it.id == theme.accentPresetId }
        assertEquals(0xFF56E0CB.toInt(), mint.accentNight)
        assertNotEquals(mint.accentDay, mint.accentNight)
        assertEquals(PanelLook.ICONS_LINE, theme.iconStyle)
    }
}
