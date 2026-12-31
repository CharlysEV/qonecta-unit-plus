package com.headqlink.unit.extended.plus.tv

import android.content.Context
import com.headqlink.unit.extended.plus.PlusTvView.TvChannel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * What TV remembers between one time and the next: favourites, what was watched last, the lists and loose links the
 * driver has added, and where each film was left. All of it stays in the app: addresses carry the user's password.
 */
class TvStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("qu-tv", Context.MODE_PRIVATE)
    private val cacheDir = File(context.applicationContext.filesDir, "tv_lists")

    data class SavedList(val name: String, val url: String)

    /** Same name and group: a favourite survives the list being downloaded again with other addresses. */
    fun key(ch: TvChannel): String = ch.name.trim().lowercase() + "|" + ch.category.trim().lowercase()

    // -- favourites

    private var favourites: LinkedHashSet<String>? = null

    fun favourites(): Set<String> = favourites ?: LinkedHashSet(strings("favs")).also { favourites = it }
    fun isFavourite(ch: TvChannel): Boolean = key(ch) in favourites()
    fun toggleFavourite(ch: TvChannel): Boolean {
        favourites()
        val set = favourites!!
        val k = key(ch)
        val on = if (set.remove(k)) false else set.add(k)
        save("favs", set)
        if (on) remember(ch)
        return on
    }

    /** The ones of [all] marked, in the order they were marked. */
    fun favouritesIn(all: List<TvChannel>): List<TvChannel> = pick(favourites().toList(), all)

    // -- recent

    fun recent(): List<String> = strings("recent")
    fun noteWatched(ch: TvChannel) {
        save("recent", (listOf(key(ch)) + recent().filter { it != key(ch) }).take(MAX_RECENT))
        remember(ch)
    }
    fun recentIn(all: List<TvChannel>): List<TvChannel> = pick(recent(), all)

    /** Films and loose links are not in the list of channels: the ones marked or watched are kept whole. */
    private fun remember(ch: TvChannel) {
        val kept = listOf(ch) + remembered().filter { key(it) != key(ch) }
        prefs.edit().putString("kept", JSONArray(kept.take(MAX_KEPT).map { write(it) }).toString()).apply()
    }
    private fun remembered(): List<TvChannel> = channels("kept")

    private fun pick(keys: List<String>, list: List<TvChannel>): List<TvChannel> {
        if (keys.isEmpty()) return emptyList()
        val all = list + links() + remembered()
        val wanted = keys.toHashSet()
        val found = HashMap<String, TvChannel>()
        for (ch in all) key(ch).let { if (it in wanted && it !in found) found[it] = ch }
        return keys.mapNotNull { found[it] }
    }

    /** The last thing watched, whole, to offer it when TV is opened again. */
    var last: TvChannel?
        get() = prefs.getString("last", null)?.let { runCatching { read(JSONArray(it)) }.getOrNull() }
        set(ch) = prefs.edit().putString("last", ch?.let { write(it).toString() }).apply()

    // -- lists

    /** The list to go back to when what was opened was a single link. */
    var previousList: String
        get() = prefs.getString("prev", "").orEmpty()
        set(v) = prefs.edit().putString("prev", v).apply()

    fun lists(): List<SavedList> = objects("lists").map { SavedList(it.optString("n"), it.optString("u")) }.filter { it.url.isNotBlank() }
    fun addList(url: String, name: String) {
        if (lists().any { it.url == url }) return
        saveLists(lists() + SavedList(name, url))
    }
    fun removeList(url: String) {
        saveLists(lists().filter { it.url != url })
        cacheFile(url).delete()
    }
    private fun saveLists(l: List<SavedList>) =
        prefs.edit().putString("lists", JSONArray(l.map { JSONObject().put("n", it.name).put("u", it.url) }).toString()).apply()

    // -- loose links

    fun links(): List<TvChannel> = channels("links")
    private fun channels(k: String): List<TvChannel> = runCatching { JSONArray(prefs.getString(k, "[]")) }.getOrNull()
        ?.let { a -> (0 until a.length()).mapNotNull { i -> runCatching { read(a.getJSONArray(i)) }.getOrNull() } }.orEmpty()
    fun addLink(ch: TvChannel) = saveLinks(listOf(ch) + links().filter { it.urls != ch.urls })
    fun removeLink(ch: TvChannel) = saveLinks(links().filter { it.urls != ch.urls })
    private fun saveLinks(l: List<TvChannel>) = prefs.edit().putString("links", JSONArray(l.take(MAX_LINKS).map { write(it) }).toString()).apply()

    // -- where each film was left

    fun position(ch: TvChannel): Long = positions().optLong(key(ch), 0L)

    /** Near the start or the end there is nothing worth keeping. */
    fun savePosition(ch: TvChannel, atMs: Long, durationMs: Long) {
        val all = positions()
        val k = key(ch)
        all.remove(k)
        if (atMs > 60_000 && durationMs > 0 && atMs < durationMs - maxOf(60_000L, durationMs / 25)) all.put(k, atMs)
        while (all.length() > MAX_POSITIONS) all.remove(all.keys().next())
        prefs.edit().putString("pos", all.toString()).apply()
    }
    private fun positions() = runCatching { JSONObject(prefs.getString("pos", "{}") ?: "{}") }.getOrDefault(JSONObject())

    // -- the lists as they were last time

    class Cached(val channels: List<TvChannel>, val epgUrls: List<String>, val viaApi: Boolean, val ageMs: Long)

    private fun cacheFile(url: String): File {
        val h = java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(cacheDir, h.take(12).joinToString("") { "%02x".format(it) } + ".gz")
    }

    /** One channel per line: a list of twenty thousand opens in a moment, instead of the minute the provider takes. */
    fun saveCache(url: String, channels: List<TvChannel>, epgUrls: List<String>, viaApi: Boolean) {
        runCatching {
            cacheDir.mkdirs()
            val f = cacheFile(url)
            val tmp = File(f.path + ".tmp")
            GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { w ->
                w.write(JSONObject().put("v", 1).put("api", viaApi).put("epg", JSONArray(epgUrls)).toString())
                w.newLine()
                for (ch in channels) {
                    w.write(write(ch).toString())
                    w.newLine()
                }
            }
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
            cacheDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_CACHED)?.forEach { it.delete() }
        }
    }

    fun loadCache(url: String): Cached? = runCatching {
        val f = cacheFile(url)
        if (!f.isFile) return null
        GZIPInputStream(f.inputStream()).bufferedReader().use { r ->
            val head = JSONObject(r.readLine())
            val epg = head.optJSONArray("epg")
            val out = ArrayList<TvChannel>()
            while (true) out.add(read(JSONArray(r.readLine() ?: break)))
            if (out.isEmpty()) null else Cached(
                out,
                epg?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
                head.optBoolean("api"),
                System.currentTimeMillis() - f.lastModified(),
            )
        }
    }.getOrNull()

    private fun write(ch: TvChannel) = JSONArray().put(ch.name).put(ch.category).put(ch.logo).put(ch.epgId).put(if (ch.film) 1 else 0).put(JSONArray(ch.urls))
    private fun read(a: JSONArray): TvChannel {
        val u = a.getJSONArray(5)
        return TvChannel(a.getString(0), a.getString(1), a.getString(2), (0 until u.length()).map { u.getString(it) }, a.getString(3), a.getInt(4) == 1)
    }

    private fun strings(k: String): List<String> = runCatching { JSONArray(prefs.getString(k, "[]")) }.getOrNull()
        ?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    private fun objects(k: String): List<JSONObject> = runCatching { JSONArray(prefs.getString(k, "[]")) }.getOrNull()
        ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
    private fun save(k: String, v: Collection<String>) = prefs.edit().putString(k, JSONArray(v.toList()).toString()).apply()

    companion object {
        const val MAX_RECENT = 24
        const val MAX_LINKS = 60
        const val MAX_KEPT = 120
        const val MAX_POSITIONS = 120
        const val MAX_CACHED = 6
    }
}
