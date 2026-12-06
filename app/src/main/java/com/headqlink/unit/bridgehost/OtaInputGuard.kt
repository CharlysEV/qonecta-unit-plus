package com.headqlink.unit.bridgehost

import java.io.File
import java.net.URL

/**
 * Checks on what the phone sends for an APK push before the car touches the disk or the network:
 * file names never leave the OTA folder, and the HTTP pull only goes to the phone on the local network.
 */
object OtaInputGuard {

    private val UNSAFE = Regex("[^a-zA-Z0-9._-]")
    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    /** File name for an incoming APK inside [dir]; null if it would land anywhere else. */
    fun tempFile(dir: File, id: String, fileName: String): File? {
        val safeId = id.replace(UNSAFE, "_").replace("..", "_").take(64).ifBlank { "ota" }
        val safeName = fileName.replace(UNSAFE, "_").replace("..", "_").take(120)
            .ifBlank { "QonectaUnit_update.apk" }
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val f = File(dir, "${safeId}_$safeName")
        val base = dir.canonicalFile
        return f.takeIf { it.canonicalFile.parentFile == base }
    }

    /** Only plain HTTP to a private IPv4 address (the Companion's own server on the car's network). */
    fun isLocalPhoneUrl(url: String): Boolean = runCatching {
        val u = URL(url)
        if (u.protocol != "http" || u.userInfo != null) return false
        val m = IPV4.matchEntire(u.host) ?: return false
        val o = m.groupValues.drop(1).map { it.toInt() }
        if (o.any { it > 255 }) return false
        o[0] == 10 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168)
    }.getOrDefault(false)
}
