package com.headqlink.unit.companion

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import com.headqlink.unit.companion.CompanionI18n.tr
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Auto-actualizador in-app de Qonecta Companion servido desde `qonecta.app`:
 * - Comprueba automáticamente como máximo cada 6 horas (`AUTO_CHECK_INTERVAL_MS`), o al instante con `force = true`.
 * - Descarga el APK con progreso en vivo, verifica el hash SHA-256 oficial antes de instalar y
 *   abre el instalador nativo de Android mediante `FileProvider` (conservando sesión y datos).
 * - Guarda las notas de la nueva versión para mostrar el diálogo único «Novedades» tras actualizar.
 */
object CompanionAppUpdater {

    const val UPDATE_ENDPOINT = "https://qonecta.app/api/app-update/companion"
    const val AUTO_CHECK_INTERVAL_MS = 6L * 3600_000L

    data class ReleaseInfo(
        val id: String,
        val version: String,
        val title: String,
        val changelogMd: String,
        val fileName: String,
        val fileSizeBytes: Long,
        val sha256: String,
        val downloadUrl: String,
        val createdAt: String,
        val visibility: String,
    ) {
        val cleanVersion: String
            get() = cleanVersion(version)

        val sizeMb: Double
            get() = fileSizeBytes / (1024.0 * 1024.0)
    }

    data class WhatsNew(
        val version: String,
        val title: String,
        val notes: String,
    )

    sealed class CheckResult {
        object Skipped : CheckResult()
        data class UpdateAvailable(val release: ReleaseInfo, val installedVersion: String) : CheckResult()
        data class UpToDate(val installedVersion: String, val latestVersion: String) : CheckResult()
        data class Error(val message: String) : CheckResult()
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun parseVersion(tag: String?): IntArray? {
        if (tag.isNullOrBlank()) return null
        var s = tag.trim()
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        val dash = s.indexOf('-')
        if (dash >= 0) s = s.substring(0, dash)
        val parts = s.split(".")
        val v = IntArray(3)
        for (i in 0 until 3) {
            if (i >= parts.size) break
            val num = parts[i].trim().toIntOrNull()
            if (num == null) {
                return if (i == 0) null else v
            }
            v[i] = num
        }
        return v
    }

    fun cleanVersion(tag: String?): String {
        val v = parseVersion(tag) ?: return tag?.trim().orEmpty()
        return "${v[0]}.${v[1]}.${v[2]}"
    }

    fun isNewer(remoteVersion: String?, installedVersion: String?): Boolean {
        val a = parseVersion(remoteVersion) ?: return false
        val b = parseVersion(installedVersion) ?: return false
        for (i in 0 until 3) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    fun parseMetadataJson(body: String): ReleaseInfo? {
        if (body.isBlank()) return null
        return runCatching {
            val o = JSONObject(body)
            val version = o.optString("version", "").trim()
            val dlUrl = o.optString("download_url", "").trim()
            if (version.isEmpty() || dlUrl.isEmpty()) return null
            ReleaseInfo(
                id = o.optString("id", "").trim(),
                version = version,
                title = o.optString("title", version).trim().ifEmpty { version },
                changelogMd = o.optString("changelog_md", "").trim(),
                fileName = o.optString("file_name", "QonectaUnitCompanion_${cleanVersion(version)}.apk")
                    .trim()
                    .ifEmpty { "QonectaUnitCompanion_${cleanVersion(version)}.apk" },
                fileSizeBytes = o.optLong("file_size_bytes", 0L),
                sha256 = o.optString("sha256", "").trim().uppercase(Locale.ROOT),
                downloadUrl = dlUrl,
                createdAt = o.optString("created_at", "").trim(),
                visibility = o.optString("visibility", "").trim(),
            )
        }.getOrNull()
    }

    fun formatChangelogPlain(md: String): String {
        if (md.isBlank()) return ""
        return md
            .replace("\r\n", "\n")
            .lineSequence()
            .joinToString("\n") { raw ->
                val line = raw
                    .replace("**", "")
                    .replace("`", "")
                val trimmed = line.trimStart()
                if (trimmed.startsWith("- ")) {
                    "• " + trimmed.substring(2)
                } else {
                    trimmed
                }
            }
            .trim()
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02X".format(it) }
    }

    fun installedVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("")

    fun installedVersionCode(context: Context): Long = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }.getOrDefault(0L)

