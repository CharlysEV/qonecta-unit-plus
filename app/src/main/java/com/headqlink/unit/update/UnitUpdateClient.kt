package com.headqlink.unit.update

import android.content.Context
import android.os.Build
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Lets the car check and download its own Qonecta Unit updates from qonecta.app when it has internet.
 *
 * The car is linked once to the user's account (device-authorization flow, as smart TVs do): the car shows a
 * short code, the user approves it on the web and the car receives a token that ONLY opens the Unit update
 * endpoints (it is not a web session). The token is never logged.
 *
 * Nothing runs in the background: the car checks when the user asks, or at most every [CHECK_EVERY_MS] while
 * the home screen is shown and the car is linked.
 *
 * The APK is verified (SHA-256, mandatory) and saved to Downloads/QonectaUnit exactly like the Companion OTA;
 * the user installs it with one tap from the file browser (the app does not hold REQUEST_INSTALL_PACKAGES).
 *
 * All network calls block: call them from Dispatchers.IO.
 */
object UnitUpdateClient {

    const val BASE_URL = "https://qonecta.app"
    const val CHECK_EVERY_MS = 12L * 60 * 60 * 1000

    private const val PREFS = "qonecta_unit_update"
    private const val K_TOKEN = "car_token"
    private const val K_ACCOUNT = "account"
    private const val K_CAR_CODE = "car_code"
    private const val K_LAST_CHECK = "last_check_ms"
    private const val K_LATEST = "latest_version"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_JSON_BYTES = 256 * 1024

    data class LinkStart(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val verificationUriComplete: String,
        val expiresInSec: Int,
        val intervalSec: Int,
    )

    sealed class Poll {
        data object Pending : Poll()
        data class SlowDown(val intervalSec: Int) : Poll()
        data object Denied : Poll()
        data object Expired : Poll()
        data class Approved(val account: String) : Poll()
        data class Failed(val detail: String) : Poll()
    }

    data class Release(
        val id: String,
        val version: String,
        val title: String,
        val changelog: String,
        val fileName: String,
        val sizeBytes: Long,
        val sha256: String,
        val downloadEndpoint: String,
        val account: String,
    )

    sealed class Check {
        data object NotLinked : Check()
        /** The token stopped working (the car was unlinked on the web): it has been forgotten. */
        data object Relink : Check()
        data object NoRelease : Check()
        data class UpToDate(val latest: String) : Check()
        data class Available(val release: Release) : Check()
        data class Failed(val detail: String) : Check()
    }

    sealed class Download {
        data class Saved(val where: String, val fileName: String) : Download()
        data object ShaMismatch : Download()
        data object Relink : Download()
        /** No Wi-Fi with internet: updates are never downloaded over the car's own data. */
        data object NeedsWifi : Download()
        data class Failed(val detail: String) : Download()
    }

    // ---------------------------------------------------------------- local state

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLinked(ctx: Context): Boolean = !prefs(ctx).getString(K_TOKEN, null).isNullOrBlank()

    fun account(ctx: Context): String = prefs(ctx).getString(K_ACCOUNT, "").orEmpty()

    /** The car's public code on qonecta.app («Q-3F9A1C»), shown in the settings and the report; "" until the hub sends it. */
    fun carCode(ctx: Context): String = prefs(ctx).getString(K_CAR_CODE, "").orEmpty()

    private fun rememberCarCode(ctx: Context, json: org.json.JSONObject?) {
        val code = json?.optString("car_code").orEmpty()
        if (Regex("^Q-[0-9A-F]{6}$").matches(code) && code != carCode(ctx)) prefs(ctx).edit().putString(K_CAR_CODE, code).apply()
    }

    fun lastCheckMs(ctx: Context): Long = prefs(ctx).getLong(K_LAST_CHECK, 0L)

    /** Newest version seen on the hub that is newer than this build, or null. */
    fun pendingVersion(ctx: Context): String? =
        prefs(ctx).getString(K_LATEST, null)?.takeIf { it.isNotBlank() && isNewer(it) }

