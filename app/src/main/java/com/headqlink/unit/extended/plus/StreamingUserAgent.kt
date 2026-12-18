package com.headqlink.unit.extended.plus

import java.net.URI

/**
 * Sites that refuse Firefox for Android ("update your browser") but play in Firefox for Windows.
 * Used by the Firefox-engine build of the browser tab: on these pages it presents itself as Firefox for
 * Windows; everywhere else it keeps its own identity (null = no override).
 */
object StreamingUserAgent {
    /** Same engine version as the GeckoView the app ships (150). */
    const val FIREFOX_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:150.0) Gecko/20100101 Firefox/150.0"

    private val HOSTS = listOf("netflix.com", "primevideo.com")

    fun forUrl(url: String?): String? {
        if (isPrimeVideo(url)) return FIREFOX_WINDOWS
        val host = hostOf(url) ?: return null
        return if (HOSTS.any { host == it || host.endsWith(".$it") }) FIREFOX_WINDOWS else null
    }

    /**
     * Pages the normal browser must open as a computer browser even with the 🖥 button off: Prime Video (#144) and
     * Netflix (#201 — with a phone's identity it refuses to play, M7701-1003; as a computer it signs in and plays).
     */
    fun wantsDesktop(url: String?): Boolean = isPrimeVideo(url) || isNetflix(url)

    fun isNetflix(url: String?): Boolean {
        val host = hostOf(url) ?: return false
        return host == "netflix.com" || host.endsWith(".netflix.com")
    }

    /**
     * Prime Video (#144): with a phone browser's identity, opening a film sends you to «get the app» and the browser is
     * left on a blank page. As a computer browser the site keeps playing in the page. primevideo.com, and the
     * Prime Video part of the Amazon shops (amazon.es/gp/video/…).
     */
    fun isPrimeVideo(url: String?): Boolean {
        val uri = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "primevideo.com" || host.endsWith(".primevideo.com")) return true
        val amazon = Regex("""^(?:www\.)?amazon\.[a-z.]{2,6}$""").matches(host)
        val path = uri.rawPath.orEmpty()
        return amazon && (path.startsWith("/gp/video") || path.contains("/Amazon-Video", ignoreCase = true))
    }

    /**
     * Links that try to open an app («intent://…», «aiv://…», «market://…»): the car's browser can't follow them and
     * used to end on a blank page. Returns the web page the link offers instead (browser_fallback_url), or null.
     */
    fun appLinkFallback(url: String?): String? {
        val u = url ?: return null
        if (!u.startsWith("intent:", ignoreCase = true)) return null
        val raw = Regex("""[;#]S\.browser_fallback_url=([^;]+)""").find(u)?.groupValues?.get(1) ?: return null
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
        return decoded.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
    }

    /** True for addresses the browser itself can open (anything else is a link to an app). */
    fun isWebScheme(url: String?): Boolean {
        val scheme = url?.substringBefore(':', "")?.lowercase() ?: return false
        return scheme in setOf("http", "https", "about", "data", "blob", "javascript", "file")
    }

    private fun hostOf(url: String?): String? = runCatching { URI(url ?: return null).host }.getOrNull()?.lowercase()
}