    fun checkForUpdate(
        context: Context,
        force: Boolean = false,
        onResult: (CheckResult) -> Unit,
    ) {
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        val now = System.currentTimeMillis()
        if (!force && (now - prefs.lastUpdateCheckAtMs) < AUTO_CHECK_INTERVAL_MS) {
            mainHandler.post { onResult(CheckResult.Skipped) }
            return
        }

        val installed = installedVersionName(appCtx)
        val lang = CompanionI18n.currentLang().code

        thread(name = "companion-app-update-check", isDaemon = true) {
            val result = runCatching {
                val url = URL("$UPDATE_ENDPOINT?lang=$lang")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty(
                        "User-Agent",
                        "QonectaCompanion/${installed.ifBlank { "1.0" }} (Android ${Build.VERSION.SDK_INT})",
                    )
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
                conn.disconnect()

                if (code == 404) {
                    prefs.lastUpdateCheckAtMs = System.currentTimeMillis()
                    return@runCatching CheckResult.UpToDate(cleanVersion(installed), cleanVersion(installed))
                }
                if (code !in 200..299) {
                    return@runCatching CheckResult.Error("HTTP $code")
                }

                prefs.lastUpdateCheckAtMs = System.currentTimeMillis()
                val info = parseMetadataJson(body)
                    ?: return@runCatching CheckResult.Error(
                        tr(
                            "Respuesta no válida de qonecta.app",
                            "Invalid response from qonecta.app",
                            "Ungültige Antwort von qonecta.app",
                            "Risposta non valida da qonecta.app",
                            "Resposta inválida de qonecta.app",
                        ),
                    )

                if (isNewer(info.version, installed)) {
                    CheckResult.UpdateAvailable(info, cleanVersion(installed))
                } else {
                    CheckResult.UpToDate(cleanVersion(installed), info.cleanVersion)
                }
            }.getOrElse { e ->
                CheckResult.Error(
                    e.message ?: tr(
                        "Error de red",
                        "Network error",
                        "Netzwerkfehler",
                        "Errore di rete",
                        "Erro de rede",
                    ),
                )
            }
            mainHandler.post { onResult(result) }
        }
    }

    fun downloadAndVerify(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
        onDone: (Result<File>) -> Unit,
    ) {
        val appCtx = context.applicationContext
        val installed = installedVersionName(appCtx)
        thread(name = "companion-app-update-dl", isDaemon = true) {
            val res = runCatching {
                val updatesDir = File(appCtx.filesDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { old ->
                    if (old.name.endsWith(".apk", ignoreCase = true) || old.name.endsWith(".part", ignoreCase = true)) {
                        runCatching { old.delete() }
                    }
                }
                val cleanName = release.fileName
                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
                val partFile = File(updatesDir, "$cleanName.part")
                val finalFile = File(updatesDir, cleanName)

                val conn = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    setRequestProperty(
                        "User-Agent",
                        "QonectaCompanion/${installed.ifBlank { "1.0" }} (Android ${Build.VERSION.SDK_INT})",
                    )
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    throw IllegalStateException(
                        tr(
                            "El servidor devolvió HTTP $code al descargar la actualización",
                            "Server returned HTTP $code while downloading update",
                            "Server meldete HTTP $code beim Herunterladen des Updates",
                            "Il server ha restituito HTTP $code durante il download",
                            "O servidor devolveu HTTP $code ao transferir a atualização",
                        ),
                    )
                }

                val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.fileSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastPct = -1

                try {
                    BufferedInputStream(conn.inputStream).use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var read: Int
                            while (input.read(buf).also { read = it } != -1) {
                                output.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                downloaded += read
                                if (total > 0L) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        mainHandler.post { onProgress(pct) }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    conn.disconnect()
                }

                if (downloaded <= 0L) {
                    runCatching { partFile.delete() }
                    throw IllegalStateException("APK vacío")
                }

                val actualSha = digest.digest().joinToString("") { "%02X".format(it) }
                val expectedSha = release.sha256.trim().uppercase(Locale.ROOT)
                if (expectedSha.isNotEmpty() && actualSha != expectedSha) {
                    runCatching { partFile.delete() }
                    throw IllegalStateException(
                        tr(
                            "Verificación SHA-256 fallida: descarga corrupta. Vuelve a intentarlo.",
                            "SHA-256 verification failed: corrupted download. Please try again.",
                            "SHA-256-Prüfung fehlgeschlagen: Download beschädigt. Bitte erneut versuchen.",
                            "Verifica SHA-256 non riuscita: download corrotto. Riprova.",
                            "Falha na verificação SHA-256: transferência corrompida. Tenta novamente.",
                        ),
                    )
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                val prefs = CompanionPrefs(appCtx)
                prefs.pendingWhatsNewVersion = release.cleanVersion
                prefs.pendingWhatsNewTitle = release.title
                prefs.pendingWhatsNewNotes = release.changelogMd
                finalFile
            }
            mainHandler.post { onDone(res) }
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    fun openUnknownSourcesSetting(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun launchSystemInstaller(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun consumeWhatsNewIfJustUpdated(context: Context): WhatsNew? {
        val appCtx = context.applicationContext
        val prefs = CompanionPrefs(appCtx)
        val currentCode = installedVersionCode(appCtx)
        if (currentCode <= 0L) return null
        val lastSeen = prefs.lastSeenVersionCode
        if (lastSeen == 0L) {
            prefs.lastSeenVersionCode = currentCode
            return null
        }
        if (currentCode > lastSeen) {
            prefs.lastSeenVersionCode = currentCode
            val installedVer = cleanVersion(installedVersionName(appCtx))
            val pendingVer = cleanVersion(prefs.pendingWhatsNewVersion)
            val notes = prefs.pendingWhatsNewNotes
            val title = prefs.pendingWhatsNewTitle
            prefs.pendingWhatsNewVersion = ""
            prefs.pendingWhatsNewTitle = ""
            prefs.pendingWhatsNewNotes = ""
            if (notes.isNotBlank() && (pendingVer.isBlank() || pendingVer == installedVer)) {
                return WhatsNew(
                    version = installedVer.ifBlank { pendingVer },
                    title = title.ifBlank { "Qonecta Companion v$installedVer" },
                    notes = notes,
                )
            }
        }
        return null
    }
}
