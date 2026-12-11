package com.headqlink.unit.companion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #162: Home Assistant over plain http on the home network or Tailscale, https everywhere else. */
class HaUrlPolicyTest {
    @Test
    fun httpOnlyToHomeOrTailscale() {
        assertTrue(HaUrlPolicy.allowed("http://100.68.147.72:8123"))
        assertTrue(HaUrlPolicy.allowed("http://192.168.1.20:8123/"))
        assertTrue(HaUrlPolicy.allowed("http://10.0.0.5:8123"))
        assertTrue(HaUrlPolicy.allowed("http://172.20.1.2:8123"))
        assertTrue(HaUrlPolicy.allowed("http://homeassistant.local:8123"))
        assertTrue(HaUrlPolicy.allowed("http://ha.tail1234.ts.net:8123"))
        assertTrue(HaUrlPolicy.allowed("http://hass:8123"))
        assertTrue(HaUrlPolicy.allowed("https://myha.duckdns.org"))
        assertTrue(HaUrlPolicy.allowed("https://abc.ui.nabu.casa"))

        assertFalse(HaUrlPolicy.allowed("http://myha.duckdns.org:8123"))
        assertFalse(HaUrlPolicy.allowed("http://85.10.20.30:8123"))
        assertFalse(HaUrlPolicy.allowed("http://100.128.0.1:8123"))
        assertFalse(HaUrlPolicy.allowed("http://172.32.0.1:8123"))
        assertFalse(HaUrlPolicy.allowed("ftp://192.168.1.2"))
        assertFalse(HaUrlPolicy.allowed("192.168.1.2:8123"))
        assertFalse(HaUrlPolicy.allowed(""))
    }
}