    fun isCheckDue(ctx: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        isLinked(ctx) && nowMs - lastCheckMs(ctx) >= CHECK_EVERY_MS

    /** For the home screen: checks at most every [CHECK_EVERY_MS], only when linked. Returns the pending version. */
    suspend fun refreshIfDue(ctx: Context): String? {
        val now = System.currentTimeMillis()
        // Without internet the check fails and is not recorded: try again at most every 30 min, not on every visit.
        if (isCheckDue(ctx, now) && now - lastAttemptMs >= RETRY_OFFLINE_MS) {
            lastAttemptMs = now
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { check(ctx) }
        }
        return pendingVersion(ctx)
    }

    @Volatile
    private var lastAttemptMs = 0L
    private const val RETRY_OFFLINE_MS = 30L * 60 * 1000

    private fun forget(ctx: Context) {
        prefs(ctx).edit().remove(K_TOKEN).remove(K_ACCOUNT).remove(K_CAR_CODE).remove(K_LATEST).remove(K_LAST_CHECK).apply()
    }

    /** "core" for the Core build, "unit_plus" for Unit+ Extended (the hub's release editions). */
    fun edition(versionName: String = BuildConfig.VERSION_NAME): String =
        if (versionName.endsWith("-core", ignoreCase = true)) "core" else "unit_plus"

    /**
     * Release channel the car asks for updates: the Firefox build (since 0.6.100) follows its own
     * releases, so it never updates itself to the APK without Firefox, and the other way round.
     */
    fun updateEdition(
        versionName: String = BuildConfig.VERSION_NAME,
        firefox: Boolean = com.headqlink.unit.extended.plus.AltWebEngine.factory() != null,
    ): String = edition(versionName).let { base ->
        if (base != "unit_plus") return@let base
        // Lab builds («…-lab») follow the private lab channel: newest lab or public build, only for admin accounts.
        val lab = if (versionName.endsWith("-lab", ignoreCase = true)) "_lab" else ""
        base + lab + if (firefox) "_firefox" else ""
    }

    /** "v0.6.60-extended" → [0, 6, 60]. */
    internal fun versionParts(v: String): List<Int> =
        v.trim().trimStart('v', 'V').substringBefore('-').substringBefore(' ')
            .split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        val a = versionParts(remote)
        val b = versionParts(local)
        if (a.all { it == 0 }) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    // ---------------------------------------------------------------- linking

    fun startLink(): Result<LinkStart> = runCatching {
        val label = listOf("Qonecta Unit", Build.MODEL.orEmpty().trim()).filter { it.isNotBlank() }.joinToString(" · ")
        val body = JSONObject().put("label", label).put("edition", edition()).toString()
        val (code, json) = request("POST", "/api/car-link/start", token = null, jsonBody = body)
        if (code == 429) error("rate_limited")
        if (code != 200 || json == null) error("HTTP $code")
        LinkStart(
            deviceCode = json.getString("device_code"),
            userCode = json.getString("user_code"),
            verificationUri = json.optString("verification_uri", "$BASE_URL/?link"),
            verificationUriComplete = json.optString("verification_uri_complete", "$BASE_URL/?link"),
            expiresInSec = json.optInt("expires_in", 600),
            intervalSec = json.optInt("interval", 5).coerceIn(3, 30),
        )
    }

    fun poll(ctx: Context, deviceCode: String): Poll = try {
        val body = JSONObject().put("device_code", deviceCode).toString()
        val (code, json) = request("POST", "/api/car-link/poll", token = null, jsonBody = body)
        when {
            code == 429 -> Poll.SlowDown(15)
            json == null -> Poll.Failed("HTTP $code")
            else -> when (json.optString("status")) {
                "pending" -> Poll.Pending
                "slow_down" -> Poll.SlowDown(json.optInt("interval", 7))
                "denied" -> Poll.Denied
                "expired" -> Poll.Expired
                "approved" -> {
                    val token = json.optString("car_token")
                    if (!token.startsWith("qct_")) {
                        Poll.Failed("bad token")
                    } else {
                        val account = json.optString("account")
                        prefs(ctx).edit()
                            .putString(K_TOKEN, token)
                            .putString(K_ACCOUNT, account)
                            .putString(K_CAR_CODE, json.optString("car_code"))
                            .remove(K_LATEST)
                            .remove(K_LAST_CHECK)
                            .apply()
                        AppLog.i("[UnitUpdate] car linked to a qonecta.app account")
                        Poll.Approved(account)
                    }
                }
                else -> Poll.Failed("HTTP $code")
            }
        }
    } catch (e: Exception) {
        Poll.Failed(e.message ?: e.javaClass.simpleName)
    }

    /** «I don't want to link»: adds one to an anonymous count on the hub. Says nothing about the car. True once counted. */
    fun reportDeclined(): Boolean =
        runCatching { request("POST", "/api/car-link/declined", token = null).first == 200 }.getOrDefault(false)

    // ---------------------------------------------------------------- «Enviar a Qonecta»

    enum class SendKind(val id: String) { BUG("bug"), IDEA("idea"), LOG("log") }
    enum class SendResult { SENT, RELINK, TOO_MANY, FAILED }
    data class Sent(val kind: String, val body: String, val status: String, val reply: String, val createdAt: String, val id: String = "", val unread: Boolean = false)

    /** Sends what the driver wrote and, only if [log] is not blank, the already cleaned report. */
    fun send(ctx: Context, kind: SendKind, text: String, log: String): SendResult {
        val token = prefs(ctx).getString(K_TOKEN, null)
        if (token.isNullOrBlank()) return SendResult.RELINK
        val body = JSONObject().put("kind", kind.id).put("body", text)
            .put("locale", ctx.resources.configuration.locales[0].language)
            .apply { if (log.isNotBlank()) put("log", log) }
        val code = runCatching { request("POST", "/api/app-report", token, body.toString()).first }.getOrDefault(0)
        AppLog.i("[UnitUpdate] sent to Qonecta: kind=${kind.id}; log=${log.length}; HTTP $code")
        return when (code) {
            201 -> SendResult.SENT
            401 -> { forget(ctx); SendResult.RELINK }
            429 -> SendResult.TOO_MANY
            else -> SendResult.FAILED
        }
    }

    /** What this account has sent, with our answers; null without internet. */
    fun sent(ctx: Context): List<Sent>? {
        val token = prefs(ctx).getString(K_TOKEN, null) ?: return null
        val arr = runCatching { request("GET", "/api/app-report", token).second }.getOrNull()?.optJSONArray("reports") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
            Sent(
                it.optString("kind"), it.optString("body"), it.optString("status"), it.optString("reply"), it.optString("created_at"),
                it.optString("id"), it.optBoolean("unread"),
            )
        }
    }

