package com.headqlink.unit.extended.plus.tv

import com.headqlink.unit.extended.plus.PlusTvView.TvChannel
import java.net.URI

/**
 * Reads the channel lists people really have, line by line and without loading them whole:
 * - M3U / M3U8 with the usual attributes, and with what IPTV lists add to say how each channel must be asked for
 *   (`#EXTVLCOPT`, `#KODIPROP`, `#EXTHTTP`, `url|User-Agent=…`), `#EXTGRP`, relative addresses and the guide of the header.
 * - PLS and XSPF.
 * - It also notices when the address was not a list at all but a channel (an HLS manifest, or video).
 */
object TvPlaylist {
    const val DEFAULT_NAME = "Canal"
    const val DEFAULT_GROUP = "TV"

    /** More links than this for one channel are more waiting than help when it is down. */
    private const val MAX_LINKS = 8

    class Reader(private val baseUrl: String?, private val max: Int) {
        private val channels = ArrayList<TvChannel>()
        /** name + group → place in [channels]: a channel repeated in the list is one channel with spare links. */
        private val places = HashMap<String, Int>()
        val epgUrls = ArrayList<String>()
        var truncated = false
            private set
        /** The address is a stream, not a list. */
        var isStream = false
            private set

        private var name = ""
        private var logo = ""
        private var group = ""
        private var stickyGroup = ""
        private var epgId = ""
        private val headers = LinkedHashMap<String, String>()
        private var pls = false
        private val plsFiles = java.util.TreeMap<Int, String>()
        private val plsTitles = HashMap<Int, String>()
        private var started = false

        /** false: no more lines are needed. */
        fun line(raw: String): Boolean {
            val line = raw.trimStart('\uFEFF').trim()
            if (line.isEmpty()) return true
            if (!started) {
                started = true
                if (looksBinary(raw)) {
                    isStream = true
                    return false
                }
                pls = line.equals("[playlist]", ignoreCase = true)
            }
            if (pls) return plsLine(line)
            if (line.startsWith("#")) return tag(line)
            val url = resolve(line) ?: return true
            return add(url)
        }

