package com.headqlink.unit.bridgehost

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #162: Tailscale addresses are reached through the phone, where Tailscale runs. */
class UnitHttpBridgeTailnetTest {
    @Test
    fun recognisesTailscaleAddresses() {
        assertTrue(UnitHttpBridge.isTailnetUrl("http://100.68.147.72:8123/api/states"))
        assertTrue(UnitHttpBridge.isTailnetUrl("http://100.127.255.1:8123"))
        assertTrue(UnitHttpBridge.isTailnetUrl("https://ha.tail1234.ts.net/api/states"))
        assertFalse(UnitHttpBridge.isTailnetUrl("http://100.128.0.1:8123"))
        assertFalse(UnitHttpBridge.isTailnetUrl("http://100.63.0.1:8123"))
        assertFalse(UnitHttpBridge.isTailnetUrl("http://192.168.1.20:8123"))
        assertFalse(UnitHttpBridge.isTailnetUrl("https://abc.ui.nabu.casa"))
        assertFalse(UnitHttpBridge.isTailnetUrl("not a url"))
    }
}
