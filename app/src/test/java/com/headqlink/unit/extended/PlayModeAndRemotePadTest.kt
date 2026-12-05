package com.headqlink.unit.extended

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.bridge.BridgeCodec
import com.headqlink.unit.bridge.BridgeMessage
import com.headqlink.unit.extended.emu.EmuConsole
import com.headqlink.unit.extended.emu.EmuInput
import com.headqlink.unit.extended.emu.RetroPad
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class PlayModeAndRemotePadTest {

    @After
    fun tearDown() {
        EmuInput.clearRemotePads()
        EmuInput.endGame()
    }

    private fun fakeContext(): Context {
        val map = HashMap<String, Any?>()
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "putBoolean", "putInt", "putString", "putFloat", "putLong", "putStringSet" -> {
                    map[args[0] as String] = args[1]
                    proxy
                }
                "remove" -> {
                    map.remove(args[0] as String)
                    proxy
                }
                "clear" -> {
                    map.clear()
                    proxy
                }
                "commit" -> true
                "apply" -> null
                else -> proxy
            }
        } as SharedPreferences.Editor

        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> (map[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                "getInt" -> (map[args[0] as String] as? Int) ?: (args[1] as Int)
                "getString" -> (map[args[0] as String] as? String) ?: (args[1] as? String)
                "getFloat" -> (map[args[0] as String] as? Float) ?: (args[1] as Float)
                "getLong" -> (map[args[0] as String] as? Long) ?: (args[1] as Long)
                "getStringSet" -> (map[args[0] as String] as? Set<*>) ?: (args[1] as? Set<*>)
                "contains" -> map.containsKey(args[0] as String)
                "edit" -> editor
                "getAll" -> map
                else -> null
            }
        } as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    @Test
    fun playOnlyModeDefaultsFalseAndPersists() {
        val settings = Settings(fakeContext())
        assertFalse(settings.playOnlyMode)
        settings.playOnlyMode = true
        assertTrue(settings.playOnlyMode)
        settings.playOnlyMode = false
        assertFalse(settings.playOnlyMode)
    }

    @Test
    fun emuPadBridgeMessageRoundTripsCleanly() {
        val mask = RetroPad.mask(RetroPad.Btn.A) or RetroPad.mask(RetroPad.Btn.START) or RetroPad.mask(RetroPad.Btn.LEFT)
        val raw = BridgeCodec.encode(BridgeMessage.EmuPad(player = 1, mask = mask, active = true, deviceName = "Xbox Wireless"))
        val decoded = BridgeCodec.decode(raw) as BridgeMessage.EmuPad
        assertEquals(1, decoded.player)
        assertEquals(mask, decoded.mask)
        assertTrue(decoded.active)
        assertEquals("Xbox Wireless", decoded.deviceName)
    }

    @Test
    fun remotePadAppliesAndReleasesPlayerSlotsAndSelectStart() {
        val p1 = RetroPad()
        val p2 = RetroPad()
        var triggeredSelectStart = false
        p1.setOnSelectStart { triggeredSelectStart = true }
        EmuInput.newGame(p1, p2, EmuConsole.SNES)

        val mask1 = RetroPad.mask(RetroPad.Btn.A) or RetroPad.mask(RetroPad.Btn.UP)
        EmuInput.applyRemotePad(0, mask1, true, "Xbox Wireless Controller")
        assertTrue(EmuInput.hasRemotePad())
        assertEquals("Xbox Wireless Controller", EmuInput.remotePadLabel())
        assertEquals(mask1, p1.read())

        val selStart = RetroPad.mask(RetroPad.Btn.SELECT) or RetroPad.mask(RetroPad.Btn.START)
        EmuInput.applyRemotePad(0, selStart, true, "Xbox Wireless Controller")
        assertTrue(triggeredSelectStart)

        EmuInput.applyRemotePad(1, RetroPad.mask(RetroPad.Btn.B), true, "DualSense")
        assertEquals("Companion M1·M2", EmuInput.remotePadLabel())
        assertEquals(RetroPad.mask(RetroPad.Btn.B), p2.bits())

        EmuInput.clearRemotePads()
        assertFalse(EmuInput.hasRemotePad())
        assertEquals(0, p1.bits())
        assertEquals(0, p2.bits())
    }
}