        private fun tag(line: String): Boolean {
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    logo = attr(line, "tvg-logo").ifEmpty { attr(line, "logo") }
                    group = attr(line, "group-title")
                    epgId = attr(line, "tvg-id")
                    name = title(line).ifEmpty { attr(line, "tvg-name") }
                    attr(line, "user-agent").ifEmpty { attr(line, "http-user-agent") }.takeIf { it.isNotEmpty() }?.let { headers["User-Agent"] = it }
                    attr(line, "http-referrer").takeIf { it.isNotEmpty() }?.let { headers["Referer"] = it }
                }
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val guide = attr(line, "x-tvg-url").ifEmpty { attr(line, "url-tvg") }.ifEmpty { attr(line, "tvg-url") }
                    guide.split(',').map { it.trim() }.filterTo(epgUrls) { it.startsWith("http", ignoreCase = true) }
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> stickyGroup = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> option(line.substringAfter(':'))
                line.startsWith("#KODIPROP:", ignoreCase = true) -> kodi(line.substringAfter(':'))
                line.startsWith("#EXTHTTP:", ignoreCase = true) -> json(line.substringAfter(':'))
                line.startsWith("#EXT-X-TARGETDURATION", ignoreCase = true) || line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) ||
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true) -> {
                    isStream = channels.isEmpty()
                    return !isStream
                }
            }
            return true
        }

        private fun option(text: String) {
            val key = text.substringBefore('=').trim().lowercase()
            val value = text.substringAfter('=', "").trim().trim('"')
            if (value.isEmpty()) return
            if (key == "http-user-agent" || key == "http-referrer" || key == "http-referer" || key == "http-origin" || key == "http-cookie") {
                headers[TvLinks.headerName(key)] = value
            }
        }

        private fun kodi(text: String) {
            val key = text.substringBefore('=').trim().lowercase()
            if (!key.endsWith("stream_headers") && !key.endsWith("manifest_headers")) return
            headers.putAll(TvLinks.parse("http://h/|" + text.substringAfter('=', "")).headers)
        }

        private fun json(text: String) {
            val o = runCatching { org.json.JSONObject(text.trim()) }.getOrNull() ?: return
            for (k in o.keys()) headers[TvLinks.headerName(k)] = o.optString(k)
        }

        private fun plsLine(line: String): Boolean {
            val key = line.substringBefore('=').trim().lowercase()
            val value = line.substringAfter('=', "").trim()
            when {
                key.startsWith("file") -> key.drop(4).toIntOrNull()?.let { plsFiles[it] = value }
                key.startsWith("title") -> key.drop(5).toIntOrNull()?.let { plsTitles[it] = value }
            }
            return true
        }

        private fun resolve(line: String): String? {
            if (TvLinks.scheme(line).isNotEmpty()) return line.takeIf { TvLinks.isPlayable(it) }
            // A line with no scheme is a channel only right after its #EXTINF, and only if the list came from the web.
            if (name.isEmpty() || baseUrl == null || !baseUrl.startsWith("http", ignoreCase = true)) return null
            return runCatching { URI(baseUrl).resolve(line).toString() }.getOrNull()?.takeIf { TvLinks.isPlayable(it) }
        }

        private fun add(url: String): Boolean {
            val web = TvLinks.webPage(url)
            val link = if (web != null) "web:$web" else TvLinks.pack(url, headers)
            val named = name.isNotEmpty()
            val ch = TvChannel(
                name = name.ifEmpty { DEFAULT_NAME },
                category = group.ifEmpty { stickyGroup }.ifEmpty { DEFAULT_GROUP },
                logo = logo,
                urls = listOf(link),
                epgId = epgId,
                film = web == null && TvLinks.isFilm(url),
            )
            name = ""
            logo = ""
            group = ""
            epgId = ""
            headers.clear()
            val key = ch.name + "\n" + ch.category
            val at = if (named) places[key] else null
            if (at != null) {
                val had = channels[at]
                if (link !in had.urls && had.urls.size < MAX_LINKS) channels[at] = had.copy(urls = had.urls + link)
                return true
            }
            if (channels.size >= max) {
                truncated = true
                return false
            }
            if (named) places[key] = channels.size
            channels.add(ch)
            return true
        }

        fun channels(): List<TvChannel> {
            if (pls && channels.isEmpty()) {
                for ((n, url) in plsFiles) {
                    if (!TvLinks.isPlayable(url)) continue
                    name = plsTitles[n].orEmpty().ifEmpty { TvLinks.displayName(url) }
                    if (!add(url)) break
                }
            }
            return channels
        }
    }

    /** Control characters in the first line: video, not text. */
    private fun looksBinary(line: String): Boolean {
        val head = line.take(400)
        return head.count { (it.code < 32 && it != '\t' && it != '\r') || it == '\uFFFD' } > 3
    }

    /** `key="value"`, `key='value'` or `key=value`, whatever the case of the key. */
    fun attr(line: String, key: String): String {
        var from = 0
        while (true) {
            val at = line.indexOf("$key=", from, ignoreCase = true)
            if (at < 0) return ""
            from = at + key.length + 1
            // «logo=» must not match inside «tvg-logo=».
            if (at > 0 && (line[at - 1].isLetterOrDigit() || line[at - 1] == '-')) continue
            if (from >= line.length) return ""
            val q = line[from]
            if (q == '"' || q == '\'') {
                val end = line.indexOf(q, from + 1)
                return if (end < 0) "" else line.substring(from + 1, end).trim()
            }
            return line.substring(from).takeWhile { !it.isWhitespace() && it != ',' }
        }
    }

    /** The name after the attributes. Names have commas and attributes too, so the comma that counts is the first one outside quotes. */
    fun title(line: String): String {
        var quote = ' '
        for (i in line.indices) {
            val c = line[i]
            if (quote != ' ') {
                if (c == quote) quote = ' '
            } else if (c == '"' || (c == '\'' && line[i - 1] == '=')) {
                quote = c
            } else if (c == ',') {
                return line.substring(i + 1).trim()
            }
        }
        return line.substringAfterLast(',', "").trim() // a quote left open
    }

    fun parse(text: String, max: Int, baseUrl: String? = null): List<TvChannel> {
        if (isXspf(text)) return parseXspf(text, max)
        val r = Reader(baseUrl, max)
        for (l in text.lineSequence()) if (!r.line(l)) break
        return r.channels()
    }

    fun isXspf(text: String): Boolean = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("<") && text.contains("xspf", ignoreCase = true)

    fun parseXspf(text: String, max: Int): List<TvChannel> {
        val out = ArrayList<TvChannel>()
        runCatching {
            val p = org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser()
            p.setInput(text.trimStart('\uFEFF').reader())
            var title = ""
            var image = ""
            val links = ArrayList<String>()
            var inTrack = false
            while (p.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT && out.size < max) {
                if (p.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) {
                    when (p.name.substringAfter(':')) {
                        "track" -> { inTrack = true; title = ""; image = ""; links.clear() }
                        "title" -> if (inTrack) title = p.nextText().trim()
                        "image" -> if (inTrack) image = p.nextText().trim()
                        "location" -> if (inTrack) p.nextText().trim().let { if (TvLinks.isPlayable(it)) links.add(it) }
                    }
                } else if (p.eventType == org.xmlpull.v1.XmlPullParser.END_TAG && p.name.substringAfter(':') == "track") {
                    inTrack = false
                    if (links.isNotEmpty()) out.add(TvChannel(title.ifEmpty { TvLinks.displayName(links[0]) }, DEFAULT_GROUP, image, links.toList()))
                }
            }
        }
        return out
    }
}
