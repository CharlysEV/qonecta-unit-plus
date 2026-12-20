package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Every theme must stay readable: the text of each role against the background it is painted on. */
class CompanionLookTest {
    @Test
    fun brisaFollowsNightWithOneSavedId() {
        val day = CompanionLook.resolve("brisa", false)
        val night = CompanionLook.resolve("brisa", true)
        assertEquals("brisa", day.id)
        assertEquals(day.id, night.id)
        assertTrue(day.light && !night.light)
        assertEquals(0xFF005FCC.toInt(), day.accent)
        assertEquals(0xFF75B6FF.toInt(), night.accent)
    }

    @Test
    fun fixedThemesIgnoreNight() {
        CompanionLook.ALL.filterNot { it.id == "brisa" }.forEach {
            assertEquals(it, CompanionLook.resolve(it.id, !it.light))
        }
    }

    private fun lum(color: Int): Double {
        fun ch(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(color shr 16 and 0xFF) + 0.7152 * ch(color shr 8 and 0xFF) + 0.0722 * ch(color and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = lum(a)
        val lb = lum(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun everyThemeIsReadable() {
        for (p in CompanionLook.ALL + CompanionLook.resolve("brisa", true)) {
            fun check(what: String, fg: Int, bg: Int, atLeast: Double) {
                val c = contrast(fg, bg)
                assertTrue("${p.id}: $what ${"%.2f".format(c)} < $atLeast", c >= atLeast)
            }
            for ((name, bg) in listOf("bg" to p.bg, "surface" to p.surface, "surfaceTop" to p.surfaceTop, "surfaceDeep" to p.surfaceDeep)) {
                check("text on $name", p.text, bg, 7.0)
                check("dim on $name", p.dim, bg, 4.5)
                check("faint on $name", p.faint, bg, 3.0)
                check("accent on $name", p.accent, bg, 3.0)
                check("warn on $name", p.warn, bg, 3.0)
                check("bad on $name", p.bad, bg, 3.0)
                check("ok on $name", p.ok, bg, 3.0)
            }
            check("onAccent on accent", p.onAccent, p.accent, 4.5)
            check("text on accentSoft", p.text, p.accentSoft, 7.0)
            check("ok on okSoft", p.ok, p.okSoft, 3.0)
            check("bad on badSoft", p.bad, p.badSoft, 3.0)
        }
    }

    @Test
    fun themeIdsAreUniqueAndUnknownFallsBackToNight() {
        assertEquals(CompanionLook.ALL.size, CompanionLook.ALL.map { it.id }.toSet().size)
        assertEquals("noche", CompanionLook.byId("no-existe").id)
        assertEquals("noche", CompanionLook.byId(null).id)
        assertEquals("noche", CompanionLook.ALL.first().id)
    }
}
