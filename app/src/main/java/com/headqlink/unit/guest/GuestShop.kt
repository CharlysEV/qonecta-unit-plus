package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.URL

/**
 * The shop of «Mis apps»: the apps tried in it. The free ones (open licence) come straight from F-Droid, checked
 * against the SHA-256 of the file that was tried; the others are only named here, since they are not ours to hand
 * out: the driver brings them from the USB stick or through Aurora Store.
 */
internal object GuestShop {
    const val AURORA = "com.aurora.store"

    class Item(
        val pkg: String, val name: String, val cat: String, val about: String,
        val version: String, val code: Long, val size: Long, val sha256: String, val url: String,
        val license: String, val source: String, val icon: String = "",
    ) { val free: Boolean get() = url.isNotEmpty() }

    enum class State { GET, UPDATE, OPEN, BRING }

    /** Shelves, in the order they are shown. */
    val SHELVES = linkedMapOf(
        "mapas" to R.string.qg_c_maps, "musica" to R.string.qg_c_music, "video" to R.string.qg_c_video, "web" to R.string.qg_c_web,
        "util" to R.string.qg_c_tools, "juegos" to R.string.qg_c_games, "tiendas" to R.string.qg_c_shops,
    )

    private const val LIST_URL = "${com.headqlink.unit.update.UnitUpdateClient.BASE_URL}/api/tienda"
    private const val REPO = "https://f-droid.org/repo/"
    private const val MAX_LIST = 512 * 1024

    @Volatile private var items: List<Item>? = null

    private fun kept(ctx: Context) = File(ctx.filesDir, "tienda.json")
    private fun shipped(ctx: Context) = ctx.assets.open("tienda/tienda.json").bufferedReader().use { it.readText() }

    /** The newest list at hand: the last one read from qonecta.app, or the one that came with Unit+. */
    fun items(ctx: Context): List<Item> = items ?: run {
        val ours = shipped(ctx)
        val last = runCatching { kept(ctx).takeIf { it.isFile }?.readText()?.takeIf { rev(it) > rev(ours) && parse(it).isNotEmpty() } }.getOrNull()
        parse(last ?: ours).also { items = it }
    }

    fun rev(json: String): Long = runCatching { JSONObject(json).optLong("rev") }.getOrDefault(0)

