package com.headqlink.unit.extended.plus

import android.content.Context
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/**
 * Motor de guía **EPG XMLTV** para **Qonecta Unit+ › TV** (portado de Qonecta+ `Epg.java`):
 * - Descarga `https://www.tdtchannels.com/epg/TV.xml.gz` (caché en disco 6 h, sin claves).
 * - Conserva únicamente los programas de `[ahora - 1 h, ahora + 18 h]` para mantener RAM mínima.
 * - Empareja canales por nombre normalizado (`La 1`, `La1.TV`, `LA 1 HD` → `la1`) para enseñar
 *   «qué ponen ahora» y «a continuación» en cada tarjeta y en la cabecera del reproductor.
 */
object PlusEpgEngine {

    const val DEFAULT_EPG_URL = "https://www.tdtchannels.com/epg/TV.xml.gz"
    private const val CACHE_FILE = "qu_tdt_epg.xml.gz"
    private const val REFRESH_MS = 6 * 3_600_000L
    private const val KEEP_BEFORE_MS = 3_600_000L
    private const val KEEP_AFTER_MS = 18 * 3_600_000L
    private const val MAX_PROGS = 45_000

    data class Prog(val startMs: Long, val stopMs: Long, val title: String)

    class Guide(
        private val byId: Map<String, List<Prog>>,
        private val idByNorm: Map<String, String>,
        val parsedAtMs: Long,
    ) {
        val channelCount: Int get() = byId.size

        fun now(channelName: String, nowMs: Long = System.currentTimeMillis()): Prog? {
            val list = findList(channelName) ?: return null
            for (p in list) {
                if (p.startMs > nowMs) break
                if (nowMs < p.stopMs) return p
            }
            return null
        }

        fun next(channelName: String, nowMs: Long = System.currentTimeMillis()): Prog? {
            val list = findList(channelName) ?: return null
            for (p in list) {
                if (p.startMs > nowMs) return p
            }
            return null
        }

        /** By the id the list gives the channel, which is exact; its name only when that says nothing. */
        fun programmes(channelName: String, epgId: String): List<Prog>? =
            (if (epgId.isNotBlank()) byId[epgId] ?: idByNorm[normalizeName(epgId)]?.let { byId[it] } else null) ?: findList(channelName)

        private fun findList(name: String): List<Prog>? {
            val n = normalizeName(name)
            if (n.isEmpty()) return null
            val id = idByNorm[n] ?: return null
            return byId[id]
        }
    }

    @Volatile private var cachedGuide: Guide? = null

    fun normalizeName(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var t = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .lowercase(Locale.ROOT)
            .trim()
        t = t.replaceFirst(Regex("\\.tv$"), "").replaceFirst(Regex("\\s+(hd|uhd|tv|4k)$"), "")
        return t.replace(Regex("[^a-z0-9]"), "")
    }

