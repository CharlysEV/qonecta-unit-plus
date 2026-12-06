package com.headqlink.unit.companion

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.headqlink.unit.bridge.BridgeMessage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Car lab on the phone: runs the car probe / camera list / parked snapshot on Qonecta Unit over the
 * bridge, keeps the latest results (photos in `files/carlab/`), shows them live to whoever listens
 * and, in lab builds, forwards them to the developer's PC over Tailscale.
 */
object CarLab {

    private const val MAX_PHOTOS = 30

    data class Entry(
        val atMs: Long,
        val result: BridgeMessage.LabResult,
        val photo: File?,
    )

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val listeners = CopyOnWriteArrayList<(Entry) -> Unit>()

    @Volatile
    var last: Entry? = null
        private set

    fun addListener(l: (Entry) -> Unit) {
        listeners += l
    }

    fun removeListener(l: (Entry) -> Unit) {
        listeners -= l
    }

    /** Sends [cmd] to the car on a background thread; [onDone] runs on the main thread. */
    fun run(context: Context, cmd: String, arg: String = "", onDone: (Entry?) -> Unit) {
        val app = context.applicationContext
        val timeout = if (cmd == BridgeMessage.LabCommand.PROBE) 60_000L else 30_000L
        thread(name = "carlab-$cmd", isDaemon = true) {
            val res = runCatching { BridgeService.labCommand(cmd, arg, timeout) }.getOrNull()
            val entry = res?.let { onResult(app, it, notify = false) }
            mainHandler.post { onDone(entry) }
        }
    }

    /** Stores a result (from a request or sent by the car on its own) and tells the listeners. */
    fun onResult(context: Context, r: BridgeMessage.LabResult, notify: Boolean = true): Entry {
        val app = context.applicationContext
        val photo = if (r.jpegBase64.isNotEmpty()) savePhoto(app, r) else null
        val entry = Entry(System.currentTimeMillis(), r, photo)
        last = entry
        CompanionLogStore.appendSessionEvent(
            app,
            "CarLab ${r.cmd} ok=${r.ok} ${if (r.fromCar) "(desde el coche)" else ""} ${photo?.name.orEmpty()}".trim(),
        )
        TailscaleLabLogger.pushLabAsync(app, r)
        if (notify) mainHandler.post { listeners.forEach { runCatching { it(entry) } } }
        return entry
    }

    private fun savePhoto(context: Context, r: BridgeMessage.LabResult): File? = runCatching {
        val bytes = Base64.decode(r.jpegBase64, Base64.DEFAULT)
        val dir = File(context.filesDir, "carlab").apply { mkdirs() }
        val cam = Regex("\"camera\"\\s*:\\s*\"([^\"]*)\"").find(r.data)?.groupValues?.get(1).orEmpty()
            .replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = File(dir, "cam${cam.ifBlank { "x" }}_$stamp.jpg")
        f.writeBytes(bytes)
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(MAX_PHOTOS)?.forEach { it.delete() }
        f
    }.getOrNull()
}