    /** The driver has read our answer to [id]. True once the hub knows. */
    fun markRead(ctx: Context, id: String): Boolean {
        val token = prefs(ctx).getString(K_TOKEN, null) ?: return true
        val safe = id.filter { it.isLetterOrDigit() || it == '-' }
        return runCatching { request("POST", "/api/app-report/$safe/read", token).first in listOf(200, 401) }.getOrDefault(false)
    }

    /** Forgets the link on the car and, if there is internet, also on the hub. Returns true if the hub confirmed. */
    fun unlink(ctx: Context): Boolean {
        val token = prefs(ctx).getString(K_TOKEN, null)
        forget(ctx)
        if (token.isNullOrBlank()) return true
        val ok = runCatching { request("POST", "/api/car-link/unlink", token = token).first == 200 }.getOrDefault(false)
        AppLog.i("[UnitUpdate] car unlinked (hub confirmed=$ok)")
        return ok
    }

    // ---------------------------------------------------------------- updates

    fun check(ctx: Context): Check {
        val token = prefs(ctx).getString(K_TOKEN, null)
        if (token.isNullOrBlank()) return Check.NotLinked
        return try {
            val lang = Locale.getDefault().language.ifBlank { "en" }
            val (code, json) = request("GET", "/api/app-update/unit?edition=${updateEdition()}&lang=$lang", token = token)
            when {
                code == 401 -> {
                    forget(ctx)
                    Check.Relink
                }
                code == 404 -> {
                    rememberCarCode(ctx, json)
                    markChecked(ctx, null)
                    Check.NoRelease
                }
                code != 200 || json == null -> Check.Failed("HTTP $code")
                else -> {
                    val rel = Release(
                        id = json.getString("id"),
                        version = json.optString("version"),
                        title = json.optString("title"),
                        changelog = json.optString("changelog_md"),
                        fileName = json.optString("file_name"),
                        sizeBytes = json.optLong("file_size_bytes", 0L),
                        sha256 = json.optString("sha256").trim(),
                        downloadEndpoint = json.optString("download_endpoint"),
                        account = json.optString("account"),
                    )
                    if (rel.account.isNotBlank()) prefs(ctx).edit().putString(K_ACCOUNT, rel.account).apply()
                    rememberCarCode(ctx, json)
                    markChecked(ctx, rel.version)
                    if (isNewer(rel.version)) NewVersionNotice.remember(ctx, rel.version, NewVersions.highlights(rel.changelog))
                    if (isNewer(rel.version)) Check.Available(rel) else Check.UpToDate(rel.version)
                }
            }
        } catch (e: Exception) {
            Check.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun markChecked(ctx: Context, latest: String?) {
        val editor = prefs(ctx).edit().putLong(K_LAST_CHECK, System.currentTimeMillis())
        if (latest != null && isNewer(latest)) editor.putString(K_LATEST, latest) else editor.remove(K_LATEST)
        editor.apply()
    }

    internal fun safeFileName(rel: Release): String {
        val base = rel.fileName.ifBlank { "QonectaUnit_${rel.version.trimStart('v', 'V')}.apk" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(96)
        return if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
    }

    /**
     * Downloads [rel], checks its SHA-256 and saves it to Downloads/QonectaUnit. [onProgress] gets 0..100.
     * A redirect is followed without the car token, and only to https.
     */
    fun download(ctx: Context, rel: Release, cancelled: () -> Boolean = { false }, onProgress: (Int) -> Unit): Download {
        val app = ctx.applicationContext
        val token = prefs(app).getString(K_TOKEN, null) ?: return Download.Relink
        val expectedSha = rel.sha256.lowercase(Locale.ROOT)
        if (!Regex("^[0-9a-f]{64}$").matches(expectedSha)) return Download.Failed("no sha256")
        if (!rel.downloadEndpoint.startsWith("/api/")) return Download.Failed("bad endpoint")

        val wifi = UpdateNetwork.wifiNetwork(app) ?: return Download.NeedsWifi
        val fileName = safeFileName(rel)
        val dir = File(app.cacheDir, "unit_ota").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val part = File(dir, "$fileName.part")
        var conn: HttpURLConnection? = null
        return try {
            conn = open("GET", BASE_URL + rel.downloadEndpoint, token, wifi)
            var code = conn.responseCode
            if (code == 401) {
                forget(app)
                return Download.Relink
            }
            if (code in 300..399) {
                val location = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                val next = URL(URL(BASE_URL + rel.downloadEndpoint), location)
                if (next.protocol != "https") return Download.Failed("insecure redirect")
                conn = (wifi.openConnection(next) as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", userAgent())
                }
                code = conn.responseCode
            }
            if (code != 200) return Download.Failed("HTTP $code")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: rel.sizeBytes
            conn.inputStream.use { input -> copyWithProgress(input, part, total, cancelled, onProgress) }
            onProgress(100)
            val actual = CompanionBridgeHost.sha256Of(part)
            if (!actual.equals(expectedSha, ignoreCase = true)) {
                part.delete()
                return Download.ShaMismatch
            }
            val where = CompanionBridgeHost.saveApkToDownloads(app, part, fileName)
            part.delete()
            AppLog.i("[UnitUpdate] ${rel.version} verified and saved")
            Download.Saved(where, fileName)
        } catch (e: Exception) {
            part.delete()
            Download.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun copyWithProgress(input: InputStream, dest: File, total: Long, cancelled: () -> Boolean, onProgress: (Int) -> Unit) {
        var written = 0L
        var lastPct = -1
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                if (cancelled()) throw java.io.InterruptedIOException("cancelled")
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                written += n
                if (total > 0) {
                    val pct = ((written * 99L) / total).toInt().coerceIn(0, 99)
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- http

    private fun userAgent() = "QonectaUnit/${BuildConfig.VERSION_NAME}"

    private fun open(method: String, url: String, token: String?, network: android.net.Network? = null): HttpURLConnection =
        ((network?.openConnection(URL(url)) ?: URL(url).openConnection()) as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("User-Agent", userAgent())
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }

    /** Returns the status code and the JSON body (null if there is none or it is not JSON). */
    private fun request(method: String, path: String, token: String?, jsonBody: String? = null): Pair<Int, JSONObject?> {
        val conn = open(method, BASE_URL + path, token)
        try {
            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            } else if (method == "POST") {
                conn.doOutput = true
                conn.setFixedLengthStreamingMode(0)
                conn.outputStream.close()
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { s ->
                val bytes = s.readBytes()
                if (bytes.size > MAX_JSON_BYTES) null else String(bytes, Charsets.UTF_8)
            }
            val json = text?.let { runCatching { JSONObject(it) }.getOrNull() }
            return code to json
        } finally {
            conn.disconnect()
        }
    }
}
