package com.headqlink.unit.guest

import android.content.Context
import com.andrerinas.openheadunit.R
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Google's services for the guests that need them, in a car that has none: microG, the free stand-in, brought from its
 * own project's releases and kept as two more guests. The files are checked against the ones this was tried with.
 */
internal object GuestGoogle {
    const val SERVICES = "com.google.android.gms"
    const val STORE = "com.android.vending"
    private const val RELEASE = "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/"

    private class Piece(val pkg: String, val file: String, val sha256: String)

    private val PIECES = listOf(
        Piece(STORE, "com.android.vending-85222538.apk", "8d4cd000ea32321e6a26f5aa81781d38f9a245420a46061122564b7d284fc82e"),
        Piece(SERVICES, "com.google.android.gms-252432038.apk", "9538d04e2a9dec0d4bc6bf1fdc6f10fa1d538633b5c2bef828f4225ab3fe2390"),
    )

    fun ready(ctx: Context): Boolean = PIECES.all { GuestStore.find(ctx, it.pkg) != null }
    fun isPiece(pkg: String): Boolean = PIECES.any { it.pkg == pkg }

    /** Brings and keeps both. Off the main thread; [progress] says how far, 0..100. */
    fun add(ctx: Context, progress: (Int) -> Unit) {
        for ((i, piece) in PIECES.withIndex()) {
            val file = File(ctx.cacheDir, "google-$i.apk")
            try {
                download(ctx, URL(RELEASE + piece.file), file, piece.sha256) { if (i == PIECES.lastIndex) progress(it) }
                file.inputStream().use { GuestStore.importApk(ctx, it) }
            } finally {
                file.delete()
            }
        }
    }

    internal fun download(ctx: Context, from: URL, to: File, sha256: String, progress: (Int) -> Unit) {
        val connection = (from.openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000 }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            if (connection.responseCode != 200) throw java.io.IOException(ctx.qg(R.string.qg_dl_status, connection.responseCode))
            val total = connection.contentLengthLong.coerceAtLeast(1)
            var done = 0L
            var said = -1
            connection.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        done += n
                        val percent = (done * 100 / total).toInt()
                        if (percent != said) { said = percent; progress(percent) }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) throw java.io.IOException(ctx.qg(R.string.qg_dl_bad))
    }
}
