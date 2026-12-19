package com.headqlink.unit.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UnitUpdateClientTest {

    @Test
    fun comparesHubVersionsWithTheInstalledOne() {
        assertTrue(UnitUpdateClient.isNewer("v0.6.70-extended", "0.6.66-extended"))
        assertTrue(UnitUpdateClient.isNewer("v0.7.0-extended", "0.6.66-extended"))
        assertTrue(UnitUpdateClient.isNewer("v0.6.66.1", "0.6.66-extended"))
        assertFalse(UnitUpdateClient.isNewer("v0.6.60-extended", "0.6.66-extended"))
        assertFalse(UnitUpdateClient.isNewer("v0.6.66-extended", "0.6.66-extended"))
        assertFalse("garbage is never an update", UnitUpdateClient.isNewer("", "0.6.66-extended"))
        assertFalse(UnitUpdateClient.isNewer("beta", "0.6.66-extended"))
        assertEquals(listOf(0, 6, 60), UnitUpdateClient.versionParts("v0.6.60-extended"))
    }

    @Test
    fun asksTheHubForTheRightEdition() {
        assertEquals("unit_plus", UnitUpdateClient.edition("0.6.66-extended"))
        assertEquals("core", UnitUpdateClient.edition("1.1.16-core"))
        assertEquals("unit_plus", UnitUpdateClient.updateEdition("0.6.100-extended", firefox = false))
        assertEquals("unit_plus_firefox", UnitUpdateClient.updateEdition("0.6.100-extended", firefox = true))
        assertEquals("core", UnitUpdateClient.updateEdition("1.1.16-core", firefox = true))
        assertEquals("unit_plus_lab", UnitUpdateClient.updateEdition("0.6.138-extended-lab", firefox = false))
        assertEquals("unit_plus_lab_firefox", UnitUpdateClient.updateEdition("0.6.138-extended-lab", firefox = true))
    }

    @Test
    fun downloadsOnlyThroughAWifiWithInternet() {
        val car = UpdateNetwork.Candidate(wifi = false, internet = true, validated = true) // eth0: the car's own data
        val carHotspot = UpdateNetwork.Candidate(wifi = true, internet = false, validated = false) // Wi-Fi for AA/CarPlay
        val phone = UpdateNetwork.Candidate(wifi = true, internet = true, validated = true)
        val phoneUnchecked = UpdateNetwork.Candidate(wifi = true, internet = true, validated = false)
        assertEquals(null, UpdateNetwork.pick(listOf(car)))
        assertEquals(null, UpdateNetwork.pick(listOf(car, carHotspot)))
        assertEquals(2, UpdateNetwork.pick(listOf(car, carHotspot, phone)))
        assertEquals(2, UpdateNetwork.pick(listOf(phoneUnchecked, car, phone)))
        assertEquals(0, UpdateNetwork.pick(listOf(phoneUnchecked, car)))
        assertEquals(null, UpdateNetwork.pick(emptyList()))
    }

    @Test
    fun savedFileNameCannotEscapeTheUpdatesFolder() {
        fun rel(name: String, version: String = "v0.6.70-extended") = UnitUpdateClient.Release(
            id = "x", version = version, title = "", changelog = "", fileName = name, sizeBytes = 0,
            sha256 = "", downloadEndpoint = "/api/app-update/unit/download?id=x", account = "",
        )
        assertEquals("QonectaUnit_0.6.70-extended.apk", UnitUpdateClient.safeFileName(rel("QonectaUnit_0.6.70-extended.apk")))
        assertEquals("QonectaUnit_0.6.70-extended.apk", UnitUpdateClient.safeFileName(rel("")))
        val evil = UnitUpdateClient.safeFileName(rel("../../data/evil"))
        assertFalse(evil.contains("/"))
        assertTrue(evil.endsWith(".apk"))
    }

    @Test
    fun changelogMarkdownBecomesPlainText() {
        val md = "## Novedades\n\n- **Más rápido** al arrancar\n* Ver [la web](https://qonecta.app)\n`code`"
        assertEquals("Novedades\n• Más rápido al arrancar\n• Ver la web\ncode", UnitUpdateDialogs.plainChangelog(md))
    }

    @Test
    fun theCarTokenIsNeverLogged() {
        val src = listOf("src/main/java/com/headqlink/unit/update/UnitUpdateClient.kt", "app/src/main/java/com/headqlink/unit/update/UnitUpdateClient.kt")
            .map(::File).first { it.exists() }.readText()
        val logLines = src.lines().filter { it.contains("AppLog.") }
        assertTrue(logLines.isNotEmpty())
        for (line in logLines) assertFalse("token in log: $line", line.contains("token", ignoreCase = true) && line.contains("$"))
    }
}
