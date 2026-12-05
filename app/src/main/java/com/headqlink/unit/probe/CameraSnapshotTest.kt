package com.headqlink.unit.probe

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Prueba de cámara con el coche aparcado: abre UNA cámara, saca UNA foto y la cierra.
 *
 * Salvaguardas:
 * - Solo con el coche en P y parado (o sin datos de marcha/velocidad, avisando).
 * - Si el coche está usando esa cámara (la cámara figura «en uso»), NO se abre.
 * - Tiempo total máximo [MAX_OPEN_MS]: pase lo que pase, la cámara se cierra.
 * - Todo queda en el log con la etiqueta `[CamTest]`.
 *
 * Se llama desde un hilo de fondo (bloquea hasta terminar).
 */
object CameraSnapshotTest {

    const val MAX_OPEN_MS = 4_000L

    /** Fotogramas que se dejan pasar antes de quedarse uno (la exposición se ajusta). */
    const val WARMUP_FRAMES = 2

    /** Ventana de cada intento: con 200 fallos/s, 1 s basta para saber si un formato sirve. */
    const val ATTEMPT_MS = 1_000L

    /** Ancho máximo de la foto: suficiente para ver qué enseña la cámara, sin pedirle 4K. */
    const val MAX_WIDTH = 1920

    /** Ancho máximo en YUV: la vista previa a 720p es la que antes da fotogramas. */
    const val PREVIEW_MAX_WIDTH = 1280

    data class Result(
        val ok: Boolean,
        val message: String,
        val file: File? = null,
        val log: List<String> = emptyList(),
    )

    enum class ParkState { PARKED, MOVING, UNKNOWN }

    /** Puro: aparcado = marcha P (0) y velocidad < 1 km/h. Sin datos del coche: desconocido. */
    fun parkState(gear: Int, speedKmh: Double): ParkState = when {
        !speedKmh.isNaN() && speedKmh >= 1.0 -> ParkState.MOVING
        gear in 1..3 -> ParkState.MOVING
        gear == 0 -> ParkState.PARKED
        else -> ParkState.UNKNOWN
    }

    fun currentParkState(): ParkState {
        val s = SafeLeapBatteryProbe.snapshot.value
        return parkState(s.gear, s.speedKmh)
    }

    /** Puro: el tamaño más grande que no pase de [maxWidth]; si todos pasan, el más pequeño. */
    fun pickSize(sizes: List<Size>, maxWidth: Int = MAX_WIDTH): Size? {
        if (sizes.isEmpty()) return null
        val fitting = sizes.filter { it.width <= maxWidth }
        return (fitting.maxByOrNull { it.width.toLong() * it.height } ?: sizes.minByOrNull { it.width.toLong() * it.height })
    }

