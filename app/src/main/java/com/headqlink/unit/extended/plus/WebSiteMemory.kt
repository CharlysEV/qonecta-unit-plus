package com.headqlink.unit.extended.plus

import org.json.JSONObject

/**
 * Each website remembers the letter size and, in the Firefox APK, the engine it was last used with (#207: YouTube
 * with Firefox and the driver's account, a page full of ads with the car's browser and its blocker, a bigger size
 * where the letters are small). Changing them on a page saves them for that site; sites never changed follow the
 * general choice. Stored as one JSON string in the Web's preferences; pure and testable here.
 */
object WebSiteMemory {
    data class Site(val textZoom: Int? = null, val alt: Boolean? = null)

    /** Pure: the site an address belongs to: «https://m.youtube.com/watch?v=x» → «youtube.com». */
    fun siteOf(url: String?): String? {
        val host = runCatching { java.net.URI(url?.trim() ?: return null).host }.getOrNull()?.lowercase() ?: return null
        if (!host.contains('.')) return null
        return host.removePrefix("www.").removePrefix("m.").removePrefix("mobile.")
    }

    fun parse(json: String?): Map<String, Site> = runCatching {
        val o = JSONObject(json ?: return emptyMap())
        o.keys().asSequence().mapNotNull { k ->
            val e = o.optJSONObject(k) ?: return@mapNotNull null
            val zoom = if (e.has("zoom")) WebTextZoom.valid(e.optInt("zoom", 100)) else null
            val alt = if (e.has("alt")) e.optBoolean("alt") else null
            if (zoom == null && alt == null) null else k to Site(zoom, alt)
        }.toMap()
    }.getOrDefault(emptyMap())

    fun toJson(map: Map<String, Site>): String = JSONObject().apply {
        for ((k, s) in map) {
            put(k, JSONObject().apply {
                s.textZoom?.let { put("zoom", it) }
                s.alt?.let { put("alt", it) }
            })
        }
    }.toString()

    /** Pure: [map] with what was just chosen on [url]'s site (null = leave that part as it was). */
    fun remember(map: Map<String, Site>, url: String?, textZoom: Int? = null, alt: Boolean? = null): Map<String, Site> {
        val site = siteOf(url) ?: return map
        val old = map[site] ?: Site()
        val next = Site(textZoom ?: old.textZoom, alt ?: old.alt)
        // At most this many sites, dropping the oldest (insertion order).
        val out = LinkedHashMap(map)
        out.remove(site)
        out[site] = next
        while (out.size > MAX_SITES) out.remove(out.keys.first())
        return out
    }

    /** Pure: what to use on [url]: the site's own choice, or the general one. */
    fun resolve(map: Map<String, Site>, url: String?, generalZoom: Int, generalAlt: Boolean): Pair<Int, Boolean> {
        val s = siteOf(url)?.let { map[it] }
        return (s?.textZoom ?: generalZoom) to (s?.alt ?: generalAlt)
    }

    const val MAX_SITES = 60
}
