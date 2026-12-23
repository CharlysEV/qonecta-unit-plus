package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

/**
 * The car's exact model and its official Leapmotor picture, for the «Car status» card: owners of a B05, B10… saw the
 * C10 in 3D. The Companion sends both over the bridge (the picture is the cloud's own, in the car's colour and with
 * its doors/windows/boot as they are); the Unit's direct cloud gives the model. Without the official picture, a
 * bundled photo of the model (Wikimedia Commons, credited on screen). The C10 keeps the 3D unless the driver asks
 * for the photo.
 */
object CarPhotoStore {
    const val MAX_PHOTO_BYTES = 3 * 1024 * 1024
    private const val MAX_SIDE_PX = 2048
    private const val DIR = "car_photo"
    private const val PHOTO = "photo.bin"
    private const val MODEL = "model.txt"
    /** Marca: la foto guardada es la del propio conductor («Mía» en Companion), no la oficial. */
    private const val OWN = "own.flag"

    private val MODELS = listOf("b03x", "b05", "b10", "c10", "c16", "t03")
    private val CREDITS = mapOf(
        "c10" to "Alexander Migl · CC BY-SA 4.0",
        "b10" to "Alexander-93 · CC BY-SA 4.0",
        "b05" to "Alexander Migl · CC BY-SA 4.0",
        "b03x" to "Alexander Migl · CC BY-SA 4.0",
        "t03" to "Alexander Migl · CC BY-SA 4.0",
        "c16" to "Quzhouliulian · CC0",
    )

    data class State(val modelKey: String = "", val cloudPhoto: Bitmap? = null, val version: Long = 0L, val own: Boolean = false)

    private val _state = MutableStateFlow(State())
    val stateFlow: StateFlow<State> = _state.asStateFlow()
    @Volatile private var loaded = false
    private val bundled = HashMap<String, Bitmap?>()

    /** «B10», «b10 pro», «C10 REEV», «B03X» → b10 / c10 / b03x…; anything else → "". */
    fun normalize(carType: String?): String {
        val t = carType?.trim()?.lowercase(Locale.ROOT)?.replace(" ", "") ?: return ""
        return MODELS.firstOrNull { t.startsWith(it) } ?: if (t.startsWith("b03")) "b03x" else ""
    }

    /** The model to draw: the exact one from the cloud, else the profile's family (C10 by default). */
    fun familyFor(modelKey: String, profileFamily: String): String =
        modelKey.ifBlank { normalize(profileFamily).ifBlank { "c10" } }

    /** Photo instead of the C10 3D: every model but the C10, and the C10 too if the driver prefers it or put their own. */
    /** [ownOffOnC10]: el conductor apagó la foto en los ajustes del coche; su foto propia ya no tapa el 3D del C10 (#209). */
    fun usePhoto(family: String, photoOnC10: Boolean, own: Boolean = false, ownOffOnC10: Boolean = false): Boolean =
        family != "c10" || photoOnC10 || (own && !ownOffOnC10)

    const val PAINT_BLACK = "black"

    /** Models whose bundled photo also comes in black: the same picture with the body repainted (CC BY-SA allows it). */
    fun hasBlackPhoto(family: String): Boolean = family == "b10"

    /** Asset name of the bundled photo in the chosen paint. */
    fun photoName(family: String, paint: String): String =
        if (paint == PAINT_BLACK && hasBlackPhoto(family)) "${family}_black" else family

    /** The licence asks to say when the picture was changed. */
    fun credit(family: String, paint: String = ""): String {
        val base = CREDITS[family]?.let { "$it · Wikimedia Commons" } ?: return ""
        return if (photoName(family, paint) != family) "$base · colour modified" else base
    }

    fun state(ctx: Context): State {
        ensureLoaded(ctx)
        return _state.value
    }

    fun setModel(ctx: Context, carType: String?) {
        val key = normalize(carType)
        if (key.isEmpty()) return
        ensureLoaded(ctx)
        val cur = _state.value
        if (cur.modelKey == key) return
        runCatching { File(dir(ctx), MODEL).writeText(key) }
        _state.value = cur.copy(modelKey = key, version = cur.version + 1)
        AppLog.i("[CarPhoto] model=$key")
    }

    /** The Companion removed the driver's own photo and has no official one: back to the bundled photo / 3D. */
    fun clearOwn(ctx: Context) {
        ensureLoaded(ctx)
        val cur = _state.value
        if (!cur.own) return
        val d = dir(ctx)
        runCatching { File(d, PHOTO).delete() }
        runCatching { File(d, OWN).delete() }
        _state.value = cur.copy(cloudPhoto = null, own = false, version = cur.version + 1)
        AppLog.i("[CarPhoto] own picture removed")
    }

    /** The picture from the Companion (PNG/WebP bytes): the official one, or the driver's own ([own]). */
    fun savePhoto(ctx: Context, carType: String?, bytes: ByteArray, own: Boolean = false) {
        if (bytes.isEmpty() || bytes.size > MAX_PHOTO_BYTES) return
        val bmp = decode(bytes) ?: return
        ensureLoaded(ctx)
        val d = dir(ctx)
        runCatching {
            val tmp = File(d, "$PHOTO.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(File(d, PHOTO))) {
                File(d, PHOTO).writeBytes(bytes)
                tmp.delete()
            }
        }
        runCatching { if (own) File(d, OWN).writeText("1") else File(d, OWN).delete() }
        val key = normalize(carType)
        if (key.isNotEmpty()) runCatching { File(d, MODEL).writeText(key) }
        val cur = _state.value
        _state.value = State(modelKey = key.ifEmpty { cur.modelKey }, cloudPhoto = bmp, version = cur.version + 1, own = own)
        AppLog.i("[CarPhoto] ${if (own) "own" else "official"} picture ${bmp.width}x${bmp.height} (${bytes.size / 1024} KB) model=${_state.value.modelKey}")
    }

    fun bundledPhoto(ctx: Context, family: String, paint: String = ""): Bitmap? = synchronized(bundled) {
        if (family !in MODELS) return null
        val name = photoName(family, paint)
        bundled.getOrPut(name) {
            runCatching { ctx.assets.open("car_photos/$name.webp").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }

    private fun ensureLoaded(ctx: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val d = dir(ctx)
            val model = runCatching { File(d, MODEL).takeIf { it.isFile }?.readText()?.trim() }.getOrNull()
                ?.takeIf { it in MODELS }.orEmpty()
            val photo = runCatching {
                File(d, PHOTO).takeIf { it.isFile && it.length() in 1..MAX_PHOTO_BYTES.toLong() }?.readBytes()?.let { decode(it) }
            }.getOrNull()
            val own = photo != null && File(d, OWN).isFile
            _state.value = State(model, photo, 1L, own)
            loaded = true
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (o.outWidth / sample > MAX_SIDE_PX || o.outHeight / sample > MAX_SIDE_PX) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, DIR).apply { mkdirs() }
}
