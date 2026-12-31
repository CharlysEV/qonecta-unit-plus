package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Test

class TvFoldersTest {
    private val all = listOf("IT | Cinema", "IT | Sport", "ES | Deportes", "Música")

    @Test
    fun `the starred ones go first and the rest keep the list's order`() {
        assertEquals(listOf("ES | Deportes", "IT | Cinema", "IT | Sport", "Música"), TvFolders.ordered(all, setOf("ES | Deportes", "gone")))
        assertEquals(all, TvFolders.ordered(all, emptySet()))
    }

    @Test
    fun `the search ignores accents, case and the order of the words`() {
        assertEquals(listOf("IT | Sport"), TvFolders.matching(all, "sport it"))
        assertEquals(listOf("Música"), TvFolders.matching(all, "MUSICA"))
        assertEquals(all, TvFolders.matching(all, "  "))
    }
}
