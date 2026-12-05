package com.headqlink.unit.companion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CompanionAppUpdaterTest {

    @Test
    fun parseAndCleanVersionsHandleTagsAndSuffixes() {
        assertArrayEquals(intArrayOf(0, 2, 10), CompanionAppUpdater.parseVersion("v0.2.10"))
        assertArrayEquals(intArrayOf(0, 2, 10), CompanionAppUpdater.parseVersion("0.2.10-beta"))
        assertNull(CompanionAppUpdater.parseVersion("dev-build"))

        assertEquals("0.2.10", CompanionAppUpdater.cleanVersion("v0.2.10-beta"))
        assertEquals("1.3.4", CompanionAppUpdater.cleanVersion("V1.3.4"))
    }

    @Test
    fun isNewerComparesNumericallyNotLexicographically() {
        assertTrue(CompanionAppUpdater.isNewer("v0.2.10", "0.2.9"))
        assertTrue(CompanionAppUpdater.isNewer("v0.3.0", "0.2.99"))
        assertFalse(CompanionAppUpdater.isNewer("v0.2.10", "0.2.10"))
        assertFalse(CompanionAppUpdater.isNewer("v0.2.9", "0.2.10"))
        assertFalse(CompanionAppUpdater.isNewer("invalid", "0.2.10"))
    }

    @Test
    fun parseMetadataJsonExtractsReleaseFields() {
        val json = """
            {
              "id": "rel-companion-0-2-11",
              "edition": "companion",
              "version": "v0.2.11",
              "title": "Qonecta Companion 0.2.11",
              "changelog_md": "- **Nuevo**: auto-actualizador directo\n- Mejoras en UI",
              "visibility": "beta",
              "file_name": "QonectaUnitCompanion_0.2.11-release.apk",
              "file_size_bytes": 3456789,
              "sha256": "abcdef0123456789",
              "created_at": "2026-11-27T11:00:00.000Z",
              "download_url": "https://qonecta.app/api/app-update/companion/download?id=rel-companion-0-2-11"
            }
        """.trimIndent()

        val rel = CompanionAppUpdater.parseMetadataJson(json)
        assertNotNull(rel)
        assertEquals("rel-companion-0-2-11", rel!!.id)
        assertEquals("0.2.11", rel.cleanVersion)
        assertEquals("ABCDEF0123456789", rel.sha256)
        assertEquals(3456789L, rel.fileSizeBytes)
        assertEquals(
            "https://qonecta.app/api/app-update/companion/download?id=rel-companion-0-2-11",
            rel.downloadUrl,
        )

        val formatted = CompanionAppUpdater.formatChangelogPlain(rel.changelogMd)
        assertTrue(formatted.contains("• Nuevo: auto-actualizador directo"))
        assertTrue(formatted.contains("• Mejoras en UI"))
    }

    @Test
    fun sha256HexComputesUppercaseDigest() {
        val tmp = File.createTempFile("qonecta-upd-test", ".bin")
        try {
            tmp.writeText("qonecta-ota-test", Charsets.UTF_8)
            val hash = CompanionAppUpdater.sha256Hex(tmp)
            assertEquals(64, hash.length)
            assertEquals(hash, hash.uppercase())
            assertEquals(hash, CompanionAppUpdater.sha256Hex(tmp))
        } finally {
            tmp.delete()
        }
    }
}
