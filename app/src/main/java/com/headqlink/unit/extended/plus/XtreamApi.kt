package com.headqlink.unit.extended.plus

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

/**
 * IPTV providers of the «Xtream Codes» kind: many block the M3U list (get.php answers 403) but still let players in
 * through their JSON API (player_api.php). When the list fails, Unit+ asks the API for the account, the categories
 * and the live channels, and plays each channel at server/live/user/password/id.m3u8 (or .ts).
 *
 * Never log a URL from here: they carry the user's password.
 */
object XtreamApi {
    /** Many providers only answer to players they know: lists and channels from a user's own list go as VLC. */
    const val PLAYER_UA = "VLC/3.0.20 LibVLC/3.0.20"
    const val CONNECT_TIMEOUT_MS = 20_000

    /** Panels build big lists on request: tens of seconds before the first byte is normal. */
    const val READ_TIMEOUT_MS = 60_000
    private const val MAX_REDIRECTS = 6
    private const val MAX_SMALL_BYTES = 4 * 1024 * 1024

    data class Account(val base: String, val user: String, val pass: String) {
        fun api(action: String? = null): String =
            "$base/player_api.php?username=${enc(user)}&password=${enc(pass)}" + (if (action != null) "&action=$action" else "")

        fun liveUrl(streamId: String, ext: String): String = "$base/live/${seg(user)}/${seg(pass)}/$streamId.$ext"

        /** [kind]: «movie» or «series»; the id of a series here is the one of the episode. */
        fun fileUrl(kind: String, id: String, ext: String): String = "$base/$kind/${seg(user)}/${seg(pass)}/$id.$ext"
    }

    /** Pure: a get.php or player_api.php URL with username and password, as an account; anything else, null. */
    fun parse(url: String): Account? {
        val u = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = u.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val authority = u.rawAuthority?.takeIf { it.isNotBlank() } ?: return null
        val path = u.rawPath ?: ""
        val lower = path.lowercase()
        val dir = when {
            lower.endsWith("/get.php") -> path.dropLast("get.php".length)
            lower.endsWith("/player_api.php") -> path.dropLast("player_api.php".length)
            else -> return null
        }.trimEnd('/')
        val q = parseQuery(u.rawQuery ?: return null)
        val user = q["username"]?.takeIf { it.isNotEmpty() } ?: return null
        val pass = q["password"] ?: return null
        return Account("$scheme://$authority$dir", user, pass)
    }

    private fun parseQuery(raw: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (p in raw.split('&')) {
            if (p.isEmpty()) continue
            val k = p.substringBefore('=')
            val v = if (p.contains('=')) p.substringAfter('=') else ""
            val key = runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k).lowercase()
            if (key !in out) out[key] = runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
        }
        return out
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** A path segment: like [enc] but spaces as %20, never «+». */
    private fun seg(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    data class Status(val ok: Boolean, val detail: String?)

    /**
     * Pure: what player_api.php says about the account. OK only with auth = 1 and status Active (or none);
     * otherwise the server's own words («Expired», «Banned», «auth 0»…), so the user sees whether it is the account.
     */
    fun parseStatus(json: String): Status {
        val o = runCatching { org.json.JSONObject(json.trim()) }.getOrNull() ?: return Status(false, null)
        val ui = o.optJSONObject("user_info") ?: return Status(false, null)
        val auth = ui.opt("auth")?.toString()?.trim().orEmpty()
        val status = ui.optString("status", "").trim()
        val ok = auth == "1" && (status.isEmpty() || status.equals("Active", ignoreCase = true))
        if (ok) return Status(true, null)
        val detail = when {
            status.isNotEmpty() && !status.equals("Active", ignoreCase = true) -> status.take(40)
            else -> "auth $auth".trim()
        }
        return Status(false, detail)
    }

    /** Pure: category_id → category_name from get_live_categories. */
    fun parseCategories(json: String): Map<String, String> {
        val arr = runCatching { org.json.JSONArray(json.trim()) }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.opt("category_id")?.toString()?.trim().orEmpty()
            val name = o.optString("category_name", "").trim()
            if (id.isNotEmpty() && name.isNotEmpty()) out[id] = name
        }
        return out
    }

