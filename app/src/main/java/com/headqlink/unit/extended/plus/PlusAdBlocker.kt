package com.headqlink.unit.extended.plus

import java.net.URI

/**
 * Bloqueador ligero y puro de dominios de anuncios y rastreadores para el navegador Web de **Qonecta Unit+**.
 */
object PlusAdBlocker {

    private val BLOCKED_SUFFIXES: Set<String> = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "amazon-adsystem.com",
        "scorecardresearch.com",
        "quantserve.com",
        "moatads.com",
        "hotjar.com",
        "mixpanel.com",
        "ads-twitter.com",
        "facebook.net",
        "adform.net",
        "smartadserver.com",
        "teads.tv",
    )

    fun isBlockedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = try {
            URI(url).host?.lowercase()?.trimEnd('.') ?: return false
        } catch (_: Exception) {
            return false
        }
        return isBlockedHost(host)
    }

    fun isBlockedHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty()) return false
        if (h in BLOCKED_SUFFIXES) return true
        for (suffix in BLOCKED_SUFFIXES) {
            if (h.endsWith(".$suffix")) return true
        }
        return false
    }

    /** Convierte lo escrito por el usuario en URL navegable o búsqueda de Google. */
    fun resolveInputToUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return "https://www.google.com"
        if (s.startsWith("http://") || s.startsWith("https://")) return s
        if (!s.contains(' ') && s.contains('.')) return "https://$s"
        return "https://www.google.com/search?q=${java.net.URLEncoder.encode(s, "UTF-8")}"
    }
}
