package com.headqlink.unit.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import com.headqlink.unit.companion.CompanionI18n.tr
import java.io.File
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * «Mi foto» (11-12, a raíz del #155): cada conductor puede poner una foto de su propio coche, tal y como lo tiene, en
 * lugar de la foto oficial o del 3D. Se hace con la cámara o se elige de la galería; se recorta al centro en apaisado
 * (16:9, como las fotos oficiales) y se guarda solo en el móvil. Por el puente va también a Qonecta Unit+, que la
 * enseña en el estado del coche. No se sube a ningún sitio.
 */
object OwnCarPhoto {
    const val REQ_PICK = 4201
    const val REQ_CAPTURE = 4202
    const val REQ_CAMERA_PERM = 4203
    const val ASPECT = 16f / 9f
    const val MAX_W = 1280
    private const val MAX_DECODE_SIDE = 2560
    private const val FILE = "own_car_photo.webp"
    private const val CAPTURE = "own_car_capture.jpg"
    private const val TAG = "OwnCarPhoto"

    /** Puro: el recorte centrado de una imagen w×h a la proporción [aspect] → [x, y, ancho, alto]. */
    fun cropRect(w: Int, h: Int, aspect: Float = ASPECT): IntArray {
        if (w <= 0 || h <= 0) return intArrayOf(0, 0, maxOf(w, 0), maxOf(h, 0))
        return if (w.toFloat() / h > aspect) {
            val cw = (h * aspect).roundToInt().coerceIn(1, w)
            intArrayOf((w - cw) / 2, 0, cw, h)
        } else {
            val ch = (w / aspect).roundToInt().coerceIn(1, h)
            intArrayOf(0, (h - ch) / 2, w, ch)
        }
    }

    /** Puro: el submuestreo (potencia de 2) para que el lado mayor no pase de [maxSide]. */
    fun sampleFor(w: Int, h: Int, maxSide: Int = MAX_DECODE_SIDE): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= maxSide) s *= 2
        return s
    }

    fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, FILE)

    fun exists(ctx: Context): Boolean = file(ctx).let { it.isFile && it.length() > 0 }

    /** ¿Se enseña la foto propia? (elegida y guardada). */
    fun inUse(ctx: Context): Boolean = CompanionPrefs(ctx).useOwnCarPhoto && exists(ctx)

    @Volatile private var cache: Pair<Long, Bitmap>? = null

    fun load(ctx: Context): Bitmap? {
        val f = file(ctx)
        if (!f.isFile) return null
        val stamp = f.lastModified() * 31 + f.length()
        cache?.let { if (it.first == stamp) return it.second }
        val b = runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() ?: return null
        cache = stamp to b
        return b
    }

    /** El menú: hacer la foto, elegirla de la galería o quitarla. */
    fun showMenu(activity: Activity, onRefresh: () -> Unit) {
        val has = exists(activity)
        val items = mutableListOf(
            tr("📸 Hacer una foto", "📸 Take a photo", "📸 Foto aufnehmen", "📸 Scatta una foto", "📸 Tirar uma foto", "📸 拍照"),
            tr("🖼️ Elegir de la galería", "🖼️ Choose from gallery", "🖼️ Aus der Galerie wählen", "🖼️ Scegli dalla galleria", "🖼️ Escolher da galeria", "🖼️ 从相册选择"),
        )
        if (has) items += tr("🗑️ Quitar mi foto", "🗑️ Remove my photo", "🗑️ Mein Foto entfernen", "🗑️ Rimuovi la mia foto", "🗑️ Remover a minha foto", "🗑️ 删除我的照片")
        AlertDialog.Builder(activity)
            .setTitle(tr("La foto de tu coche", "Your car's photo", "Foto deines Autos", "La foto della tua auto", "A foto do teu carro", "你的车辆照片"))
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> capture(activity)
                    1 -> pick(activity)
                    2 -> remove(activity, onRefresh)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        Toast.makeText(
            activity,
            tr(
                "Mejor en horizontal y con el coche en el centro: se recorta en apaisado.",
                "Best taken landscape with the car in the middle: it is cropped to widescreen.",
                "Am besten quer und mit dem Auto in der Mitte: es wird im Querformat zugeschnitten.",
                "Meglio in orizzontale e con l'auto al centro: viene ritagliata in panoramico.",
                "De preferência na horizontal e com o carro ao centro: é recortada em panorâmico.",
                "最好横向拍摄并让车辆居中：照片会被裁成宽屏。",
            ),
            Toast.LENGTH_LONG,
        ).show()
    }

    fun pick(activity: Activity) {
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        runCatching { activity.startActivityForResult(i, REQ_PICK) }.onFailure { noApp(activity) }
    }

    fun capture(activity: Activity) {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA_PERM)
            return
        }
        runCatching {
            val f = File(activity.cacheDir, CAPTURE)
            f.delete()
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", f)
            val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivityForResult(i, REQ_CAPTURE)
        }.onFailure { noApp(activity) }
    }

    /** Desde MainActivity.onRequestPermissionsResult: con el permiso concedido, abre la cámara. */
    fun onPermission(activity: Activity, requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_CAMERA_PERM) return false
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) capture(activity)
        return true
    }

    /** Desde MainActivity.onActivityResult. true si era nuestro. */
    fun onResult(activity: Activity, requestCode: Int, resultCode: Int, data: Intent?, onRefresh: () -> Unit): Boolean {
        val uri: Uri = when (requestCode) {
            REQ_PICK -> data?.data
            REQ_CAPTURE -> File(activity.cacheDir, CAPTURE).takeIf { it.isFile && it.length() > 0 }
                ?.let { FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", it) }
            else -> return false
        } ?: return true
        if (resultCode != Activity.RESULT_OK) return true
        val app = activity.applicationContext
        val main = Handler(Looper.getMainLooper())
        thread(name = "qonecta-own-car-photo", isDaemon = true) {
            val ok = runCatching { save(app, uri) }.onFailure { Log.w(TAG, "save: ${it.javaClass.simpleName}") }.getOrDefault(false)
            if (requestCode == REQ_CAPTURE) File(app.cacheDir, CAPTURE).delete()
            main.post {
                if (ok) {
                    val p = CompanionPrefs(app)
                    p.useOwnCarPhoto = true
                    p.preferCloudCarPhoto = true
                    BridgeService.pushCarPictureNow(app)
                    com.headqlink.unit.companion.widget.CompanionWidgetUpdater.poke(app)
                } else {
                    Toast.makeText(
                        activity,
                        tr("No se pudo leer la foto", "Could not read the photo", "Foto konnte nicht gelesen werden", "Impossibile leggere la foto", "Não foi possível ler a foto", "无法读取照片"),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                onRefresh()
            }
        }
        return true
    }

    fun remove(ctx: Context, onRefresh: () -> Unit) {
        file(ctx).delete()
        cache = null
        CompanionPrefs(ctx).useOwnCarPhoto = false
        BridgeService.pushCarPictureNow(ctx)
        com.headqlink.unit.companion.widget.CompanionWidgetUpdater.poke(ctx)
        onRefresh()
    }

    /** Lee la imagen (girada según la cámara), la recorta en apaisado, la reduce y la guarda en WebP. */
    private fun save(ctx: Context, uri: Uri): Boolean {
        val src = decodeUpright(ctx, uri) ?: return false
        val r = cropRect(src.width, src.height)
        var bmp = Bitmap.createBitmap(src, r[0], r[1], r[2], r[3])
        if (bmp.width > MAX_W) {
            bmp = Bitmap.createScaledBitmap(bmp, MAX_W, (bmp.height.toLong() * MAX_W / bmp.width).toInt().coerceAtLeast(1), true)
        }
        @Suppress("DEPRECATION")
        val fmt = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val target = file(ctx)
        val tmp = File(target.parentFile, "$FILE.tmp")
        tmp.outputStream().use { if (!bmp.compress(fmt, 88, it)) return false }
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) return false
        }
        cache = null
        Log.i(TAG, "saved ${bmp.width}x${bmp.height} (${target.length() / 1024} KB)")
        return true
    }

    private fun decodeUpright(ctx: Context, uri: Uri): Bitmap? {
        val cr = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder ya aplica el giro EXIF de la cámara.
            return android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(cr, uri)) { d, info, _ ->
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetSampleSize(sampleFor(info.size.width, info.size.height))
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight) }
        val raw = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val deg = runCatching {
            cr.openInputStream(uri)?.use {
                when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            }
        }.getOrNull() ?: 0f
        if (deg == 0f) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(deg) }, true)
    }

    private fun noApp(activity: Activity) {
        Toast.makeText(
            activity,
            tr("No hay ninguna app para eso en este móvil", "No app for that on this phone", "Keine App dafür auf diesem Smartphone", "Nessuna app per questo sul telefono", "Não há nenhuma app para isso neste telemóvel", "此手机上没有可用的应用"),
            Toast.LENGTH_LONG,
        ).show()
    }
}
