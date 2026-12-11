package com.headqlink.unit.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "Sober" theme's pure rules: what loses its colour, what keeps it and which emojis go. */
class SoberLookTest {

    @Test
    fun surfacesLoseTheirTintButKeepTheirLightness() {
        val navy = 0xFF0B1220.toInt()
        val g = LookApplier.grey(navy)
        val r = (g shr 16) and 0xFF
        assertEquals("grey has equal channels", r, (g shr 8) and 0xFF)
        assertEquals(r, g and 0xFF)
        assertTrue("still dark", r in 10..30)
        assertEquals("alpha kept", 0x80, (LookApplier.grey(0x800B1220.toInt()) ushr 24))
    }

    @Test
    fun tintedGreysGoPlainButStateColoursStay() {
        val slate = 0xFF94A3B8.toInt()
        assertEquals(0f, LookApplier.saturation(LookApplier.neutralText(slate)), 0.001f)
        val green = 0xFF34D399.toInt()
        assertEquals("a state keeps its colour", green, LookApplier.neutralText(green))
        val red = 0xFFFF6B7A.toInt()
        assertEquals(red, LookApplier.neutralText(red))
        assertEquals("white stays white", 0xFFFFFFFF.toInt(), LookApplier.neutralText(0xFFFFFFFF.toInt()))
    }

    @Test
    fun aLeadingPictureEmojiGoesWithItsSpace() {
        assertEquals("Cable USB listo", cut("\uD83D\uDD0C Cable USB listo"))
        assertEquals("Android Auto · Wi-Fi / USB", cut("\uD83E\uDD16 Android Auto · Wi-Fi / USB"))
        assertEquals("with a variation selector", "Ajustes", cut("\uD83D\uDEE0\uFE0F Ajustes"))
    }

    @Test
    fun stateMarksAndPlainTextStay() {
        assertEquals("● LISTO", cut("● LISTO"))
        assertEquals("★ Inicio: Android Auto", cut("★ Inicio: Android Auto"))
        assertEquals("Conecta tu móvil", cut("Conecta tu móvil"))
        assertEquals("", cut(""))
        // An emoji in the middle of a sentence is part of it.
        assertEquals("Carga \uD83D\uDD0C lista", cut("Carga \uD83D\uDD0C lista"))
    }

    @Test
    fun theSoberThemeIsNeutralOnlyOnTheHomeScreenAndOthersAreNot() {
        val sober = QonectaThemes.byId("sobrio")!!
        assertTrue(sober.neutralHome)
        assertEquals("graphite", sober.accentPresetId)
        assertTrue(QonectaThemes.ALL.filter { it.id != "sobrio" }.none { it.neutralHome })
    }

    @Test
    fun fixedColoursOfDialogsFollowTheTheme() {
        val navy = 0xFF182230.toInt()
        assertEquals("the original theme keeps its blue", navy, LookApplier.tone(navy, neutral = false))
        assertEquals("the sober one has no colour left", 0f, LookApplier.saturation(LookApplier.tone(navy, neutral = true)), 0.0001f)
    }

    private fun cut(s: String): String = s.substring(LookApplier.leadingEmoji(s))
}
