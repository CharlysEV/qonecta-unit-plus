package com.headqlink.unit.look

import com.headqlink.unit.look.HomeInk.Ink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeInkTest {
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    @Test fun theDriversChoiceWinsOverThePicture() {
        for (light in listOf(null, 0f, 0.5f, 1f)) {
            assertEquals(Ink.WHITE, HomeInk.choose(HomeInk.WHITE, light))
            assertEquals(Ink.BLACK, HomeInk.choose(HomeInk.BLACK, light))
        }
    }

    @Test fun automaticFollowsThePicture() {
        assertEquals(Ink.THEME, HomeInk.choose(HomeInk.AUTO, null))
        assertEquals(Ink.THEME, HomeInk.choose(HomeInk.AUTO, HomeInk.luminance(0xFF0A0E14.toInt())))
        assertEquals(Ink.WHITE, HomeInk.choose(HomeInk.AUTO, HomeInk.luminance(grey(100))))
        assertEquals(Ink.BLACK, HomeInk.choose(HomeInk.AUTO, HomeInk.luminance(grey(230))))
    }

    /** Whatever the grey behind, the automatic ink keeps the 3 to 1 that large text needs. */
    @Test fun automaticAlwaysReads() {
        for (v in 0..255) {
            val l = HomeInk.luminance(grey(v))
            val ink = when (HomeInk.choose(HomeInk.AUTO, l)) {
                Ink.THEME -> HomeInk.luminance(0xFFEAF2F7.toInt())
                Ink.WHITE -> 1f
                Ink.BLACK -> HomeInk.luminance(0xFF0B1118.toInt())
            }
            val contrast = (maxOf(l, ink) + 0.05f) / (minOf(l, ink) + 0.05f)
            assertTrue("grey $v: $contrast", contrast >= 2.95f)
        }
    }

    @Test fun lightIsTheMeanOfWhatIsBehind() {
        assertEquals(0.5f, HomeInk.light(intArrayOf(grey(0), grey(255))), 0.001f)
        assertEquals(0f, HomeInk.light(intArrayOf()), 0f)
    }
}