    @SuppressLint("MissingPermission")
    fun run(context: Context, cameraId: String, available: Boolean?): Result {
        val log = ArrayList<String>()
        fun note(s: String) {
            log.add(s)
            AppLog.i("[CamTest] $s")
        }
        val app = context.applicationContext
        note("Inicio · cámara $cameraId · estado previo=${when (available) { true -> "libre"; false -> "en uso"; null -> "?" }}")

        val park = currentParkState()
        note("Coche: $park (marcha=${SafeLeapBatteryProbe.snapshot.value.gear}, velocidad=${SafeLeapBatteryProbe.snapshot.value.speedKmh})")
        if (park == ParkState.MOVING) return Result(false, "El coche no está aparcado: no se abre la cámara.", log = log)
        if (available == false) return Result(false, "El coche está usando esta cámara ahora mismo: no la abrimos.", log = log)
        if (app.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            note("Sin permiso de cámara")
            return Result(false, "Falta el permiso de cámara.", log = log)
        }

        val cm = app.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return Result(false, "CameraManager no disponible.", log = log)
        val chars = runCatching { cm.getCameraCharacteristics(cameraId) }.getOrElse {
            note("Sin ficha: ${it.message}")
            return Result(false, "No se pudo leer la ficha de la cámara.", log = log)
        }
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val attempts = buildAttempts(map)
        if (attempts.isEmpty()) {
            note("Sin tamaños de salida")
            return Result(false, "La cámara no ofrece ningún formato que sepamos leer.", log = log)
        }
        note("Intentos: " + attempts.joinToString(" · ") { it.label })

        val thread = HandlerThread("QU-CamTest").apply { start() }
        val handler = Handler(thread.looper)
        val t0 = SystemClock.elapsedRealtime()
        val deadline = t0 + MAX_OPEN_MS
        val opened = CountDownLatch(1)
        val gone = AtomicBoolean(false)
        var device: CameraDevice? = null
        var openError: String? = null

        try {
            cm.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    note("Abierta en ${SystemClock.elapsedRealtime() - t0} ms")
                    opened.countDown()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    device = camera
                    gone.set(true)
                    openError = "La cámara se desconectó (¿la ha reclamado el coche?)"
                    note(openError!!)
                    opened.countDown()
                }

                override fun onError(camera: CameraDevice, code: Int) {
                    device = camera
                    gone.set(true)
                    openError = "Error de cámara $code (${errorName(code)})"
                    note(openError!!)
                    opened.countDown()
                }
            }, handler)
        } catch (e: Exception) {
            openError = "openCamera falló: ${e.javaClass.simpleName}: ${e.message}"
            note(openError!!)
            opened.countDown()
        }

        var photo: ByteArray? = null
        var winner: Attempt? = null
        var winnerFrames = 0
        if (opened.await(MAX_OPEN_MS, TimeUnit.MILLISECONDS) && device != null && !gone.get()) {
            val cam = device!!
            for (a in attempts) {
                val left = deadline - SystemClock.elapsedRealtime()
                if (left < 300 || gone.get()) {
                    note("Sin tiempo para ${a.label}")
                    break
                }
                val r = runAttempt(cam, a, handler, minOf(ATTEMPT_MS, left), t0, ::note)
                if (r.bytes != null) {
                    photo = r.bytes
                    winner = a
                    winnerFrames = r.frames
                    break
                }
            }
        } else if (openError == null) {
            openError = "La cámara no se abrió en ${MAX_OPEN_MS / 1000} s"
            note(openError!!)
        }
        runCatching { device?.close() }
        note("Cámara cerrada a los ${SystemClock.elapsedRealtime() - t0} ms")
        thread.quitSafely()

        val bytes = photo
        if (bytes == null || bytes.isEmpty() || winner == null) {
            val why = openError ?: "Ningún formato dio imagen en ${MAX_OPEN_MS / 1000} s"
            note("Resultado: sin foto · $why")
            return Result(false, why, log = log)
        }
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "camtest").apply { mkdirs() }
        val file = File(dir, "cam${cameraId}_${System.currentTimeMillis()}.jpg")
        runCatching { file.writeBytes(bytes) }.onFailure { note("No se pudo guardar: ${it.message}") }
        note("Resultado: OK con ${winner.label} · ${file.path}")
        return Result(true, "Foto de la cámara $cameraId con ${winner.label} ($winnerFrames fotogramas).", file, log)
    }

    /** Una forma de pedir imagen: formato, tamaño y, para PRIVATE, memoria de GPU. */
    data class Attempt(val label: String, val format: Int, val size: Size)

    private class AttemptResult(val bytes: ByteArray?, val frames: Int)

    /**
     * En el C10 (03/12/2026) YUV 720p abre y prepara sesión, pero TODAS las capturas fallan
     * (motivo 0, imagen capturada, búfer perdido): el sensor captura y no sabe llenar memoria de
     * CPU. Por eso se prueba primero memoria de GPU (lo que usan las vistas previas) y luego JPEG.
     */
    private fun buildAttempts(map: android.hardware.camera2.params.StreamConfigurationMap?): List<Attempt> {
        if (map == null) return emptyList()
        fun sizes(f: Int) = runCatching { map.getOutputSizes(f)?.toList() }.getOrNull().orEmpty()
        val largest = { l: List<Size> -> l.maxByOrNull { it.width.toLong() * it.height } }
        val out = ArrayList<Attempt>()
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val priv = runCatching { map.getOutputSizes(android.graphics.SurfaceTexture::class.java)?.toList() }.getOrNull().orEmpty()
                .ifEmpty { sizes(ImageFormat.PRIVATE) }
            pickSize(priv, PREVIEW_MAX_WIDTH)?.let { out += Attempt("GPU ${it.width}×${it.height}", ImageFormat.PRIVATE, it) }
        }
        val jpeg = sizes(ImageFormat.JPEG)
        largest(jpeg)?.let { out += Attempt("JPEG ${it.width}×${it.height}", ImageFormat.JPEG, it) }
        largest(sizes(ImageFormat.YUV_420_888))?.let { out += Attempt("YUV ${it.width}×${it.height}", ImageFormat.YUV_420_888, it) }
        pickSize(jpeg, MAX_WIDTH)?.let { s ->
            if (out.none { it.format == ImageFormat.JPEG && it.size == s }) out += Attempt("JPEG ${s.width}×${s.height}", ImageFormat.JPEG, s)
        }
        return out
    }

    /** Una sesión con [a] durante como mucho [windowMs]; devuelve la foto si llegó alguna imagen. */
    private fun runAttempt(
        cam: CameraDevice,
        a: Attempt,
        handler: Handler,
        windowMs: Long,
        t0: Long,
        note: (String) -> Unit,
    ): AttemptResult {
        val reader = if (a.format == ImageFormat.PRIVATE && android.os.Build.VERSION.SDK_INT >= 29) {
            ImageReader.newInstance(a.size.width, a.size.height, a.format, 3, android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
        } else {
            ImageReader.newInstance(a.size.width, a.size.height, a.format, 3)
        }
        val done = CountDownLatch(1)
        val frames = java.util.concurrent.atomic.AtomicInteger(0)
        val last = java.util.concurrent.atomic.AtomicReference<ByteArray?>(null)
        val convertError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val completed = java.util.concurrent.atomic.AtomicInteger(0)
        val failed = java.util.concurrent.atomic.AtomicInteger(0)
        val lost = java.util.concurrent.atomic.AtomicInteger(0)
        val firstFailure = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val stopped = AtomicBoolean(false)
        val start = SystemClock.elapsedRealtime()

        reader.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                if (stopped.get()) return@setOnImageAvailableListener
                val n = frames.incrementAndGet()
                val bytes = runCatching {
                    when (a.format) {
                        ImageFormat.JPEG -> jpegBytes(img)
                        ImageFormat.YUV_420_888 -> yuvToJpeg(img)
                        else -> privateToJpeg(img)
                    }
                }.onFailure { convertError.compareAndSet(null, "${it.javaClass.simpleName}: ${it.message}") }.getOrNull()
                if (n == 1) note("  ${a.label}: primer fotograma a los ${SystemClock.elapsedRealtime() - t0} ms${if (bytes == null) " (no se pudo convertir)" else ""}")
                if (bytes != null && bytes.isNotEmpty()) {
                    last.set(bytes)
                    if (n >= WARMUP_FRAMES) done.countDown()
                }
            } finally {
                img.close()
            }
        }, handler)

        val stats = object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(s: CameraCaptureSession, r: CaptureRequest, result: android.hardware.camera2.TotalCaptureResult) {
                completed.incrementAndGet()
            }

            override fun onCaptureFailed(s: CameraCaptureSession, r: CaptureRequest, failure: android.hardware.camera2.CaptureFailure) {
                failed.incrementAndGet()
                firstFailure.compareAndSet(null, "motivo=${failure.reason} imagenCapturada=${failure.wasImageCaptured()}")
            }

            override fun onCaptureBufferLost(s: CameraCaptureSession, r: CaptureRequest, target: android.view.Surface, frameNumber: Long) {
                lost.incrementAndGet()
            }
        }

        var session: CameraCaptureSession? = null
        val configured = CountDownLatch(1)
        var sessionError: String? = null
        runCatching {
            @Suppress("DEPRECATION")
            cam.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    session = s
                    runCatching {
                        val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(reader.surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        }.build()
                        s.setRepeatingRequest(req, stats, handler)
                    }.onFailure { sessionError = "no se pudo pedir imagen: ${it.message}" }
                    configured.countDown()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    sessionError = "sesión rechazada"
                    configured.countDown()
                }
            }, handler)
        }.onFailure {
            sessionError = "createCaptureSession: ${it.javaClass.simpleName}: ${it.message}"
            configured.countDown()
        }

        if (configured.await(windowMs, TimeUnit.MILLISECONDS) && sessionError == null) {
            val left = windowMs - (SystemClock.elapsedRealtime() - start)
            if (left > 0) done.await(left, TimeUnit.MILLISECONDS)
        }
        stopped.set(true)
        runCatching { session?.stopRepeating() }
        runCatching { session?.abortCaptures() }
        runCatching { session?.close() }
        runCatching { reader.close() }

        val bytes = last.get()
        note(
            "  ${a.label}: ${sessionError ?: "sesión ok"} · completadas=${completed.get()} fallidas=${failed.get()}" +
                "${firstFailure.get()?.let { " ($it)" } ?: ""} perdidos=${lost.get()} · imágenes=${frames.get()}" +
                "${convertError.get()?.let { " · conversión: $it" } ?: ""} · ${SystemClock.elapsedRealtime() - start} ms" +
                if (bytes != null) " → FOTO (${bytes.size} bytes)" else "",
        )
        return AttemptResult(bytes, frames.get())
    }

    /** PRIVATE (memoria de GPU) → Bitmap → JPEG. Solo funciona si el búfer es RGBA o el sistema lo traduce. */
    private fun privateToJpeg(img: Image): ByteArray {
        if (android.os.Build.VERSION.SDK_INT < 29) error("Android < 10")
        val hb = img.hardwareBuffer ?: error("sin HardwareBuffer")
        try {
            val hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
                ?: error("wrapHardwareBuffer=null (formato ${hb.format})")
            val sw = hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: error("copy=null")
            hw.recycle()
            return ByteArrayOutputStream().use { out ->
                sw.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                sw.recycle()
                out.toByteArray()
            }
        } finally {
            hb.close()
        }
    }

    private fun jpegBytes(img: Image): ByteArray {
        val buf = img.planes[0].buffer
        return ByteArray(buf.remaining()).also { buf.get(it) }
    }

    /** YUV_420_888 → NV21 → JPEG, para cámaras que no dan JPEG directamente. */
    private fun yuvToJpeg(img: Image): ByteArray {
        val w = img.width
        val h = img.height
        val nv21 = ByteArray(w * h * 3 / 2)
        val y = img.planes[0]
        val u = img.planes[1]
        val v = img.planes[2]
        var pos = 0
        for (row in 0 until h) {
            val base = row * y.rowStride
            for (col in 0 until w) nv21[pos++] = y.buffer.get(base + col * y.pixelStride)
        }
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[pos++] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
                nv21[pos++] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
            }
        }
        val out = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 85, out)
        return out.toByteArray()
    }

    private fun errorName(code: Int): String = when (code) {
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE -> "en uso"
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE -> "demasiadas cámaras abiertas"
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> "desactivada por el sistema"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE -> "fallo del dispositivo"
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE -> "fallo del servicio de cámara"
        else -> "?"
    }
}
