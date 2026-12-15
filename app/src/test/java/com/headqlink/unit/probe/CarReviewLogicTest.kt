package com.headqlink.unit.probe

import com.headqlink.unit.probe.CarReviewLogic.Fingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarReviewLogicTest {

    private val privapp = """
        <?xml version="1.0" encoding="utf-8"?>
        <!-- Ejemplo: <privapp-permissions package="com.comentado.fuera"> -->
        <permissions>
            <privapp-permissions package="com.leapmotor.appstore">
                <permission name="android.permission.INSTALL_PACKAGES"/>
                <permission name="com.leapmotor.permission.CAR_INFO"/>
            </privapp-permissions>
            <privapp-permissions package="com.tencent.qqmusiccar">
                <permission name="android.permission.REBOOT"/>
            </privapp-permissions>
        </permissions>
    """.trimIndent()

    @Test
    fun extractsPackagesFromPrivappXml() {
        assertEquals(listOf("com.leapmotor.appstore", "com.tencent.qqmusiccar"), CarReviewLogic.extractPackages(privapp))
    }

    @Test
    fun extractsPackagesFromSysconfigAndCustomLists() {
        val sysconfig = """
            <config>
                <allow-in-power-save package="com.neusoft.carlauncher" />
                <system-user-whitelisted-app package='com.leapmotor.carcontrol'/>
                <feature name="android.software.app_widgets" />
            </config>
        """.trimIndent()
        assertEquals(listOf("com.leapmotor.carcontrol", "com.neusoft.carlauncher"), CarReviewLogic.extractPackages(sysconfig))

        val custom = """
            <whitelist>
                <item>com.tencent.qqmusiccar</item>
                <app name="com.vivaldi.browser" component="com.vivaldi.browser/.Main"/>
                <class>com.leapmotor.store.MainActivity</class>
                <file>/system/etc/leap_white.xml</file>
                <file>apps_list.xml</file>
                <url>https://www.example.com/x</url>
            </whitelist>
        """.trimIndent()
        assertEquals(listOf("com.tencent.qqmusiccar", "com.vivaldi.browser"), CarReviewLogic.extractPackages(custom))

        assertEquals(listOf("com.a.b", "com.c.d"), CarReviewLogic.extractPackages("com.a.b,com.c.d\ncom.a.b"))
        assertTrue(CarReviewLogic.extractPackages("version 1.2.3 nada").isEmpty())
        assertTrue(CarReviewLogic.extractPackages("<!-- -->e.g. resources.arsc y traced_probes.te").isEmpty())
    }

    @Test
    fun detectsOurId() {
        assertTrue(CarReviewLogic.mentionsId(privapp))
        assertTrue(CarReviewLogic.mentionsId("<item>com.tencent.qqmusiccar/.MainActivity</item>"))
        assertFalse(CarReviewLogic.mentionsId("<item>com.tencent.qqmusiccarx</item>"))
        assertFalse(CarReviewLogic.mentionsId("<item>xcom.tencent.qqmusiccar</item>"))
        assertFalse(CarReviewLogic.mentionsId("<!-- com.tencent.qqmusiccar --><item>com.otra.app</item>"))

        val files = mapOf(
            "/system/etc/a.xml" to listOf("com.a.b"),
            "/vendor/etc/leap_white.xml" to listOf("com.a.b", CarReviewLogic.OUR_ID),
        )
        assertEquals(listOf("/vendor/etc/leap_white.xml"), CarReviewLogic.filesMentioning(files))
        assertTrue(CarReviewLogic.filesMentioning(mapOf("/x" to listOf("com.a.b"))).isEmpty())
    }

    @Test
    fun whitelistCandidates() {
        assertTrue(CarReviewLogic.isWhitelistCandidate("/system/etc/permissions/privapp-permissions-leap.xml"))
        assertTrue(CarReviewLogic.isWhitelistCandidate("app_whitelist.json"))
        assertTrue(CarReviewLogic.isWhitelistCandidate("platform.xml", "<allow-in-power-save package=\"x.y\"/>"))
        assertFalse(CarReviewLogic.isWhitelistCandidate("android.hardware.camera.xml", "<feature name=\"android.hardware.camera\"/>"))
        assertFalse(CarReviewLogic.isWhitelistCandidate("hosts"))
        // Palabras sueltas en comentarios o nombres de clase no hacen lista.
        assertFalse(CarReviewLogic.isWhitelistCandidate("audio_effects.conf", "# a simple form is allowed where just"))
        assertFalse(CarReviewLogic.isWhitelistCandidate("dirty-image-objects", "android.ddm.DdmHandleAppName"))
        assertFalse(CarReviewLogic.isWhitelistCandidate("event-log-tags", "(trusted_time|2|3)"))
        assertTrue(CarReviewLogic.isWhitelistCandidate("apps.xml", "<hidden-api-whitelisted-app package=\"a.b\"/>"))
        assertTrue(CarReviewLogic.isWhitelistCandidate("apps.json", "{\"pkg\": \"com.leapmotor.store\"}"))
        assertTrue(CarReviewLogic.isWhitelistCandidate("apps.xml", "<item>com.tencent.qqmusiccar</item>"))
        assertTrue(CarReviewLogic.isSniffable("platform.xml"))
        assertFalse(CarReviewLogic.isSniffable("init.rc"))
        assertFalse(CarReviewLogic.isSniffable("preloaded-classes"))
        assertTrue(CarReviewLogic.isTextFile("a.xml"))
        assertTrue(CarReviewLogic.isTextFile("hosts"))
        assertFalse(CarReviewLogic.isTextFile("libfoo.so"))
    }

    @Test
    fun packageKinds() {
        assertTrue(CarReviewLogic.isCarMakerPackage("com.leapmotor.carcontrol"))
        assertTrue(CarReviewLogic.isCarMakerPackage("com.neusoft.ota"))
        assertFalse(CarReviewLogic.isCarMakerPackage("com.tencent.qqmusiccar"))
        assertTrue(CarReviewLogic.isStorePackage("com.leapmotor.appstore"))
        assertTrue(CarReviewLogic.isStorePackage("com.android.vending"))
        assertFalse(CarReviewLogic.isStorePackage("com.android.keystore"))
    }

    private val base = Fingerprint(
        time = 1_765_700_000_000L,
        build = "LEAP 1.0",
        files = mapOf("/system/etc/a.xml" to "aaa", "/system/etc/b.xml" to "bbb", "/vendor/etc/c.xml" to "ccc"),
        packages = mapOf("com.leapmotor.appstore" to "1.0 (1)", "com.tencent.qqmusiccar" to "0.6.129 (170)", "com.old" to "2 (2)"),
    )

    @Test
    fun identicalFingerprintsHaveNoChanges() {
        val d = CarReviewLogic.diff(base, base.copy(time = base.time + 1000))
        assertTrue(d.isEmpty)
        assertTrue(CarReviewLogic.describeDiff(base, base).contains("SIN CAMBIOS"))
    }

    @Test
    fun diffFindsEveryKindOfChange() {
        val after = base.copy(
            build = "LEAP 1.1",
            files = mapOf("/system/etc/a.xml" to "aaa", "/system/etc/b.xml" to "XXX", "/odm/etc/new.xml" to "nnn"),
            packages = mapOf("com.leapmotor.appstore" to "1.1 (2)", "com.tencent.qqmusiccar" to "0.6.129 (170)", "com.new" to "1 (1)"),
        )
        val d = CarReviewLogic.diff(base, after)
        assertFalse(d.isEmpty)
        assertEquals("LEAP 1.1", d.buildChange?.after)
        assertEquals(listOf("/odm/etc/new.xml"), d.addedFiles)
        assertEquals(listOf("/vendor/etc/c.xml"), d.removedFiles)
        assertEquals(listOf("/system/etc/b.xml"), d.changedFiles)
        assertEquals(listOf("com.new" to "1 (1)"), d.addedPackages)
        assertEquals(listOf("com.old" to "2 (2)"), d.removedPackages)
        assertEquals(listOf(CarReviewLogic.Change("com.leapmotor.appstore", "1.0 (1)", "1.1 (2)")), d.changedPackages)

        val text = CarReviewLogic.describeDiff(base, after)
        assertTrue(text.contains("Ficheros cambiados (1)"))
        assertTrue(text.contains("com.leapmotor.appstore: 1.0 (1) → 1.1 (2)"))
        assertFalse(text.contains("SIN CAMBIOS"))
    }

    @Test
    fun firstReviewSaysSo() {
        assertTrue(CarReviewLogic.describeDiff(null, base).contains("Primera revisión"))
    }

    @Test
    fun fingerprintRoundTrip() {
        val fp = base.copy(partial = true, build = "con\ttab")
        val back = CarReviewLogic.parse(CarReviewLogic.serialize(fp))
        assertEquals(fp.copy(build = "con tab"), back)
        assertNull(CarReviewLogic.parse("basura"))
        assertNull(CarReviewLogic.parse(""))
    }
}
