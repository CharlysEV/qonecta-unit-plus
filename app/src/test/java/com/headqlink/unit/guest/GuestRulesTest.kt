package com.headqlink.unit.guest

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestRulesTest {
    private interface Service { fun ids(): IntArray; fun quota(): Long; fun name(): String? }
    private fun method(name: String) = Service::class.java.getMethod(name)

    @Test fun `each guest keeps its place and the least needed one leaves`() {
        fun seat(pkg: String?, used: Long, alive: Boolean, working: Boolean = false) = GuestSlots.Seat(pkg, used, alive, working)
        // Its own place, alive or not.
        assertEquals(1, GuestSlots.choose(listOf(seat(null, 0, false), seat("a", 5, false), seat("b", 9, true)), "a"))
        // An empty one before another app's, and among those the one left longest ago.
        assertEquals(2, GuestSlots.choose(listOf(seat("x", 1, true), seat("a", 5, false), seat(null, 0, false)), "c"))
        assertEquals(1, GuestSlots.choose(listOf(seat("x", 1, true), seat("a", 5, false), seat("b", 9, false)), "c"))
        // All busy: the one playing music stays, however long ago it was opened.
        assertEquals(1, GuestSlots.choose(listOf(seat("music", 1, true, true), seat("a", 5, true), seat("b", 9, true)), "c"))
        assertEquals(0, GuestSlots.choose(List(3) { seat("p$it", 10L + it, true, true) }, "c"))
    }

    @Test fun `no guest is told that this is a car`() {
        for (car in listOf("android.hardware.type.automotive", "android.car", "android.software.car.templates_host", "com.android.car.ui"))
            assertTrue(car, GuestSystem.carOnly(car))
        for (plain in listOf("android.hardware.touchscreen", "android.hardware.wifi", "android.software.webview", "android.cardreader", null))
            assertFalse("$plain", GuestSystem.carOnly(plain))
    }

    @Test fun `a process knows its place`() {
        val names = listOf("com.x:guest" to 0, "com.x:guest1" to 1, "com.x:guest2" to 2, "com.x:guestc0" to 0, "com.x:guestc7" to 0, "com.x:guestc8" to 1, "com.x:guestc23" to 2, "com.x" to 0)
        for ((name, place) in names) assertEquals(name, place, GuestSlots.indexOf(name))
    }

    @Test fun `the diary knows whose line it is`() {
        assertEquals(8096, GuestDiary.pidOf("12-30 22:09:36.589  8096  8101 I QuGuest : guest service"))
        assertEquals(null, GuestDiary.pidOf("--------- beginning of main"))
    }

    @Test fun `keys of two guests never meet`() {
        assertEquals("USRPKEY_com.a/_main_", GuestKeys.name("com.a", "USRPKEY__main_"))
        assertEquals("USRCERT_com.b/_main_", GuestKeys.name("com.b", "USRCERT__main_"))
        assertEquals("other", GuestKeys.name("com.a", "other"))
        // Asking for the list gives a beginning, not a name.
        assertEquals("USRPKEY_com.a/", GuestKeys.name("com.a", "USRPKEY_"))
    }

    @Test fun `only a refusal about who the guest is gets an answer`() {
        val ids = GuestSystem.refused("appwidget", method("ids"), SecurityException("Package com.a does not belong to 10171"))
        assertEquals(0, (ids!!.value as IntArray).size)
        assertEquals(0L, GuestSystem.refused("mount", method("quota"), SecurityException("uid 1000 does not have android.permission.STORAGE_INTERNAL"))!!.value)
        assertNotNull(GuestSystem.refused("x", method("name"), IllegalArgumentException("Unknown package: com.a")))
        assertNull(GuestSystem.refused("wifi", method("ids"), SecurityException("Neither user 10171 nor current process has android.permission.CAMERA.")))
        assertNull(GuestSystem.refused("x", method("ids"), IllegalStateException("Unknown package: com.a")))
    }

    @Test fun `a screen that exists once is not opened twice`() {
        val top = Intent.FLAG_ACTIVITY_CLEAR_TOP
        val single = Intent.FLAG_ACTIVITY_SINGLE_TOP
        fun way(i: Int, n: Int, mode: Int = ActivityInfo.LAUNCH_MULTIPLE, flags: Int = 0) = GuestTasks.way(i, n, mode, flags)
        assertEquals(GuestTasks.Way.NEW, way(-1, 3, ActivityInfo.LAUNCH_SINGLE_TASK))
        assertEquals(GuestTasks.Way.REUSE, way(0, 3, ActivityInfo.LAUNCH_SINGLE_TASK))
        assertEquals(GuestTasks.Way.REUSE, way(2, 3, ActivityInfo.LAUNCH_SINGLE_TOP))
        assertEquals(GuestTasks.Way.NEW, way(1, 3, ActivityInfo.LAUNCH_SINGLE_TOP))
        assertEquals(GuestTasks.Way.NEW, way(2, 3))
        assertEquals(GuestTasks.Way.REUSE, way(2, 3, flags = single))
        assertEquals(GuestTasks.Way.REUSE, way(0, 3, flags = single or top))
        assertEquals(GuestTasks.Way.NEW_OVER, way(0, 3, flags = top))
        assertEquals(GuestTasks.Way.NEW, way(0, 3, ActivityInfo.LAUNCH_SINGLE_TASK, Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    @Test fun `folders of native code are called as in an installed app`() {
        assertEquals("arm64", GuestStore.isa("arm64-v8a"))
        assertEquals("arm", GuestStore.isa("armeabi-v7a"))
        assertEquals("x86_64", GuestStore.isa("x86_64"))
    }
}

class GuestAxmlTest {
    /** The smallest manifest: a resource map with one name and one tag with one number. */
    private fun manifest(attribute: Int, value: Int): ByteArray {
        val b = java.nio.ByteBuffer.allocate(8 + 12 + 56).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.putShort(0x0003).putShort(8).putInt(b.capacity())
        b.putShort(0x0180).putShort(8).putInt(12).putInt(attribute)
        b.putShort(0x0102).putShort(16).putInt(56).putInt(1).putInt(-1)
        b.putInt(-1).putInt(0).putShort(20).putShort(20).putShort(1).putShort(0).putShort(0).putShort(0)
        b.putInt(-1).putInt(0).putInt(-1).putShort(8).put(0).put(0x10).putInt(value)
        return b.array()
    }

    @Test fun `the oldest Android an app accepts is read from the file`() {
        assertEquals(32, GuestAxml.minSdk(manifest(0x0101020c, 32)))
        assertNull(GuestAxml.minSdk(manifest(0x01010270, 32)))
        assertNull(GuestAxml.minSdk(ByteArray(5)))
        assertEquals(listOf("11", "12", "12L", "13", "16"), listOf(30, 31, 32, 33, 36).map(GuestAxml::androidName))
    }
}

/** Two guests in view, and the size and place each one believes it has. */
class GuestDeskRulesTest {
    @Test
    fun theSystemOnlyHearsOfAnimationsItKnows() {
        assertEquals(0x010a0000, GuestSystem.knownResource(0x010a0000))
        assertEquals(0, GuestSystem.knownResource(0x7f010012))
        assertEquals(0, GuestSystem.knownResource(0))
    }

    @Test fun `the divider goes by steps and leaves room for both`() {
        assertEquals(50, GuestDeskActivity.shareAfter(50, 0f, 2400))
        assertEquals(60, GuestDeskActivity.shareAfter(50, 250f, 2400))
        assertEquals(25, GuestDeskActivity.shareAfter(50, -2000f, 2400))
        assertEquals(75, GuestDeskActivity.shareAfter(50, 2000f, 2400))
        assertEquals(50, GuestDeskActivity.shareAfter(50, 300f, 0))
    }

    @Test fun `a dialog stays inside the half of its guest`() {
        val (low, high, middle) = Triple(3, 5, 1)
        fun at(side: Int, offset: Int, size: Int) = GuestInput.within(side, low, high, offset, size, 1361, 2560, 2560)
        assertEquals("centred on its half", 680 to 800, at(middle, 0, 800))
        assertEquals("whole width is the width of the half", 680 to 1199, at(middle, 0, WindowManager.LayoutParams.MATCH_PARENT))
        assertEquals("never wider than it", 680 to 1199, at(middle, 0, 2000))
        assertEquals(1381 to 300, at(low, 20, 300))
        assertEquals(20 to 300, at(high, 20, 300))
        assertEquals("not said: the system measures it", 680 to WindowManager.LayoutParams.WRAP_CONTENT, at(middle, 0, WindowManager.LayoutParams.WRAP_CONTENT))
    }

    @Test fun `losing the front to the guest beside it is not leaving`() {
        assertTrue(GuestLife.onlyLostFocus(shared = true, inView = true, topOfGuest = true, leaving = false))
        assertFalse("alone, it left", GuestLife.onlyLostFocus(shared = false, inView = true, topOfGuest = true, leaving = false))
        assertFalse("out of view", GuestLife.onlyLostFocus(shared = true, inView = false, topOfGuest = true, leaving = false))
        assertFalse("under another screen of its own", GuestLife.onlyLostFocus(shared = true, inView = true, topOfGuest = false, leaving = false))
        assertFalse("closing", GuestLife.onlyLostFocus(shared = true, inView = true, topOfGuest = true, leaving = true))
    }

    @Test fun `a screen starts again only for a size it does not handle itself`() {
        val size = ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_ORIENTATION
        assertTrue(GuestLife.mustStartAgain(size, 0))
        assertTrue(GuestLife.mustStartAgain(size, ActivityInfo.CONFIG_ORIENTATION))
        assertFalse(GuestLife.mustStartAgain(size, size))
        // SuperTuxKart: names the size but not its shorter side; the car's bar showing up must not start it again.
        assertFalse(GuestLife.mustStartAgain(ActivityInfo.CONFIG_SCREEN_SIZE or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE, 0x7f7))
        assertFalse(GuestLife.mustStartAgain(ActivityInfo.CONFIG_FONT_SCALE, 0))
        assertFalse(GuestLife.mustStartAgain(0, 0))
    }

    @Test fun `a tap on the divider goes round halves, more left, more right`() {
        assertEquals(65, GuestDeskActivity.nextShare(50))
        assertEquals(35, GuestDeskActivity.nextShare(65))
        assertEquals(50, GuestDeskActivity.nextShare(35))
        assertEquals(35, GuestDeskActivity.nextShare(75))
    }

    @Test fun `the size of a guest goes by tens between two limits`() {
        assertEquals(110, GuestTaste.step(100, true))
        assertEquals(90, GuestTaste.step(100, false))
        assertEquals(200, GuestTaste.step(200, true))
        assertEquals(60, GuestTaste.step(60, false))
    }

    @Test fun `a pair keeps its spot, whichever side each one is on`() {
        fun pair(a: String, b: String, share: Int = 50) = GuestTaste.Together(a, b, share)
        val known = listOf(pair("a", "b"), pair("c", "d"))
        assertEquals(listOf(pair("a", "b"), pair("d", "c", 35)), GuestTaste.remember(known, pair("d", "c", 35)))
        assertEquals(listOf(pair("e", "a")) + known, GuestTaste.remember(known, pair("e", "a")))
        val six = (1..6).map { pair("x$it", "y") }
        assertEquals(6, GuestTaste.remember(six, pair("z", "y")).size)
    }

    @Test fun `the pairs are read as they were written, and what is broken is left out`() {
        val pairs = listOf(GuestTaste.Together("com.waze", "com.spotify.music", 65), GuestTaste.Together("a", "b", 50))
        assertEquals(pairs, GuestTaste.read(GuestTaste.write(pairs)))
        assertEquals(emptyList<GuestTaste.Together>(), GuestTaste.read(""))
        assertEquals(listOf(GuestTaste.Together("a", "b", 75)), GuestTaste.read("a b 99\na b\na b x"))
    }

    @Test fun `only a keyboard's push from below is told apart`() {
        val was = Rect().apply { left = 133; top = 85; right = 1332; bottom = 1440 }
        fun now(l: Int, t: Int, r: Int, b: Int) = Rect().apply { left = l; top = t; right = r; bottom = b }
        assertTrue(GuestWindowView.shrunkFromBelow(was, now(133, 85, 1332, 862)))
        assertFalse(GuestWindowView.shrunkFromBelow(was, now(133, 85, 2560, 862)))
        assertFalse(GuestWindowView.shrunkFromBelow(was, now(133, 85, 1332, 1500)))
    }

    @Test fun `the guest being looked at never leaves to make room`() {
        fun seat(pkg: String, used: Long, working: Boolean = false, inView: Boolean = false) =
            GuestSlots.Seat(pkg = pkg, used = used, alive = true, working = working, inView = inView)
        assertEquals(1, GuestSlots.choose(listOf(seat("a", 1, inView = true), seat("b", 3), seat("c", 5)), "d"))
        assertEquals("not even for one that plays", 1, GuestSlots.choose(listOf(seat("a", 1, inView = true), seat("b", 3, working = true), seat("c", 5, inView = true)), "d"))
        assertEquals("its own place, if it has one", 2, GuestSlots.choose(listOf(seat("a", 1), seat("b", 3), seat("d", 5, inView = true)), "d"))
    }
}
