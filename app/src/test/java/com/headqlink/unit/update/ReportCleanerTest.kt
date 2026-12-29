package com.headqlink.unit.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportCleanerTest {
    @Test
    fun nothingThatSaysWhereOrWhoLeavesTheCar() {
        val out = ReportCleaner.clean(
            """
            lat=40.41678 lon=-3.70379
            {"latitude": 40.41678, "longitude":-3.70379}
            geo at 40.41678, -3.70379
            http://u1:secret1@tv.example/get.php?username=u2&password=secret2
            Authorization: Bearer qct_0123456789abcdef0123456789abcdef
            from me@example.com 11:22:33:44:55:66 LFZ93AN90ND000001
            """.trimIndent(),
        )
        assertFalse(Regex("40\\.41|3\\.703|secret|u2|qct_|example\\.com$|11:22|000001").containsMatchIn(out))
    }

    @Test
    fun theUsefulPartStays() {
        val line = "12-28 17:22:01.123 OPENHU: 0.6.198-extended 1920x1080 60.0 fps rtt=12.345 ms, speed 54 km/h"
        assertEquals(line, ReportCleaner.clean(line))
    }

    @Test(timeout = 5_000)
    fun anEndlessLineDoesNotHang() {
        for (c in listOf("x", "1", "a.", "1.234", "://a:", "lat=")) ReportCleaner.clean(c.repeat(800_000 / c.length))
    }

    @Test(timeout = 20_000)
    fun aHugeReportKeepsItsHeadAndItsEnd() {
        val out = ReportCleaner.clean("HEAD\n" + "x 12.5 fps\n".repeat(200_000) + "END")
        assertTrue(out.length <= ReportCleaner.MAX + 10)
        assertTrue(out.startsWith("HEAD") && out.endsWith("END"))
    }
}
