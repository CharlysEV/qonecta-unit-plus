package com.headqlink.unit.companion.cloud

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Descarga acotada, caché por VIN y composición por capas de la imagen oficial de Leapmotor
 * (`/carownerservice/oversea/vehicle/v1/carpicture/key` + `/carpicture/package`, siguiendo
 * `mate_cloud_image.py` / `api_v2_bridge.py` de `ProtossBlaster/leapmotor-mate`, AGPL-3.0, y `LPB10`, GPL-3.0),
 * con respaldo directo al PNG `shareBindUrl` y a fotos locales empaquetadas por modelo.
 */
internal object CarCloudImageStore {

    private const val DIR_NAME = "carcloud"
    private const val MAX_ZIP_BYTES = 32 * 1024 * 1024
    private const val MAX_ENTRIES = 2000
    private const val MAX_LAYER_PIXELS = 32_000_000L
    private const val MAX_CACHE_BITMAPS = 4

    private val DENSITIES = listOf("xxxhdpi", "xxhdpi", "xhdpi", "hdpi", "mdpi")
    private val LAYER_REGEX = Regex("^carpic_[a-z0-9_]+\\.png$")
    private val SUPPORTED_MODELS = setOf("c10", "b10", "b05", "b03x", "t03", "c16")
    private val memCache = object : LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > MAX_CACHE_BITMAPS
    }
    private val bundledCache = LinkedHashMap<String, Bitmap>(6)
    private val lock = Any()

    fun getCachedBitmapIfReady(vin: String, data: CompanionCloud.CarData?): Bitmap? {
        if (vin.isBlank()) return null
        val key = "$vin|${stateKey(data)}"
        synchronized(lock) {
            return memCache[key]?.takeIf { !it.isRecycled }
        }
    }

    fun clearMemoryCache() {
        synchronized(lock) {
            memCache.clear()
        }
    }

    fun clearCacheForVin(ctx: Context, vin: String) {
        if (vin.isBlank()) return
        synchronized(lock) {
            val prefix = "$vin|"
            val it = memCache.keys.iterator()
            while (it.hasNext()) {
                if (it.next().startsWith(prefix)) it.remove()
            }
        }
        runCatching { zipFileForVin(ctx, vin).delete() }
        runCatching { pngFileForVin(ctx, vin).delete() }
    }

    /**
     * Credits for the bundled model photos: real photos from Wikimedia Commons, used under their
     * licences (CC BY-SA 4.0 needs the author and licence shown next to the photo).
     */
    private val BUNDLED_PHOTO_CREDITS = mapOf(
        "c10" to "Alexander Migl · CC BY-SA 4.0",
        "b10" to "Alexander-93 · CC BY-SA 4.0",
        "b05" to "Alexander Migl · CC BY-SA 4.0",
        "b03x" to "Alexander Migl · CC BY-SA 4.0",
        "t03" to "Alexander Migl · CC BY-SA 4.0",
        "c16" to "Quzhouliulian · CC0",
    )

    /** "Author · licence · Wikimedia Commons" for the bundled photo of [modelKey]. */
    fun bundledPhotoCredit(modelKey: String): String {
        val clean = modelKey.trim().lowercase(Locale.ROOT).let { if (it in SUPPORTED_MODELS) it else "c10" }
        return (BUNDLED_PHOTO_CREDITS[clean] ?: return "") + " · Wikimedia Commons"
    }

    fun loadBundledModelPhoto(ctx: Context, modelKey: String): Bitmap? {
        val clean = modelKey.trim().lowercase(Locale.ROOT).let {
            if (it in SUPPORTED_MODELS) it else "c10"
        }
        synchronized(lock) {
            bundledCache[clean]?.let { if (!it.isRecycled) return it }
        }
        val bmp = runCatching {
            ctx.applicationContext.assets.open("car_photos/$clean.webp").use { input ->
                BitmapFactory.decodeStream(input)
            }
        }.getOrNull() ?: return null
        synchronized(lock) {
            bundledCache[clean] = bmp
        }
        return bmp
    }

    fun getOrFetchBitmap(ctx: Context, vin: String, data: CompanionCloud.CarData?): Bitmap? {
        if (vin.isBlank()) return null
        val sKey = stateKey(data)
        val cacheKey = "$vin|$sKey"
        synchronized(lock) {
            memCache[cacheKey]?.let { if (!it.isRecycled) return it }
        }

        val zipFile = zipFileForVin(ctx, vin)
        if (zipFile.isFile && zipFile.length() > 1024L) {
            val bytes = runCatching { zipFile.readBytes() }.getOrNull()
            if (bytes != null && isZipHeader(bytes)) {
                val composed = runCatching {
                    val layers = decodeLayerArchive(bytes) ?: return@runCatching null
                    compositeLayers(layers, data)
                }.getOrNull()
                if (composed != null) {
                    synchronized(lock) { memCache[cacheKey] = composed }
                    return composed
                }
            }
            // Si había un archivo corrupto o un PNG guardado erróneamente como .zip, lo limpiamos.
            runCatching { zipFile.delete() }
        }

        val pngFile = pngFileForVin(ctx, vin)
        if (pngFile.isFile && pngFile.length() > 1024L) {
            val cachedPng = runCatching {
                decodeDirectBitmap(pngFile.readBytes())
            }.getOrNull()
            if (cachedPng != null) {
                synchronized(lock) { memCache[cacheKey] = cachedPng }
                return cachedPng
            }
            runCatching { pngFile.delete() }
        }

        val info = runCatching { CarCloudSession.carPictureInfo(ctx) }
            .onFailure { L.w("carpicture/key error: ${Http.safeError(it)}") }
            .getOrNull() ?: return null

        if (info.key.isNotBlank()) {
            val pkgBytes = runCatching { CarCloudSession.carPicturePackage(ctx, info.key) }
                .onFailure { L.w("carpicture/package error: ${Http.safeError(it)}") }
                .getOrNull()
            if (pkgBytes != null && isZipHeader(pkgBytes)) {
                val composed = runCatching {
                    val layers = decodeLayerArchive(pkgBytes) ?: return@runCatching null
                    compositeLayers(layers, data)
                }.getOrNull()
                if (composed != null) {
                    writeBytesAtomically(zipFile, pkgBytes)
                    synchronized(lock) { memCache[cacheKey] = composed }
                    return composed
                }
            }
        }

        val signedUrl = info.shareBindUrl
        if (signedUrl.startsWith("https://", ignoreCase = true)) {
            val directBytes = downloadBytes(signedUrl)
            if (directBytes != null && directBytes.size > 1024) {
                if (isZipHeader(directBytes)) {
                    val composed = runCatching {
                        val layers = decodeLayerArchive(directBytes) ?: return@runCatching null
                        compositeLayers(layers, data)
                    }.getOrNull()
                    if (composed != null) {
                        writeBytesAtomically(zipFile, directBytes)
                        synchronized(lock) { memCache[cacheKey] = composed }
                        return composed
                    }
                } else {
                    val directBmp = decodeDirectBitmap(directBytes)
                    if (directBmp != null) {
                        writeBytesAtomically(pngFile, directBytes)
                        synchronized(lock) { memCache[cacheKey] = directBmp }
                        return directBmp
                    }
                }
            }
        }
        return null
    }

    private fun isZipHeader(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    private fun decodeDirectBitmap(bytes: ByteArray): Bitmap? {
        if (bytes.size > MAX_ZIP_BYTES) return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        if (bmp.width <= 0 || bmp.height <= 0 || bmp.width.toLong() * bmp.height.toLong() > MAX_LAYER_PIXELS) {
            bmp.recycle()
            return null
        }
        return bmp
    }

    private fun writeBytesAtomically(target: File, data: ByteArray) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { it.write(data) }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }

    private fun stateKey(data: CompanionCloud.CarData?): String {
        if (data == null) return "closed"
        val doors = (0..3).joinToString("") { if (data.doorsOpen.getOrNull(it) == true) "1" else "0" }
        val boot = if (data.bootOpen == true) "1" else "0"
        val winFl = if (data.windowsOpen.getOrNull(0) == true) "1" else "0"
        val winRl = if (data.windowsOpen.getOrNull(2) == true) "1" else "0"
        val plug = if (data.pluggedIn) "1" else "0"
        return "$doors$boot$winFl$winRl$plug"
    }

    private fun vinHashTag(ctx: Context, vin: String): Pair<File, String> {
        val baseDir = if (Build.VERSION.SDK_INT >= 21) ctx.noBackupFilesDir else ctx.filesDir
        val dir = File(baseDir, DIR_NAME).apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256").digest(vin.toByteArray(Charsets.UTF_8))
        val tag = digest.take(8).joinToString("") { "%02x".format(Locale.ROOT, it) }
        return dir to tag
    }

    private fun zipFileForVin(ctx: Context, vin: String): File {
        val (dir, tag) = vinHashTag(ctx, vin)
        return File(dir, "carpic_$tag.zip")
    }

    private fun pngFileForVin(ctx: Context, vin: String): File {
        val (dir, tag) = vinHashTag(ctx, vin)
        return File(dir, "carpic_$tag.png")
    }

    private fun downloadBytes(urlString: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) {
                L.w("carpicture download HTTP ${conn.responseCode}")
                return null
            }
            val total = conn.contentLengthLong
            if (total > MAX_ZIP_BYTES) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16_384)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    if (out.size() + n > MAX_ZIP_BYTES) return null
                    out.write(buf, 0, n)
                }
                val bytes = out.toByteArray()
                if (bytes.size < 1024) null else bytes
            }
        } catch (t: Throwable) {
            L.w("carpicture download error: ${Http.safeError(t)}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeLayerArchive(zipBytes: ByteArray): Map<String, Bitmap>? {
        if (zipBytes.size > MAX_ZIP_BYTES) return null

        val allEntries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var count = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                count++
                if (count > MAX_ENTRIES) return null
                if (!entry.isDirectory && entry.name.endsWith(".png")) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        if (out.size() + n > 12 * 1024 * 1024) break
                        out.write(buf, 0, n)
                    }
                    allEntries[entry.name] = out.toByteArray()
                }
                zis.closeEntry()
            }
        }

        val prefix = DENSITIES
            .map { "android/$it/" }
            .firstOrNull { allEntries.containsKey("${it}carpic_body.png") }
            ?: return null

        val images = LinkedHashMap<String, Bitmap>()
        var pixels = 0L
        for ((fullName, data) in allEntries) {
            if (!fullName.startsWith(prefix)) continue
            val shortName = fullName.removePrefix(prefix)
            if (!LAYER_REGEX.matches(shortName) || images.containsKey(shortName)) continue
            val bmp = BitmapFactory.decodeByteArray(data, 0, data.size) ?: continue
            if (bmp.width <= 0 || bmp.height <= 0 || bmp.width > 4096 || bmp.height > 4096) {
                bmp.recycle()
                continue
            }
            pixels += bmp.width.toLong() * bmp.height.toLong()
            if (pixels > MAX_LAYER_PIXELS) {
                bmp.recycle()
                break
            }
            images[shortName] = bmp
        }
        return if (images.containsKey("carpic_body.png")) images else null
    }

    private fun compositeLayers(images: Map<String, Bitmap>, data: CompanionCloud.CarData?): Bitmap {
        val body = images["carpic_body.png"]!!
        val w = body.width
        val h = body.height
        val dst = Rect(0, 0, w, h)

        val flDoor = data?.doorsOpen?.getOrNull(0) == true
        val frDoor = data?.doorsOpen?.getOrNull(1) == true
        val rlDoor = data?.doorsOpen?.getOrNull(2) == true
        val rrDoor = data?.doorsOpen?.getOrNull(3) == true
        val boot = data?.bootOpen == true
        val plugged = data?.pluggedIn == true
        val flWinOpen = data?.windowsOpen?.getOrNull(0) == true
        val rlWinOpen = data?.windowsOpen?.getOrNull(2) == true

        val layers = ArrayList<String>(14)
        layers.add(if (frDoor) "carpic_rightfront_open.png" else "carpic_rightfront_close.png")
        layers.add(if (rrDoor) "carpic_rightbehind_open.png" else "carpic_rightbehind_close.png")
        layers.add(if (boot) "carpic_tailgate_open.png" else "carpic_tailgate_close.png")
        layers.add("carpic_body.png")
        layers.add(if (flDoor) "carpic_leftfront_open.png" else "carpic_leftfront_close.png")
        layers.add(if (rlDoor) "carpic_leftbehind_open.png" else "carpic_leftbehind_close.png")
        layers.add(if (plugged) "carpic_charge_open.png" else "carpic_charge_close.png")
        layers.add("carpic_hood_close.png")
        if (!flWinOpen) layers.add("carpic_leftfront_window_close.png")
        if (!rlWinOpen) layers.add("carpic_leftbehind_window_close.png")
        if (plugged) layers.add("carpic_charge1.png")

        val closedPanels = setOf(
            "carpic_body.png",
            "carpic_leftfront_close.png",
            "carpic_leftbehind_close.png",
            "carpic_rightfront_close.png",
            "carpic_rightbehind_close.png",
            "carpic_tailgate_close.png",
            "carpic_hood_close.png",
            "carpic_leftfront_window_close.png",
            "carpic_leftbehind_window_close.png",
        )

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val triSum = images["carpic_for_tripsum.png"]
        val allPanelsClosed = closedPanels.all { it in layers }

        val drawList = if (triSum != null && allPanelsClosed) {
            canvas.drawBitmap(triSum, null, dst, null)
            layers.filterNot { it in closedPanels }
        } else {
            layers
        }

        for (name in drawList) {
            val layer = images[name] ?: continue
            if (layer.width == w && layer.height == h) {
                canvas.drawBitmap(layer, 0f, 0f, null)
            } else {
                canvas.drawBitmap(layer, null, dst, null)
            }
        }
        return out
    }
}
