package com.headqlink.unit.companion

import java.net.URI

/**
 * #162: Home Assistant over plain http is fine on the home network or over Tailscale (WireGuard already encrypts
 * it), and that's how most people reach HA without HA Cloud. Out on the open internet the long-lived token would
 * travel in clear text, so there it has to be https.
 */
internal object HaUrlPolicy {

    /** True when [url] may be used: https anywhere, http only to a home-network or Tailscale address. */
    fun allowed(url: String): Boolean {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
        return when (uri.scheme?.lowercase()) {
            "https" -> true
            "http" -> privateHost(host)
            else -> false
        }
    }

    fun privateHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h == "localhost" || h == "homeassistant") return true
        if (!h.contains('.') && !h.contains(':')) return true // single-label LAN name, e.g. "hass"
        if (listOf(".local", ".lan", ".home", ".internal", ".home.arpa", ".ts.net").any { h.endsWith(it) }) return true
        if (h.contains(':')) return h == "::1" || h.startsWith("fd") || h.startsWith("fc") || h.startsWith("fe80")
        val p = h.split('.').map { it.toIntOrNull() ?: return false }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 ||
            p[0] == 127 ||
            (p[0] == 172 && p[1] in 16..31) ||
            (p[0] == 192 && p[1] == 168) ||
            (p[0] == 169 && p[1] == 254) ||
            (p[0] == 100 && p[1] in 64..127) // Tailscale / CGNAT 100.64.0.0/10
    }
}