    /** Reads the list of qonecta.app; true when it brought something new. Off the main thread. */
    fun refresh(ctx: Context): Boolean {
        val connection = (URL(LIST_URL).openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12_000; readTimeout = 20_000 }
        val text = try {
            if (connection.responseCode != 200) return false
            val bytes = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    bytes.write(buffer, 0, n)
                    if (bytes.size() > MAX_LIST) return false
                }
            }
            bytes.toString("UTF-8")
        } finally {
            connection.disconnect()
        }
        val old = kept(ctx).takeIf { it.isFile }?.readText()
        if (text == old || rev(text) < maxOf(rev(shipped(ctx)), old?.let(::rev) ?: 0)) return false
        val fresh = parse(text)
        if (fresh.none { it.free }) return false
        val tmp = File(ctx.filesDir, "tienda.json.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(kept(ctx))) return false
        items = fresh
        return true
    }

    /** The icon that came with Unit+, or the one of an app added later, kept from F-Droid. Null: not here yet. */
    fun icon(ctx: Context, item: Item): android.graphics.Bitmap? =
        runCatching { ctx.assets.open("tienda/${item.pkg}.webp").use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()
            ?: iconFile(ctx, item).takeIf { it.isFile }?.let { android.graphics.BitmapFactory.decodeFile(it.path) }

    private fun iconFile(ctx: Context, item: Item) = File(File(ctx.cacheDir, "tienda"), "${item.pkg}.img")

    /** Brings the icons that are missing; true when there was any. Off the main thread. */
    fun fetchIcons(ctx: Context): Boolean = items(ctx).filter { it.icon.startsWith(REPO) && icon(ctx, it) == null }.count { item ->
        runCatching {
            val to = iconFile(ctx, item).apply { parentFile?.mkdirs() }
            val connection = (URL(item.icon).openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 12_000; readTimeout = 20_000 }
            try {
                if (connection.responseCode != 200 || connection.contentLengthLong > 2_000_000) error("icon ${connection.responseCode}")
                connection.inputStream.use { input -> to.outputStream().use { input.copyTo(it) } }
            } finally {
                connection.disconnect()
            }
        }.isSuccess
    } > 0

    /** What the list may say: free apps only from F-Droid and with their checksum, whoever wrote it. */
    private fun valid(item: Item): Boolean = GuestStore.safeName(item.pkg) && item.cat in SHELVES && item.name.isNotBlank() &&
        (!item.free || (item.url.startsWith(REPO) && item.sha256.matches(Regex("[0-9a-f]{64}")) && item.size in 1..1_000_000_000))

    fun parse(json: String): List<Item> {
        val root = JSONObject(json)
        return listOf("abiertas", "otras").flatMap { key ->
            val list = root.getJSONArray(key)
            (0 until list.length()).map { i ->
                val o = list.getJSONObject(i)
                Item(o.getString("pkg"), o.getString("name"), o.getString("cat"), about(o), o.optString("version"),
                    o.optLong("code"), o.optLong("size"), o.optString("sha256"), o.optString("url"), o.optString("license"), o.optString("source"), o.optString("icon"))
            }.filter(::valid)
        }
    }

    /** What the app is, in the language of [java.util.Locale]; English when there is none, then the Spanish one. */
    private fun about(o: JSONObject): String {
        val said = o.optJSONObject("t") ?: return o.optString("about")
        return if (language == "es") o.optString("about") else said.optString(language).ifEmpty { said.optString("en") }.ifEmpty { o.optString("about") }
    }

    /** «es», «de»… of the driver's choice; set before reading the list. */
    @Volatile private var language = "es"

    /** Reads the list again when the language of Unit+ has changed. */
    fun speak(ctx: Context) {
        val now = ctx.resources.configuration.locales[0].language
        if (now != language) { language = now; items = null }
    }

    /** [shelf] null = all of them; the free ones first, then by name. */
    fun find(all: List<Item>, shelf: String?, words: String): List<Item> {
        val wanted = words.trim().lowercase()
        return all.filter { (shelf == null || it.cat == shelf) && (wanted.isEmpty() || wanted in it.name.lowercase() || wanted in it.about.lowercase()) }
            .sortedWith(compareBy({ !it.free }, { it.name.lowercase() }))
    }

    /** [have] = the version kept in «Mis apps», null when it is not there. */
    fun state(item: Item, have: Long?): State = when {
        have == null -> if (item.free) State.GET else State.BRING
        item.free && have < item.code -> State.UPDATE
        else -> State.OPEN
    }

    @Suppress("DEPRECATION")
    fun have(ctx: Context, pkg: String): Long? = GuestStore.find(ctx, pkg)?.let { g ->
        GuestStore.packageInfo(ctx, g, 0)?.let { if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong() } ?: 0L
    }

    fun archived(url: String): String = url.replace("/repo/", "/archive/")

    /** Downloads, checks and keeps a free app. Off the main thread. */
    fun get(ctx: Context, item: Item, progress: (Int) -> Unit) {
        require(item.free)
        // The file, which is the one kept, and its native code unpacked.
        GuestStore.checkRoom(ctx, item.size, 2.5)
        val file = File(ctx.cacheDir, "tienda-${item.pkg}.apk")
        try {
            runCatching { GuestGoogle.download(ctx, URL(item.url), file, item.sha256, progress) }.onFailure {
                // F-Droid keeps the last versions in its repository and the older ones in its archive.
                GuestGoogle.download(ctx, URL(archived(item.url)), file, item.sha256, progress)
            }
            GuestStore.importFile(ctx, file)
        } finally {
            file.delete()
        }
    }
}
