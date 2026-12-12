package com.headqlink.unit.extended.plus

import android.net.Uri

/**
 * #109: a page in the browser tab (ABRP, maps…) asks for the car's location. The driver is asked once per site
 * while the app runs; nothing is stored, so after a restart it asks again.
 */
internal object WebLocation {
    private val allowed = mutableSetOf<String>()
    private val refused = mutableSetOf<String>()

    /** «abetterrouteplanner.com» from «https://abetterrouteplanner.com/» (the origin as typed if it has no host). */
    fun siteOf(origin: String): String =
        runCatching { Uri.parse(origin).host }.getOrNull()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: origin

    /** true / false if the driver already answered for this site, null to ask. */
    fun remembered(origin: String): Boolean? {
        val site = siteOf(origin)
        return when (site) {
            in allowed -> true
            in refused -> false
            else -> null
        }
    }

    fun remember(origin: String, ok: Boolean) {
        val site = siteOf(origin)
        if (ok) { allowed += site; refused -= site } else { refused += site; allowed -= site }
    }

    internal fun forgetAllForTest() { allowed.clear(); refused.clear() }
}
