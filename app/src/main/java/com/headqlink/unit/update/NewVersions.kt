package com.headqlink.unit.update

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** What [NewVersionNotice] knows of a newer build, and when it may say so. Nothing here touches the screen. */
object NewVersions {
    const val DAY_MS = 20L * 60 * 60 * 1000
    const val MAX_TIMES = 3
    private const val MAX_BYTES = 512 * 1024

    data class News(val version: String, val highlights: List<String>)
    data class Row(val edition: String, val version: String, val fileName: String, val changelog: String)

    /** [times] and [lastAt]: how often [timesOf] has been shown, and when any notice was last shown. */
    data class Shown(val on: Boolean, val muted: String, val timesOf: String, val times: Int, val lastAt: Long)

    private fun parts(v: String): List<Int> =
        v.trim().trimStart('v', 'V').substringBefore('-').split('.').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    fun number(v: String): String = v.trim().trimStart('v', 'V').substringBefore('-')

    fun isNewer(remote: String, local: String): Boolean {
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** At most one a day, three times for the same version, and never one the driver has silenced. */
    fun due(version: String, s: Shown, now: Long): Boolean = when {
        !s.on || version.isBlank() || version == s.muted -> false
        s.lastAt > 0L && now - s.lastAt in 0 until DAY_MS -> false
        else -> version != s.timesOf || s.times < MAX_TIMES
    }

    /** The newest public build of this edition that is newer than [installed]. The Firefox twin only follows its own. */
    fun latest(rows: List<Row>, edition: String, firefox: Boolean, installed: String): News? =
        rows.filter {
            it.edition == edition && !it.version.contains("lab", ignoreCase = true) &&
                it.fileName.endsWith("-firefox.apk", ignoreCase = true) == firefox && isNewer(it.version, installed)
        }.fold<Row, Row?>(null) { best, r -> if (best == null || isNewer(r.version, best.version)) r else best }
            ?.let { News(it.version, highlights(it.changelog)) }

    /** The first bold headings of the notes («- 📞 **CarPlay calls without echo**: …»), which is all a car screen needs. */
    fun highlights(md: String, max: Int = 3): List<String> {
        val items = md.lines().map { it.trim() }.filter { it.startsWith("- ") || it.startsWith("* ") }.map { it.drop(2).trim() }
            .filterNot { it.startsWith("⚠") }
        val bold = items.mapNotNull { l ->
            Regex("^(.{0,8}?)\\*\\*(.+?)\\*\\*").find(l)?.let { (it.groupValues[1] + it.groupValues[2]).trim().trimEnd(':', '：') }
        }
        return bold.ifEmpty { items.map { it.replace("**", "") } }.take(max).map { if (it.length > 110) it.take(110).trimEnd() + "…" else it }
    }

    /** Asks the public list of versions, the same one the website shows. Says nothing about the car. Blocks; null on failure. */
    fun fetch(baseUrl: String, lang: String): List<Row>? = runCatching {
        val conn = (URL("$baseUrl/api/releases?lang=$lang").openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "QonectaUnit")
        }
        try {
            if (conn.responseCode != 200) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > MAX_BYTES) return null
            val arr = JSONObject(String(bytes, Charsets.UTF_8)).getJSONArray("releases")
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
                Row(it.optString("edition"), it.optString("version"), it.optString("file_name"), it.optString("changelog_md"))
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
