package com.headqlink.unit.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CacheCleanerTest {
    @Test
    fun clearsEverythingButTheRunningGame() {
        val cache = Files.createTempDirectory("cache").toFile()
        java.io.File(cache, "WebView/Default/HTTP Cache").apply { mkdirs() }.resolve("a").writeBytes(ByteArray(3000))
        java.io.File(cache, "albumart").apply { mkdirs() }.resolve("b.jpg").writeBytes(ByteArray(2000))
        java.io.File(cache, "epg.json").writeBytes(ByteArray(1000))
        val game = java.io.File(cache, "emu_active").apply { mkdirs() }.resolve("rom.bin").apply { writeBytes(ByteArray(500)) }

        assertEquals(6000L, CacheCleaner.sizeBytes(cache))
        assertEquals(6000L, CacheCleaner.clear(cache))
        assertEquals(0L, CacheCleaner.sizeBytes(cache))
        assertTrue(game.exists())
        assertFalse(java.io.File(cache, "WebView").exists())
        assertEquals(listOf("emu_active"), cache.list()!!.toList())
        cache.deleteRecursively()
    }

    @Test
    fun humanSizes() {
        assertEquals("2 KB", CacheCleaner.human(2048))
        assertEquals("5 MB", CacheCleaner.human(5L * 1024 * 1024))
        assertEquals("1.5 GB", CacheCleaner.human(3L * 512 * 1024 * 1024))
    }
}