    fun parseXmlTvTime(raw: String?): Long {
        if (raw.isNullOrBlank()) return -1L
        val s = raw.trim()
        if (s.length < 12) return -1L
        return runCatching {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT)
            cal.clear()
            val sec = if (s.length >= 14 && s[13].isDigit()) s.substring(12, 14).toInt() else 0
            cal.set(
                s.substring(0, 4).toInt(),
                s.substring(4, 6).toInt() - 1,
                s.substring(6, 8).toInt(),
                s.substring(8, 10).toInt(),
                s.substring(10, 12).toInt(),
                sec,
            )
            var ms = cal.timeInMillis
            val sp = s.indexOf(' ')
            if (sp > 0) {
                val z = s.substring(sp + 1).trim()
                if (z.length == 5 && (z[0] == '+' || z[0] == '-')) {
                    val offMin = z.substring(1, 3).toInt() * 60 + z.substring(3, 5).toInt()
                    ms -= (if (z[0] == '-') -offMin else offMin) * 60_000L
                }
            }
            ms
        }.getOrDefault(-1L)
    }

    /** Puro: parsea flujo XMLTV (con o sin gzip) en streaming SAX guardando solo la ventana útil alrededor de `nowMs`. */
    fun parse(rawInput: InputStream, nowMs: Long = System.currentTimeMillis()): Guide {
        val buffered = BufferedInputStream(rawInput)
        buffered.mark(2)
        val b0 = buffered.read()
        val b1 = buffered.read()
        buffered.reset()
        val stream: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(buffered) else buffered

        val from = nowMs - KEEP_BEFORE_MS
        val to = nowMs + KEEP_AFTER_MS
        val byId = HashMap<String, ArrayList<Prog>>()
        val idByNorm = HashMap<String, String>()

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            // XMLTV suele incluir <!DOCTYPE tv SYSTEM "xmltv.dtd">: desactivamos carga externa de DTD sin bloquear el DOCTYPE
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }

        val textBuf = StringBuilder(96)
        var chanId: String? = null
        var progChan: String? = null
        var startMs = -1L
        var stopMs = -1L
        var title: String? = null
        var captureMode = 0 // 0=none, 1=display-name, 2=title
        var total = 0

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val name = qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()
                when (name) {
                    "channel" -> {
                        chanId = attributes?.getValue("id")
                        val cid = chanId
                        if (!cid.isNullOrBlank()) {
                            idByNorm[normalizeName(cid)] = cid
                        }
                    }
                    "display-name" -> if (!chanId.isNullOrBlank()) {
                        textBuf.setLength(0)
                        captureMode = 1
                    }
                    "programme" -> {
                        progChan = attributes?.getValue("channel")
                        startMs = parseXmlTvTime(attributes?.getValue("start"))
                        stopMs = parseXmlTvTime(attributes?.getValue("stop"))
                        title = null
                    }
                    "title" -> if (progChan != null && title == null) {
                        textBuf.setLength(0)
                        captureMode = 2
                    }
                }
            }

            override fun characters(ch: CharArray?, start: Int, length: Int) {
                if (captureMode != 0 && ch != null) {
                    textBuf.append(ch, start, length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val name = qName?.takeIf { it.isNotEmpty() } ?: localName.orEmpty()
                when (name) {
                    "display-name" -> if (captureMode == 1) {
                        val dn = textBuf.toString().trim()
                        val cid = chanId
                        if (dn.isNotEmpty() && !cid.isNullOrBlank()) {
                            idByNorm.putIfAbsent(normalizeName(dn), cid)
                        }
                        captureMode = 0
                    }
                    "title" -> if (captureMode == 2) {
                        title = textBuf.toString().trim().takeIf { it.isNotEmpty() }
                        captureMode = 0
                    }
                    "channel" -> {
                        chanId = null
                        captureMode = 0
                    }
                    "programme" -> {
                        val pc = progChan
                        val t = title
                        if (!pc.isNullOrBlank() && !t.isNullOrBlank() &&
                            startMs > 0 && stopMs > startMs && stopMs > from && startMs < to && total < MAX_PROGS
                        ) {
                            byId.getOrPut(pc) { ArrayList() }.add(Prog(startMs, stopMs, t))
                            total++
                        }
                        progChan = null
                        title = null
                        captureMode = 0
                    }
                }
            }
        }
        factory.newSAXParser().parse(stream, handler)
        for (list in byId.values) list.sortBy { it.startMs }
        return Guide(byId, idByNorm, nowMs)
    }

    /** What to give up at: a provider's guide of every country would eat the phone's data and the car's memory. */
    private const val MAX_OWN_BYTES = 30L * 1024 * 1024
    @Volatile private var ownGuide: Pair<String, Guide>? = null

    /** The guide a user's own list announces in its header, kept on disk for half a day. Never logs the address. */
    fun loadOwn(context: Context, url: String): Guide? {
        val now = System.currentTimeMillis()
        ownGuide?.let { (u, g) -> if (u == url && now - g.parsedAtMs < REFRESH_MS / 2) return g }
        val file = File(context.cacheDir, "qu_own_epg_" + Integer.toHexString(url.hashCode()) + ".xml")
        if (!file.isFile || now - file.lastModified() > 2 * REFRESH_MS) {
            val tmp = File(file.path + ".tmp")
            val ok = runCatching {
                val (conn, stream) = XtreamApi.open(url)
                try {
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_OWN_BYTES) error("guide too big")
                            out.write(buf, 0, n)
                        }
                        total > 0
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
            if (ok) tmp.renameTo(file) else tmp.delete()
        }
        if (!file.isFile) return null
        return runCatching { FileInputStream(file).use { parse(it, now) } }.getOrNull()
            ?.takeIf { it.channelCount > 0 }
            ?.also { ownGuide = url to it }
    }

    /** Descarga (o lee de caché en disco < 6 h) la guía XMLTV de TDTChannels. */
    fun load(context: Context, url: String = DEFAULT_EPG_URL): Guide? {
        val now = System.currentTimeMillis()
        cachedGuide?.let { if ((now - it.parsedAtMs) < 3 * 3_600_000L) return it }

        val cacheFile = File(context.cacheDir, CACHE_FILE)
        val freshOnDisk = cacheFile.exists() && (now - cacheFile.lastModified()) < REFRESH_MS
        if (!freshOnDisk) {
            runCatching {
                var downloaded = false
                if (com.headqlink.unit.bridgehost.UnitHttpBridge.hasValidatedDirectInternet()) {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 9_000
                        readTimeout = 15_000
                        setRequestProperty("User-Agent", "QonectaUnitPlus/0.7")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            val tmp = File(context.cacheDir, "$CACHE_FILE.tmp")
                            conn.inputStream.use { ins ->
                                FileOutputStream(tmp).use { out -> ins.copyTo(out) }
                            }
                            tmp.renameTo(cacheFile)
                            downloaded = true
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                if (!downloaded && com.headqlink.unit.bridgehost.CompanionBridgeHost.canProxyHttp) {
                    val xml = com.headqlink.unit.bridgehost.CompanionBridgeHost.httpFetch(
                        url = url,
                        timeoutMs = 15_000,
                    )?.takeIf { it.status in 200..299 && it.body.isNotEmpty() }?.body
                    if (xml != null) {
                        val tmp = File(context.cacheDir, "$CACHE_FILE.tmp")
                        tmp.writeText(xml, Charsets.UTF_8)
                        tmp.renameTo(cacheFile)
                    }
                }
            }
        }
        if (!cacheFile.exists()) return cachedGuide
        return runCatching {
            FileInputStream(cacheFile).use { parse(it, now) }.also { cachedGuide = it }
        }.getOrNull() ?: cachedGuide
    }
}
