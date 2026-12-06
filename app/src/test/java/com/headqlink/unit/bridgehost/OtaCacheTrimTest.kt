package com.headqlink.unit.bridgehost

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaCacheTrimTest {
    private fun dirWith(vararg names: String): Pair<File, List<File>> {
        val dir = Files.createTempDirectory("ota_apks").toFile()
        val files = names.mapIndexed { i, n ->
            File(dir, n).apply {
                writeBytes(ByteArray(1024))
                setLastModified(1_000_000L + i * 1_000L)
            }
        }
        return dir to files
    }

    @Test
    fun keepsOnlyTheGivenApk() {
        val (dir, files) = dirWith("a_old.apk", "b_last.apk", "c_partial.apk")
        val note = CompanionBridgeHost.trimOtaDir(dir, keep = files[1])
        assertEquals(listOf("b_last.apk"), dir.list()!!.toList())
        assertTrue(note.contains("removed 2"))
    }

    @Test
    fun withoutKeepItLeavesTheNewest() {
        val (dir, _) = dirWith("1.apk", "2.apk", "3.apk")
        CompanionBridgeHost.trimOtaDir(dir)
        assertEquals(listOf("3.apk"), dir.list()!!.toList())
    }

    @Test
    fun downloadsKeepOnlyTheNewestApk() {
        val saved = listOf(
            CompanionBridgeHost.SavedApk(1, "QonectaUnit_0.6.80-extended.apk", 100, 75),
            CompanionBridgeHost.SavedApk(2, "QonectaUnit_0.6.88-extended.apk", 300, 75),
            CompanionBridgeHost.SavedApk(3, "QonectaUnit_0.6.81-extended.apk", 200, 75),
            CompanionBridgeHost.SavedApk(4, "notes.txt", 400, 1),
        )
        val gone = CompanionBridgeHost.oldSavedApks(saved).map { it.id }.sorted()
        assertEquals(listOf(1L, 3L), gone)
    }

    @Test
    fun downloadsWithOneOrNoApkStayAsTheyAre() {
        assertTrue(CompanionBridgeHost.oldSavedApks(emptyList()).isEmpty())
        val one = listOf(CompanionBridgeHost.SavedApk(7, "QonectaUnit_0.6.88-extended.apk", 300, 75))
        assertTrue(CompanionBridgeHost.oldSavedApks(one).isEmpty())
        // Same second: the later id is the newer one.
        val twins = listOf(
            CompanionBridgeHost.SavedApk(8, "a.apk", 300, 75),
            CompanionBridgeHost.SavedApk(9, "b.apk", 300, 75),
        )
        assertEquals(listOf(8L), CompanionBridgeHost.oldSavedApks(twins).map { it.id })
    }

    @Test
    fun missingOrEmptyFolderIsFine() {
        val dir = File(Files.createTempDirectory("x").toFile(), "ota_apks")
        assertFalse(dir.exists())
        assertTrue(CompanionBridgeHost.trimOtaDir(dir).contains("removed 0"))
    }
}
