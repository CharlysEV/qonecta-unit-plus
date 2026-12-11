package com.headqlink.unit.extended.plus

import org.json.JSONArray
import org.json.JSONObject

/**
 * The Web tab's shortcuts, editable (#149): the built-in ones can be hidden (some are of no use outside Spain) and the
 * driver adds their own (name + address). Stored as plain strings in the Web's preferences; pure and testable here.
 */
object WebFavorites {
    data class Custom(val title: String, val url: String)

    /** Pure: «rai.it», «http://x», « https://y/ » → a full address, or null if it is not one. */
    fun normalizeUrl(raw: String): String? {
        val t = raw.trim()
        if (t.isEmpty() || t.contains(' ')) return null
        val full = if (t.startsWith("http://", true) || t.startsWith("https://", true)) t else "https://$t"
        val host = runCatching { java.net.URI(full).host }.getOrNull() ?: return null
        return if (host.contains('.')) full.trimEnd('/') else null
    }

    /** Pure: the name to show: the one typed, or the address's host without «www.»/«m.». */
    fun titleFor(name: String, url: String): String {
        val n = name.trim()
        if (n.isNotEmpty()) return n.take(40)
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        return host.removePrefix("www.").removePrefix("m.").ifEmpty { url }
    }

    fun parseCustom(json: String?): List<Custom> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val url = normalizeUrl(o.optString("url")) ?: return@mapNotNull null
            Custom(titleFor(o.optString("title"), url), url)
        }
    }.getOrDefault(emptyList())

    fun customToJson(list: List<Custom>): String =
        JSONArray().apply { list.forEach { put(JSONObject().put("title", it.title).put("url", it.url)) } }.toString()

    fun parseHidden(json: String?): Set<String> = runCatching {
        val a = JSONArray(json ?: return emptySet())
        (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet()
    }.getOrDefault(emptySet())

    fun hiddenToJson(set: Set<String>): String = JSONArray().apply { set.sorted().forEach { put(it) } }.toString()

    /** Pure: adds (or renames, if the address is already there) a shortcut. */
    fun add(list: List<Custom>, item: Custom): List<Custom> =
        list.filterNot { it.url.equals(item.url, ignoreCase = true) } + item
}
