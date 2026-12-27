package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Lab only: which of the car's own programs could be the one scanning for Wi-Fi every 10 s.
 *
 * Android does not tell a normal app who asked for a scan. But asking needs CHANGE_WIFI_STATE and a call to
 * `startScan`, and both can be read from an installed program without running or changing anything. Logs package
 * names only, once per process, on a background thread at the lowest priority.
 */
object WifiScanCallers {
    private const val PERMISSION = "android.permission.CHANGE_WIFI_STATE"
    @Volatile private var done = false

    fun logOnce(context: Context) {
        if (done) return
        done = true
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
            // Not while the session is starting.
            runCatching { Thread.sleep(60_000L) }
            runCatching { log(context) }.onFailure { AppLog.w("WifiScanCallers: failed (${it.javaClass.simpleName})") }
        }, "QU-WifiScanCallers").apply { isDaemon = true }.start()
    }

    @Suppress("DEPRECATION")
    private fun log(context: Context) {
        val able = context.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            .filter { it.packageName != context.packageName && it.requestedPermissions?.contains(PERMISSION) == true }
        val yes = ArrayList<String>(); val no = ArrayList<String>(); val unknown = ArrayList<String>()
        for (p in able) {
            val app = p.applicationInfo ?: continue
            val name = p.packageName + if (app.flags and ApplicationInfo.FLAG_SYSTEM == 0) " (installed)" else ""
            when (runCatching { callsStartScan(app.sourceDir) }.getOrNull()) {
                true -> yes += name
                false -> no += name
                null -> unknown += name
            }
        }
        AppLog.i("WifiScanCallers: ${able.size} programs may scan; with startScan in their code: ${yes.ifEmpty { listOf("none") }.joinToString(", ")}")
        AppLog.i("WifiScanCallers: without it: ${no.joinToString(", ")}; code not readable: ${unknown.joinToString(", ")}")
    }

    /** Null when the package carries no code of its own (stripped into the system image). */
    private fun callsStartScan(apk: String): Boolean? = ZipFile(apk).use { zip ->
        val dex = zip.entries().asSequence().filter { it.name.startsWith("classes") && it.name.endsWith(".dex") }.toList()
        if (dex.isEmpty()) null else dex.any { e -> zip.getInputStream(e).use { contains(it, NEEDLE) } }
    }

    /** Dex strings are stored with their length before and a zero after: this matches the whole name only. */
    private val NEEDLE = byteArrayOf(9) + "startScan".toByteArray() + byteArrayOf(0)

    internal fun contains(input: InputStream, needle: ByteArray): Boolean {
        val buf = ByteArray(64 * 1024 + needle.size)
        var kept = 0
        while (true) {
            val n = input.read(buf, kept, buf.size - kept)
            if (n <= 0) return false
            val end = kept + n
            outer@ for (i in 0..end - needle.size) {
                for (j in needle.indices) if (buf[i + j] != needle[j]) continue@outer
                return true
            }
            kept = minOf(needle.size - 1, end)
            System.arraycopy(buf, end - kept, buf, 0, kept)
        }
    }
}
