package com.headqlink.unit.extended.plus.tv

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * One address a channel can be played at. IPTV lists carry more than the URL: which player to present as, the page it
 * comes from… In Unit+ all of it travels in a single string with the convention Kodi made common,
 * `url|User-Agent=…&Referer=…`, so a channel is still just a list of strings.
 */
data class TvLink(val url: String, val headers: Map<String, String>, val mime: String? = null)

object TvLinks {
    const val MIME_HLS = "application/x-mpegURL"
    const val MIME_DASH = "application/dash+xml"
    const val MIME_SS = "application/vnd.ms-sstr+xml"

    private val SCHEMES = setOf("http", "https", "rtsp", "rtsps", "rtmp", "rtmps", "rtmpt", "rtmpe", "udp")
    private val FILE_ENDINGS = setOf(
        "ts", "mts", "m2ts", "mp4", "m4v", "mkv", "webm", "mov", "flv", "avi", "mpg", "mpeg", "vob", "3gp", "ogv", "ogm",
        "mp3", "aac", "ac3", "eac3", "m4a", "ogg", "opus", "flac", "wav", "mpd", "f4m", "ism",
    )

    fun scheme(url: String): String = url.substringBefore("://", "").trim().lowercase()

    /** An address the player has a way to open. */
    fun isPlayable(url: String): Boolean = scheme(url) in SCHEMES && url.substringAfter("://").isNotBlank()

    fun parse(raw: String): TvLink {
        val text = raw.trim()
        val bar = text.indexOf('|')
        if (bar <= 0 || text.indexOf('=', bar) < 0) return TvLink(clean(text), emptyMap(), guessMime(text))
        val url = text.substring(0, bar).trim()
        val headers = LinkedHashMap<String, String>()
        for (part in text.substring(bar + 1).split('&', '|')) {
            val key = part.substringBefore('=', "").trim()
            if (key.isEmpty() || !part.contains('=')) continue
            headers[headerName(key)] = decode(part.substringAfter('=').trim())
        }
        return TvLink(clean(url), headers.filterValues { it.isNotEmpty() }, guessMime(url))
    }

    /** The URL with its headers in one string; [parse] reads it back. */
    fun pack(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        val base = url.trim()
        val glue = if (base.indexOf('|') > 0) "&" else "|"
        return base + glue + headers.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")}" }
    }

    /** `udp://@239.0.0.1:1234` is how VLC writes a multicast address; the player wants it without the «@». */
    private fun clean(url: String): String = if (scheme(url) == "udp") url.replaceFirst("://@", "://") else url

    private fun decode(v: String): String = runCatching { URLDecoder.decode(v.replace("+", "%2B"), "UTF-8") }.getOrDefault(v)

    fun headerName(raw: String): String = when (raw.trim().lowercase().removePrefix("http-").removePrefix("!")) {
        "user-agent", "useragent", "user_agent" -> "User-Agent"
        "referrer", "referer" -> "Referer"
        "origin" -> "Origin"
        "cookie", "cookies" -> "Cookie"
        "authorization" -> "Authorization"
        else -> raw.trim().removePrefix("!")
    }

    private fun path(url: String): String =
        (runCatching { URI(url.trim().replace(" ", "%20")).rawPath }.getOrNull() ?: url.substringBefore('?').substringBefore('#'))
            .orEmpty().lowercase()

    /**
     * What kind of stream the address announces. null: it says nothing (or it is a plain file or transport stream), and
     * the player looks at the content itself.
     */
    fun guessMime(url: String): String? {
        val sch = scheme(url)
        if (sch != "http" && sch != "https") return null
        val path = path(url)
        val query = url.substringAfter('?', "").lowercase()
        return when {
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> MIME_HLS
            path.endsWith(".mpd") -> MIME_DASH
            path.endsWith(".ism") || path.endsWith(".ism/manifest") || path.endsWith(".isml") || path.endsWith(".isml/manifest") -> MIME_SS
            path.endsWith(".ism/.m3u8") || path.contains("format=m3u8") -> MIME_HLS
            FILE_ENDINGS.any { path.endsWith(".$it") } -> null
            query.contains(".m3u8") || Regex("(^|&)(type|format|ext|output|extension)=(m3u8|hls)(&|$)").containsMatchIn(query) -> MIME_HLS
            query.contains(".mpd") || Regex("(^|&)(type|format|ext)=(mpd|dash)(&|$)").containsMatchIn(query) -> MIME_DASH
            else -> null
        }
    }

    /**
     * An address that is a channel or a film by itself, not a list of channels. `.m3u8` can be either and is told apart
     * by its content ([TvPlaylist.Reader.isStream]).
     */
    fun isDirectStream(raw: String): Boolean {
        val url = parse(raw).url
        val sch = scheme(url)
        if (sch !in SCHEMES) return false
        if (sch != "http" && sch != "https") return true
        val path = path(url)
        if (path.endsWith("/get.php") || path.endsWith("/player_api.php")) return false
        val mime = guessMime(url)
        return mime == MIME_DASH || mime == MIME_SS || FILE_ENDINGS.any { path.endsWith(".$it") }
    }

    private val FILM_ENDINGS = setOf("mp4", "m4v", "mkv", "avi", "mov", "webm", "wmv", "vob", "ogm", "mpg", "mpeg")

    /** A film or an episode: it has an end, a place to go back to, and nothing live about it. */
    fun isFilm(raw: String): Boolean {
        val path = path(parse(raw).url)
        return FILM_ENDINGS.any { path.endsWith(".$it") }
    }

    /** YouTube and Twitch links have no stream a player can open: they are watched on their own page. null: not one. */
    fun webPage(raw: String): String? {
        val url = raw.trim().substringBefore('|')
        val sch = scheme(url)
        if (sch != "http" && sch != "https") return null
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        return when {
            host == "youtu.be" -> url.substringAfter("youtu.be/", "").substringBefore('?').takeIf { it.isNotBlank() }
                ?.let { "https://m.youtube.com/watch?v=$it" }
            host == "youtube.com" || host == "youtube-nocookie.com" -> url
            host == "twitch.tv" || host == "player.twitch.tv" -> url
            else -> null
        }
    }

    /** A short name for an address, without its user, password or query: what lists and links are called on screen. */
    fun displayName(raw: String): String {
        val url = parse(raw).url
        val u = runCatching { URI(url.replace(" ", "%20")) }.getOrNull()
        val host = u?.host?.removePrefix("www.").orEmpty()
        val file = u?.path?.trimEnd('/')?.substringAfterLast('/').orEmpty().substringBeforeLast('.')
        val generic = setOf("", "get", "player_api", "playlist", "index", "master", "manifest", "live", "stream", "chunklist", "main")
        val secret = u?.path?.contains("/live/") == true || u?.path?.contains("/movie/") == true || u?.path?.contains("/series/") == true
        return when {
            file.lowercase() in generic || secret -> host.ifBlank { "TV" }
            host.isBlank() -> file
            else -> "$file · $host"
        }.take(48)
    }
}