    /**
     * get_live_streams, read as it arrives (lists with thousands of channels): each one with its .m3u8 link and the
     * .ts one after it, for servers that do not give HLS. Stops at [max] channels; the Boolean says it was cut.
     */
    fun readLiveStreams(
        reader: Reader,
        account: Account,
        categories: Map<String, String>,
        max: Int,
    ): Pair<List<PlusTvView.TvChannel>, Boolean> {
        val out = ArrayList<PlusTvView.TvChannel>()
        var truncated = false
        android.util.JsonReader(reader).use { jr ->
            jr.isLenient = true
            if (jr.peek() != android.util.JsonToken.BEGIN_ARRAY) return out to false
            jr.beginArray()
            while (jr.hasNext()) {
                if (out.size >= max) {
                    truncated = true
                    break
                }
                if (jr.peek() != android.util.JsonToken.BEGIN_OBJECT) {
                    jr.skipValue()
                    continue
                }
                var name = ""
                var id = ""
                var icon = ""
                var cat = ""
                var type = ""
                jr.beginObject()
                while (jr.hasNext()) {
                    val key = jr.nextName()
                    if (jr.peek() == android.util.JsonToken.NULL) {
                        jr.nextNull()
                        continue
                    }
                    when (key) {
                        "name" -> name = scalar(jr)
                        "stream_id" -> id = scalar(jr)
                        "stream_icon" -> icon = scalar(jr)
                        "category_id" -> cat = scalar(jr)
                        "stream_type" -> type = scalar(jr)
                        else -> jr.skipValue()
                    }
                }
                jr.endObject()
                val sid = id.trim()
                if (sid.isEmpty() || !sid.all { it.isLetterOrDigit() || it == '-' || it == '_' }) continue
                if (type.isNotBlank() && !type.equals("live", ignoreCase = true) && !type.equals("created_live", ignoreCase = true)) continue
                out.add(
                    PlusTvView.TvChannel(
                        name = name.trim().ifEmpty { "Canal $sid" },
                        category = categories[cat.trim()] ?: "TV",
                        logo = icon.trim(),
                        urls = listOf(account.liveUrl(sid, "m3u8"), account.liveUrl(sid, "ts")),
                    ),
                )
            }
        }
        return out to truncated
    }

    private fun scalar(jr: android.util.JsonReader): String = when (jr.peek()) {
        android.util.JsonToken.STRING, android.util.JsonToken.NUMBER -> jr.nextString()
        android.util.JsonToken.BOOLEAN -> jr.nextBoolean().toString()
        else -> {
            jr.skipValue()
            ""
        }
    }

    /**
     * Why a call failed, without the URL: «HTTP 403», «SocketTimeoutException»… [account] = the server answered and
     * refused the account itself («Expired», «Banned», «auth 0»).
     */
    class Failure(val reason: String, val account: Boolean = false) : Exception(reason)

