package com.headqlink.unit.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * #216: tells the phone when the car runs an older Qonecta Unit than the latest one on qonecta.app.
 * Remembers the car's version from the last bridge connection, so it also works when the app opens
 * before the car is linked again. Lab builds count by number too, so a newer lab never asks for an update.
 */
object UnitUpdateNotice {
    private const val PREFS = "unit_update_notice"
    private const val K_CAR_VERSION = "car_version"
    private const val K_LATEST = "latest_version"
    private const val K_LATEST_EDITION = "latest_edition"
    private const val K_CHECKED_AT = "checked_at"
    private const val K_SHOWN = "shown"
    private const val CHECK_EVERY_MS = 60 * 60 * 1000L

    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var checking = false

    /** [0, 6, 162] from «v0.6.162-extended», «0.6.164-extended-lab» or «1.1.21-core». */
    fun numbers(version: String): List<Int> =
        Regex("""\d+(\.\d+)+""").find(version)?.value?.split('.')?.mapNotNull { it.toIntOrNull() }.orEmpty()

    fun isNewer(latest: String, installed: String): Boolean {
        val a = numbers(latest)
        val b = numbers(installed)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** qonecta.app edition of the car's build: the Core or Unit+. */
    fun editionOf(carVersion: String): String = if (carVersion.contains("core", ignoreCase = true)) "core" else "unit_plus"

    /** Latest public version of [edition] in an /api/releases answer (not the Firefox twin). */
    fun latestIn(json: String, edition: String): String? = runCatching {
        val arr = org.json.JSONObject(json).optJSONArray("releases") ?: return null
        var best: String? = null
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val v = r.optString("version").trim()
            if (r.optString("edition") != edition || v.isEmpty() || v.contains("firefox", ignoreCase = true)) continue
            if (best == null || isNewer(v, best)) best = v
        }
        best
    }.getOrNull()

    fun rememberCarVersion(context: Context, version: String) {
        if (version.isBlank()) return
        prefs(context).edit().putString(K_CAR_VERSION, version).apply()
    }

    fun carVersion(context: Context): String = prefs(context).getString(K_CAR_VERSION, "").orEmpty()

    /** The newer version waiting for the car, or "" when it is up to date or still unknown. */
    fun pendingUpdate(context: Context): String {
        val car = carVersion(context)
        val p = prefs(context)
        val latest = p.getString(K_LATEST, "").orEmpty()
        if (car.isBlank() || p.getString(K_LATEST_EDITION, "") != editionOf(car)) return ""
        return if (isNewer(latest, car)) latest.removePrefix("v") else ""
    }

    /**
     * Asks qonecta.app (at most once an hour) and calls [onNewer] on the main thread with the newer
     * version, once a day per version, so opening the app shows it without nagging on every screen.
     */
    fun check(context: Context, onNewer: (car: String, latest: String) -> Unit) {
        val app = context.applicationContext
        val car = carVersion(app)
        if (car.isBlank()) return
        val p = prefs(app)
        val fresh = System.currentTimeMillis() - p.getLong(K_CHECKED_AT, 0L) < CHECK_EVERY_MS &&
            p.getString(K_LATEST_EDITION, "") == editionOf(car)
        if (fresh) {
            notifyIfDue(app, onNewer)
            return
        }
        if (checking) return
        checking = true
        thread(name = "unit-update-notice", isDaemon = true) {
            val latest = runCatching {
                val conn = (URL("https://qonecta.app/api/releases").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "QonectaUnitCompanion/1.0")
                }
                val body = if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else ""
                conn.disconnect()
                latestIn(body, editionOf(car))
            }.getOrNull()
            checking = false
            if (latest != null) {
                p.edit()
                    .putString(K_LATEST, latest)
                    .putString(K_LATEST_EDITION, editionOf(car))
                    .putLong(K_CHECKED_AT, System.currentTimeMillis())
                    .apply()
            }
            main.post { notifyIfDue(app, onNewer) }
        }
    }

    private fun notifyIfDue(context: Context, onNewer: (car: String, latest: String) -> Unit) {
        val latest = pendingUpdate(context)
        if (latest.isEmpty()) return
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val key = "$latest|$today"
        val p = prefs(context)
        if (p.getString(K_SHOWN, "") == key) return
        p.edit().putString(K_SHOWN, key).apply()
        onNewer(carVersion(context).removePrefix("v"), latest)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
