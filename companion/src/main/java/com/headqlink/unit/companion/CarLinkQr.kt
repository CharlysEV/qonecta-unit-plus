package com.headqlink.unit.companion

import java.net.URI

/**
 * The «Vincular este coche» QR of Qonecta Unit (car ↔ qonecta.app account) is not the bridge pairing QR.
 * Companion's scanner used to reject it as «not from Qonecta Unit»; now it opens the link page instead.
 */
object CarLinkQr {
    private val CODE = Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$")

    /** The https://qonecta.app address to open, or null when [text] is not a car-link QR. */
    fun linkUrl(text: String): String? = runCatching {
        val uri = URI(text.trim())
        val host = uri.host?.lowercase() ?: return null
        if (uri.scheme?.lowercase() != "https" || (host != "qonecta.app" && host != "www.qonecta.app")) return null
        val code = uri.rawQuery.orEmpty().split('&')
            .firstOrNull { it.startsWith("link=") }
            ?.removePrefix("link=")
            ?.let { java.net.URLDecoder.decode(it, "UTF-8").uppercase() }
            ?: return null
        if (!CODE.matches(code)) return null
        "https://qonecta.app/cuenta?link=$code"
    }.getOrNull()
}