    /**
     * Opens [url] as a player would (VLC identity, long waits) and follows redirects by hand, also from http to https,
     * which HttpURLConnection does not do on its own. Throws [Failure] with the HTTP code when it is not 2xx.
     */
    fun open(url: String, readTimeoutMs: Int = READ_TIMEOUT_MS): Pair<HttpURLConnection, InputStream> {
        var current = url
        for (hop in 0..MAX_REDIRECTS) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", PLAYER_UA)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "gzip")
            }
            val code = try {
                conn.responseCode
            } catch (e: Throwable) {
                conn.disconnect()
                throw Failure(e::class.java.simpleName)
            }
            if (code in 300..399) {
                val to = conn.getHeaderField("Location")
                conn.disconnect()
                if (to.isNullOrBlank()) throw Failure("HTTP $code")
                current = URL(URL(current), to).toString()
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw Failure("HTTP $code")
            }
            val raw = conn.inputStream
            val stream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
            return conn to stream
        }
        throw Failure("HTTP 3xx")
    }

    private fun fetchSmall(url: String): String {
        val (conn, stream) = open(url)
        try {
            val sb = StringBuilder()
            val buf = CharArray(8192)
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { r ->
                while (sb.length < MAX_SMALL_BYTES) {
                    val n = r.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                }
            }
            return sb.toString()
        } catch (e: Failure) {
            throw e
        } catch (e: Throwable) {
            throw Failure(e::class.java.simpleName)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * The whole live list through the API: account first (a closed account says why), then categories and channels.
     * Throws [Failure] with the reason to show.
     */
    fun loadLive(account: Account, max: Int): Pair<List<PlusTvView.TvChannel>, Boolean> {
        val status = parseStatus(fetchSmall(account.api()))
        if (!status.ok) throw Failure(status.detail ?: "auth", account = true)
        val categories = runCatching { parseCategories(fetchSmall(account.api("get_live_categories"))) }.getOrDefault(emptyMap())
        val (conn, stream) = open(account.api("get_live_streams"))
        try {
            return readLiveStreams(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32_768), account, categories, max)
        } catch (e: Failure) {
            throw e
        } catch (e: Throwable) {
            throw Failure(e::class.java.simpleName)
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------ films, series and guide

    data class Category(val id: String, val name: String)

    /** Pure: get_vod_categories / get_series_categories in the provider's own order. */
    fun parseCategoryList(json: String): List<Category> {
        val arr = runCatching { org.json.JSONArray(json.trim()) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.opt("category_id")?.toString()?.trim().orEmpty()
            val name = o.optString("category_name", "").trim()
            if (id.isEmpty() || name.isEmpty()) null else Category(id, name)
        }
    }

    /** Address of a series in the list: opening it asks for its episodes. */
    const val SERIES_PREFIX = "xseries:"

    private fun validId(s: String) = s.isNotEmpty() && s.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    private fun extension(s: String) = s.trim().trim('.').lowercase().takeIf { it.isNotEmpty() && it.length <= 5 && it.all(Char::isLetterOrDigit) } ?: "mp4"

    /** Pure: get_vod_streams (films) or get_series, one category at a time. */
    fun readCatalogue(reader: Reader, account: Account, series: Boolean, group: String, max: Int): List<PlusTvView.TvChannel> {
        val out = ArrayList<PlusTvView.TvChannel>()
        android.util.JsonReader(reader).use { jr ->
            jr.isLenient = true
            if (jr.peek() != android.util.JsonToken.BEGIN_ARRAY) return out
            jr.beginArray()
            while (jr.hasNext() && out.size < max) {
                if (jr.peek() != android.util.JsonToken.BEGIN_OBJECT) {
                    jr.skipValue()
                    continue
                }
                var name = ""
                var id = ""
                var icon = ""
                var ext = ""
                jr.beginObject()
                while (jr.hasNext()) {
                    val key = jr.nextName()
                    when (key) {
                        "name" -> name = scalar(jr)
                        "stream_id", "series_id" -> id = scalar(jr)
                        "stream_icon", "cover" -> icon = scalar(jr)
                        "container_extension" -> ext = scalar(jr)
                        else -> jr.skipValue()
                    }
                }
                jr.endObject()
                val sid = id.trim()
                if (!validId(sid)) continue
                val url = if (series) SERIES_PREFIX + sid else account.fileUrl("movie", sid, extension(ext))
                out.add(PlusTvView.TvChannel(name.trim().ifEmpty { sid }, group, icon.trim(), listOf(url), film = true))
            }
        }
        return out
    }

    /** Pure: get_series_info → its episodes in order, named «Series · 1x03 — title». */
    fun parseEpisodes(json: String, account: Account, series: PlusTvView.TvChannel): List<PlusTvView.TvChannel> {
        val root = runCatching { org.json.JSONObject(json.trim()) }.getOrNull() ?: return emptyList()
        // By season («episodes": {"1": [...]}) or, in some panels, a plain list of lists.
        val seasons = ArrayList<Pair<Int, org.json.JSONArray>>()
        root.optJSONObject("episodes")?.let { o -> for (k in o.keys()) o.optJSONArray(k)?.let { seasons.add((k.toIntOrNull() ?: 0) to it) } }
        root.optJSONArray("episodes")?.let { a -> for (i in 0 until a.length()) a.optJSONArray(i)?.let { seasons.add((i + 1) to it) } }
        val out = ArrayList<PlusTvView.TvChannel>()
        for ((season, list) in seasons.sortedBy { it.first }) {
            for (i in 0 until list.length()) {
                val e = list.optJSONObject(i) ?: continue
                val id = e.opt("id")?.toString()?.trim().orEmpty()
                if (!validId(id)) continue
                val number = e.opt("episode_num")?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != "null" } ?: (i + 1).toString()
                val title = e.optString("title", "").trim().removePrefix(series.name).trim(' ', '-', '·', ':')
                val image = e.optJSONObject("info")?.optString("movie_image", "").orEmpty()
                out.add(
                    PlusTvView.TvChannel(
                        name = "${series.name} · ${season}x${number.padStart(2, '0')}" + (if (title.isEmpty()) "" else " — $title"),
                        category = series.name,
                        logo = image.ifBlank { series.logo },
                        urls = listOf(account.fileUrl("series", id, extension(e.optString("container_extension", "")))),
                        film = true,
                    ),
                )
            }
        }
        return out
    }

    fun loadCategories(account: Account, series: Boolean): List<Category> =
        parseCategoryList(fetchSmall(account.api(if (series) "get_series_categories" else "get_vod_categories")))

    fun loadCatalogue(account: Account, series: Boolean, category: Category, max: Int): List<PlusTvView.TvChannel> {
        val (conn, stream) = open(account.api(if (series) "get_series" else "get_vod_streams") + "&category_id=" + enc(category.id))
        try {
            return readCatalogue(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32_768), account, series, category.name, max)
        } catch (e: Failure) {
            throw e
        } catch (e: Throwable) {
            throw Failure(e::class.java.simpleName)
        } finally {
            conn.disconnect()
        }
    }

    fun loadEpisodes(account: Account, series: PlusTvView.TvChannel): List<PlusTvView.TvChannel> {
        val id = series.urls.firstOrNull()?.removePrefix(SERIES_PREFIX).orEmpty()
        return parseEpisodes(fetchSmall(account.api("get_series_info") + "&series_id=" + enc(id)), account, series)
    }

    /** The live channel's number inside one of our addresses (…/live/user/pass/123.ts), to ask for its guide. */
    fun liveId(url: String): String? = url.substringBefore('|').substringAfterLast('/').substringBeforeLast('.').takeIf { validId(it) && "/live/" in url }

    /** Pure: get_short_epg. Titles come in Base64. */
    fun parseShortEpg(json: String): List<PlusEpgEngine.Prog> {
        val arr = runCatching { org.json.JSONObject(json.trim()).optJSONArray("epg_listings") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val start = o.optString("start_timestamp").toLongOrNull()?.times(1000) ?: return@mapNotNull null
            val stop = o.optString("stop_timestamp").toLongOrNull()?.times(1000) ?: return@mapNotNull null
            val raw = o.optString("title", "").trim()
            val title = runCatching { String(android.util.Base64.decode(raw, android.util.Base64.DEFAULT), Charsets.UTF_8) }.getOrDefault(raw).trim()
            if (title.isEmpty() || stop <= start) null else PlusEpgEngine.Prog(start, stop, title)
        }.sortedBy { it.startMs }
    }

    fun loadShortEpg(account: Account, liveId: String): List<PlusEpgEngine.Prog> =
        parseShortEpg(fetchSmall(account.api("get_short_epg") + "&stream_id=" + enc(liveId) + "&limit=6"))
}
