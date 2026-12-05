package com.headqlink.unit.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Envío en tiempo real de snapshots de logs del coche desde Companion hacia el PC del desarrollador
 * por Tailscale, para analizar pruebas en directo. Herramienta de laboratorio: la dirección solo
 * existe en las compilaciones debug y «lab» (`qonecta.labLogUrl` en local.properties); en la
 * versión pública [AVAILABLE] es false y no se envía nada.
 */
object TailscaleLabLogger {

    val DEFAULT_BASE_URL: String = BuildConfig.LAB_LOG_URL

    /** False in the public build: no lab address, no switch, nothing sent. */
    val AVAILABLE: Boolean get() = DEFAULT_BASE_URL.isNotBlank()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    var lastStatus: String = ""
        private set

    @Volatile
    var lastSentAtMs: Long = 0L
        private set

    @Volatile
    private var lastSentSha256: String = ""

    private fun sha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun pushSnapshotAsync(
        context: Context,
        reason: String,
        fileName: String,
        logText: String,
    ) {
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        if (!AVAILABLE || !prefs.labLiveLogEnabled) return
        val baseUrl = prefs.labLiveLogUrl.trim().trimEnd('/')
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) return

        val hash = sha256(logText)
        if (reason == "live_25s" && hash == lastSentSha256) return

        val s = BridgeState.current
        val compVer = runCatching {
            appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

        thread(name = "ts-lab-push", isDaemon = true) {
            runCatching {
                val payload = JSONObject().apply {
                    put("reason", reason)
                    put("carName", s.carName)
                    put("transport", s.transport)
                    put("carAppVersion", s.carAppVersion)
                    put("companionVersion", compVer)
                    put("fileName", fileName)
                    put("logText", logText)
                }.toString().toByteArray(Charsets.UTF_8)

                val conn = (URL("$baseUrl/unit-log").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 2_500
                    readTimeout = 4_500
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Content-Length", payload.size.toString())
                }
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                conn.disconnect()
                if (code in 200..299) {
                    lastSentSha256 = hash
                    lastSentAtMs = System.currentTimeMillis()
                    val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                    lastStatus = "✓ Enviado $stamp"
                } else {
                    lastStatus = "⚠️ PC HTTP $code"
                }
            }.onFailure {
                lastStatus = "⏳ Sin conexión PC"
            }
        }
    }

    /** Car-lab result (probe report, camera list, snapshot with its JPEG) to the PC's `/lab`. */
    fun pushLabAsync(context: Context, r: com.headqlink.unit.bridge.BridgeMessage.LabResult) {
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        if (!AVAILABLE || !prefs.labLiveLogEnabled) return
        val baseUrl = prefs.labLiveLogUrl.trim().trimEnd('/')
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) return
        val s = BridgeState.current
        thread(name = "ts-lab-carlab", isDaemon = true) {
            runCatching {
                val payload = JSONObject().apply {
                    put("cmd", r.cmd)
                    put("ok", r.ok)
                    put("fromCar", r.fromCar)
                    put("text", r.text)
                    put("data", r.data)
                    put("jpeg", r.jpegBase64)
                    put("carAppVersion", s.carAppVersion)
                    put("transport", s.transport)
                }.toString().toByteArray(Charsets.UTF_8)
                val conn = (URL("$baseUrl/lab").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 3_000
                    readTimeout = 15_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(payload.size)
                }
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                conn.disconnect()
                val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                lastStatus = if (code in 200..299) "✓ Laboratorio enviado $stamp" else "⚠️ PC HTTP $code"
            }.onFailure {
                lastStatus = "⏳ Sin conexión PC"
            }
        }
    }

    fun pushEventAsync(context: Context, event: String, detail: String = "") {
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        if (!AVAILABLE || !prefs.labLiveLogEnabled) return
        val baseUrl = prefs.labLiveLogUrl.trim().trimEnd('/')
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) return

        thread(name = "ts-lab-event", isDaemon = true) {
            runCatching {
                val payload = JSONObject().apply {
                    put("event", event)
                    put("detail", detail)
                }.toString().toByteArray(Charsets.UTF_8)
                val conn = (URL("$baseUrl/event").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 2_000
                    readTimeout = 3_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Content-Length", payload.size.toString())
                }
                conn.outputStream.use { it.write(payload) }
                conn.responseCode
                conn.disconnect()
            }
        }
    }

    fun pingAsync(context: Context, onResult: (Boolean, String) -> Unit) {
        if (!AVAILABLE) {
            onResult(false, "Lab logging is not part of this build")
            return
        }
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        val baseUrl = prefs.labLiveLogUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
        thread(name = "ts-lab-ping", isDaemon = true) {
            val res = runCatching {
                val conn = (URL("$baseUrl/health").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 2_500
                    readTimeout = 3_000
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code in 200..299) {
                    val snaps = runCatching { JSONObject(body).optInt("snapshots", 0) }.getOrDefault(0)
                    lastStatus = "✓ PC Tailscale OK ($snaps)"
                    true to "✓ PC alcanzado por Tailscale ($baseUrl · $snaps snapshots)"
                } else {
                    lastStatus = "⚠️ HTTP $code"
                    false to "⚠️ PC respondió HTTP $code"
                }
            }.getOrElse { e ->
                lastStatus = "⏳ Sin conexión PC"
                false to "⚠️ No se pudo conectar a $baseUrl (${e.message})"
            }
            mainHandler.post { onResult(res.first, res.second) }
        }
    }
}
