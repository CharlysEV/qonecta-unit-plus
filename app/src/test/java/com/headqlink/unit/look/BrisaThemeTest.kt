package com.headqlink.unit.look

import android.content.res.Configuration
import org.junit.Assert.*
import org.junit.Test

class BrisaThemeTest {
    @Test fun modeComesFromThemedResources() {
        val dir = java.io.File("src/main/java/com/headqlink/unit/look")
        for (name in listOf("BrisaHome.kt", "HomeBackgroundDrawable.kt")) {
            val source = dir.resolve(name).readText()
            assertFalse(source.contains("Resources.getSystem()"))
            assertTrue(source.contains("resources.configuration.uiMode"))
        }
        assertFalse(BrisaHome.dark(Configuration.UI_MODE_NIGHT_NO))
        assertTrue(BrisaHome.dark(Configuration.UI_MODE_NIGHT_YES))
    }

    @Test fun panelHasOneBrisaAndTwoAccents() {
        assertEquals(QonectaThemes.byId("brisa"), QonectaThemes.PANEL.single { it.id == "brisa" })
        assertEquals(0xFF005FCC.toInt(), com.headqlink.unit.extended.BrisaPanel.blue(false))
        assertEquals(0xFF75B6FF.toInt(), com.headqlink.unit.extended.BrisaPanel.blue(true))
    }

    @Test fun stableHomeSelection() {
        val theme = QonectaThemes.HOME.single { it.id == "brisa" }
        assertEquals(theme, QonectaThemes.byId("brisa"))
        assertEquals("system", theme.fontId)
        assertTrue(QonectaThemes.HOME.containsAll(QonectaThemes.ALL))
    }

    @Test fun onlyExplicitDayAllowsLightSurfaces() {
        assertFalse(BrisaHome.dark(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_NO))
        assertTrue(BrisaHome.dark(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_YES))
        assertTrue(BrisaHome.dark(Configuration.UI_MODE_NIGHT_UNDEFINED))
    }
}
