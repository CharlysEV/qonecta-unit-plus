package com.headqlink.unit.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.util.LruCache
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * The driver's photo for each paired phone on the home screen (one per Bluetooth address).
 *
 * The picture is chosen by the driver from a file on the car (USB stick, Downloads…), cut to a
 * square, made small and kept only inside the app. Nothing is sent anywhere.
 */
object DriverPhotos {

    private const val DIR = "driver_photos"
    private const val STORED_PX = 384

    private val cache = LruCache<String, Bitmap>(12)

    /** Grows every time a photo changes (the home rebuilds its phone cards). */
    @Volatile
    var revision: Int = 0
        private set

    internal fun keyOf(address: String): String =
        address.uppercase().filter { it.isLetterOrDigit() }.ifBlank { "unknown" }

    private fun file(context: Context, address: String): File =
        File(File(context.applicationContext.filesDir, DIR), "${keyOf(address)}.jpg")

    fun has(context: Context, address: String?): Boolean =
        !address.isNullOrBlank() && file(context, address).isFile

    /** Copies the picture at [uri] as the photo of the phone [address]. Runs on a worker thread. */
    fun import(context: Context, address: String, uri: Uri): Boolean = runCatching {
        val source = ImageDecoder.createSource(context.applicationContext.contentResolver, uri)
        // ImageDecoder follows the EXIF rotation of phone photos and lets us decode it small.
        val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val shortSide = min(info.size.width, info.size.height).coerceAtLeast(1)
            val factor = (shortSide / STORED_PX).coerceAtLeast(1)
            if (factor > 1) decoder.setTargetSampleSize(factor)
        }
        val square = centerSquare(decoded, STORED_PX)
        if (square !== decoded) decoded.recycle()
        val out = file(context, address)
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { square.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        square.recycle()
        forgetCached(address)
        revision++
        AppLog.i("[DriverPhotos] photo saved for a paired phone")
        true
    }.getOrElse {
        AppLog.w("[DriverPhotos] could not import the picture: ${it.message}")
        false
    }

    fun remove(context: Context, address: String) {
        runCatching { file(context, address).delete() }
        forgetCached(address)
        revision++
    }

    private fun forgetCached(address: String) {
        val prefix = keyOf(address) + "@"
        for (k in cache.snapshot().keys) if (k.startsWith(prefix)) cache.remove(k)
    }

    /** The photo as a circle of [sizePx], or null when this phone has none. */
    fun circle(context: Context, address: String?, sizePx: Int): Bitmap? {
        if (address.isNullOrBlank() || sizePx <= 0) return null
        val key = "${keyOf(address)}@$sizePx"
        cache.get(key)?.let { return it }
        val f = file(context, address)
        if (!f.isFile) return null
        val src = runCatching { android.graphics.BitmapFactory.decodeFile(f.absolutePath) }.getOrNull() ?: return null
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            val scale = sizePx.toFloat() / min(src.width, src.height)
            setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate((sizePx - src.width * scale) / 2f, (sizePx - src.height * scale) / 2f)
            })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(out).drawCircle(sizePx / 2f, sizePx / 2f, sizePx / 2f, paint)
        src.recycle()
        cache.put(key, out)
        return out
    }

    private fun centerSquare(src: Bitmap, targetPx: Int): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val cropped = Bitmap.createBitmap(src, x, y, side, side)
        val size = min(targetPx, max(side, 1))
        if (cropped.width == size) return cropped
        val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
        if (scaled !== cropped && cropped !== src) cropped.recycle()
        return scaled
    }
}
