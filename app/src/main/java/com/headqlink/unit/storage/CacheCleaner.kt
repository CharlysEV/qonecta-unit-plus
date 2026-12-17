package com.headqlink.unit.storage

import java.io.File

/**
 * «Liberar espacio» (#200): what Android itself treats as disposable, the app's cache folder (web pages, album art,
 * TV guide, update downloads...). Settings, photos, pairings, keys, trips and logs live elsewhere and stay.
 * The game the emulator is running right now is kept ([KEEP]).
 */
object CacheCleaner {
    /** Folders inside the cache that are in use while the app runs. */
    val KEEP = setOf("emu_active")

    fun sizeBytes(cacheDir: File): Long =
        cacheDir.listFiles().orEmpty().filter { it.name !in KEEP }.sumOf { sizeOf(it) }

    /** Deletes the cache's contents except [KEEP]; returns the bytes freed. */
    fun clear(cacheDir: File): Long {
        var freed = 0L
        for (f in cacheDir.listFiles().orEmpty()) {
            if (f.name in KEEP) continue
            val size = sizeOf(f)
            f.walkBottomUp().forEach { it.delete() }
            if (!f.exists()) freed += size else freed += size - sizeOf(f)
        }
        return freed
    }

    private fun sizeOf(f: File): Long =
        if (f.isFile) f.length() else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun human(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(java.util.Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1L shl 20 -> String.format(java.util.Locale.ROOT, "%.0f MB", bytes / (1024.0 * 1024))
        else -> String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0)
    }
}
