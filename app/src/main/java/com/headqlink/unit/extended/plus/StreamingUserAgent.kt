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

    private val HOSTS = listOf("netflix.com")

    fun forUrl(url: String?): String? {
        val host = runCatching { URI(url ?: return null).host }.getOrNull()?.lowercase() ?: return null
        return if (HOSTS.any { host == it || host.endsWith(".$it") }) FIREFOX_WINDOWS else null
    }
}
