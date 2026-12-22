package com.headqlink.unit.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitUpdateNoticeTest {
    @Test
    fun readsTheNumbersOfEveryKindOfBuild() {
        assertEquals(listOf(0, 6, 162), UnitUpdateNotice.numbers("v0.6.162-extended"))
        assertEquals(listOf(0, 6, 165), UnitUpdateNotice.numbers("0.6.165-extended-lab"))
        assertEquals(listOf(1, 1, 21), UnitUpdateNotice.numbers("v1.1.21-core"))
        assertEquals(emptyList<Int>(), UnitUpdateNotice.numbers("?"))
    }

    @Test
    fun onlyAHigherNumberIsAnUpdate() {
        assertTrue(UnitUpdateNotice.isNewer("v0.6.165-extended", "0.6.162-extended"))
        assertTrue(UnitUpdateNotice.isNewer("v0.6.162-extended", "0.6.99-extended"))
        assertFalse(UnitUpdateNotice.isNewer("v0.6.162-extended", "0.6.162-extended"))
        assertFalse(UnitUpdateNotice.isNewer("v0.6.162-extended", "0.6.165-extended-lab"))
        assertFalse(UnitUpdateNotice.isNewer("", "0.6.162-extended"))
    }

    @Test
    fun picksTheLatestOfTheCarsEditionAndSkipsFirefox() {
        val json = """{"releases":[
            {"version":"v0.6.162-extended","edition":"unit_plus"},
            {"version":"v0.6.170-extended-firefox","edition":"unit_plus"},
            {"version":"v0.6.159-extended","edition":"unit_plus"},
            {"version":"v1.1.21-core","edition":"core"},
            {"version":"v0.2.72","edition":"companion"}]}"""
        assertEquals("unit_plus", UnitUpdateNotice.editionOf("0.6.162-extended"))
        assertEquals("core", UnitUpdateNotice.editionOf("1.1.20-core"))
        assertEquals("v0.6.162-extended", UnitUpdateNotice.latestIn(json, "unit_plus"))
        assertEquals("v1.1.21-core", UnitUpdateNotice.latestIn(json, "core"))
        assertNull(UnitUpdateNotice.latestIn("not json", "core"))
    }
}
