package com.headqlink.unit.bridgehost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the phone sends for an APK push can't escape the OTA folder or point the car elsewhere (#134). */
class OtaInputGuardTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun namesStayInsideTheOtaFolder() {
        val dir = tmp.newFolder("ota_apks")
        for ((id, name) in listOf(
            "../../shared_prefs/x" to "a.apk",
            "ok" to "../../../files/evil.apk",
            """..\..\x""" to "..",
            "" to "",
            "/abs/path" to "/data/local/tmp/x.apk",
        )) {
            val f = OtaInputGuard.tempFile(dir, id, name)
            assertNotNull(f)
            assertEquals(dir.canonicalFile, f!!.canonicalFile.parentFile)
            assertTrue(f.name.endsWith(".apk"))
            assertFalse(f.name.contains(".."))
        }
        assertEquals("1700000_QonectaUnit_0.6.89-extended.apk", OtaInputGuard.tempFile(dir, "1700000", "QonectaUnit_0.6.89-extended.apk")!!.name)
    }

    @Test fun downloadsOnlyFromThePhoneOnTheLocalNetwork() {
        assertTrue(OtaInputGuard.isLocalPhoneUrl("http://192.168.49.1:8788/download/com.tencent.qqmusiccar.apk"))
        assertTrue(OtaInputGuard.isLocalPhoneUrl("http://10.75.20.3:8788/download/x.apk"))
        assertTrue(OtaInputGuard.isLocalPhoneUrl("http://172.20.10.1:8788/download/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("https://example.com/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("http://example.com/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("http://8.8.8.8/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("http://172.32.0.1/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("file:///data/data/x"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("http://user@192.168.1.2/x.apk"))
        assertFalse(OtaInputGuard.isLocalPhoneUrl("http://192.168.1.300/x.apk"))
    }
}
