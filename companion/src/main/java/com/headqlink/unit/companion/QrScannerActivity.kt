package com.headqlink.unit.companion

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.headqlink.unit.bridge.CompanionQrPayload
import com.headqlink.unit.companion.CompanionI18n.tr
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min

/**
 * Escáner QR nativo ligero (Camera2 + ZXing core) para emparejar Qonecta Companion con la pantalla
 * del coche en 1 segundo, sin dependencias externas ni Google Play Services.
 */
class QrScannerActivity : Activity() {

    companion object {
        const val EXTRA_QR_RAW = "qr_raw"
        private const val REQ_CAMERA = 41
        private const val TAG = "QrScannerActivity"

        private const val ACCENT = 0xFF56E0CB.toInt()
        private const val SURFACE = 0xED121C25.toInt()
        private const val TEXT = 0xFFF3F8FC.toInt()
    }

    private lateinit var textureView: TextureView
    private lateinit var statusTv: TextView
    private lateinit var torchBtn: TextView

    private var cameraManager: CameraManager? = null
    private var cameraId: String? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null
    private var previewSize: Size = Size(1280, 720)
    private var sensorOrientation: Int = 90
    private var hasFlash: Boolean = false
    private var torchEnabled: Boolean = false

    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private val decodedOnce = AtomicBoolean(false)
    @Volatile private var lastDecodeMs = 0L

    private val zxingReader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            )
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CompanionI18n.init(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        textureView = TextureView(this)
        root.addView(textureView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        root.addView(ScannerOverlayView(this), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Barra superior
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(44), dp(16), dp(12))
        }
        topBar.addView(
            TextView(this).apply {
                text = tr("📷 Escanear QR del coche", "📷 Scan car QR code", "📷 Fahrzeug-QR scannen", "📷 Scansiona il QR dell'auto", "📷 Ler QR do carro")
                setTextColor(TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        torchBtn = TextView(this).apply {
            contentDescription = tr("Linterna","Flashlight","Taschenlampe","Torcia","Lanterna","手电筒")
            setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.ENERGY,ACCENT,dp(22)),null,null,null)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(TEXT)
            background = pillBg(SURFACE, ACCENT)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            setOnClickListener { toggleTorch() }
        }
        topBar.addView(torchBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = dp(8)
        })
        topBar.addView(
            TextView(this).apply {
                text = "✕"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(TEXT)
                background = pillBg(SURFACE, 0xFF3A4B5E.toInt())
                setPadding(dp(15), dp(8), dp(15), dp(8))
                isClickable = true
                setOnClickListener {
                    setResult(RESULT_CANCELED)
                    finish()
                }
            },
        )
        root.addView(topBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Pie de instrucciones
        val bottomBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22), dp(16), dp(22), dp(36))
        }
        statusTv = TextView(this).apply {
            text = tr(
                "Apunta al código QR que aparece en la pantalla de Qonecta Unit (coche)",
                "Point your camera at the QR code shown on Qonecta Unit (car screen)",
                "Richte die Kamera auf den QR-Code auf dem Qonecta Unit Bildschirm",
                "Aponta a câmara para o código QR no ecrã do Qonecta Unit (carro)",
            )
            gravity = Gravity.CENTER
            setTextColor(TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = pillBg(SURFACE, 0xFF283848.toInt())
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        bottomBox.addView(statusTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bottomBox, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        setContentView(root)
        cameraManager = getSystemService(CameraManager::class.java)
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
            return
        }
        if (textureView.isAvailable) {
            openCamera(textureView.width, textureView.height)
        } else {
            textureView.surfaceTextureListener = surfaceListener
        }
    }

    override fun onPause() {
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CAMERA) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                if (textureView.isAvailable) {
                    openCamera(textureView.width, textureView.height)
                } else {
                    textureView.surfaceTextureListener = surfaceListener
                }
            } else {
                Toast.makeText(
                    this,
                    tr(
                        "Concede permiso de cámara para escanear el QR o introduce el PIN de 6 cifras.",
                        "Grant camera permission to scan the QR code or enter the 6-digit PIN.",
                        "Kameraberechtigung erteilen oder 6-stellige PIN manuell eingeben.",
                        "Concede permissão de câmara para ler o QR ou introduz o PIN de 6 dígitos.",
                    ),
                    Toast.LENGTH_LONG,
                ).show()
                setResult(RESULT_CANCELED)
                finish()
            }
        }
    }

    private val surfaceListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            openCamera(width, height)
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            configureTransform(width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(viewW: Int, viewH: Int) {
        val mgr = cameraManager ?: return
        try {
            val chosenId = mgr.cameraIdList.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: mgr.cameraIdList.firstOrNull() ?: return
            cameraId = chosenId

            val chars = mgr.getCameraCharacteristics(chosenId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            runOnUiThread { torchBtn.visibility = if (hasFlash) View.VISIBLE else View.GONE }

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val yuvSizes = map?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val prevSizes = map?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()

            val analysisSize = chooseBestSize(yuvSizes, targetW = 960, targetH = 720)
            previewSize = chooseBestSize(prevSizes, targetW = 1280, targetH = 720)
            configureTransform(viewW, viewH)

            imageReader?.close()
            imageReader = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ reader ->
                    val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                    try {
                        processFrame(img)
                    } finally {
                        img.close()
                    }
                }, bgHandler)
            }

            mgr.openCamera(chosenId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    startPreviewSession(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    Log.w(TAG, "Camera error=$error")
                    runOnUiThread {
                        Toast.makeText(this@QrScannerActivity, tr("Error al abrir la cámara ($error)", "Could not open the camera ($error)", "Kamera konnte nicht geöffnet werden ($error)", "Impossibile aprire la fotocamera ($error)", "Não foi possível abrir a câmara ($error)", "无法打开相机（$error）"), Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }, bgHandler)
        } catch (e: Exception) {
            Log.w(TAG, "openCamera failed: ${e.message}")
            Toast.makeText(this, tr("No se pudo iniciar la cámara: ${e.message}", "Could not start the camera: ${e.message}", "Kamera konnte nicht gestartet werden: ${e.message}", "Impossibile avviare la fotocamera: ${e.message}", "Não foi possível iniciar a câmara: ${e.message}", "无法启动相机：${e.message}"), Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun startPreviewSession(camera: CameraDevice) {
        val st = textureView.surfaceTexture ?: return
        val readerSurface = imageReader?.surface ?: return
        st.setDefaultBufferSize(previewSize.width, previewSize.height)
        val previewSurface = Surface(st)
        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(readerSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                if (torchEnabled && hasFlash) {
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
            }
            previewRequestBuilder = builder
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        runCatching { session.setRepeatingRequest(builder.build(), null, bgHandler) }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "Capture session configure failed")
                    }
                },
                bgHandler,
            )
        } catch (e: Exception) {
            Log.w(TAG, "startPreviewSession failed: ${e.message}")
        }
    }

    private fun toggleTorch() {
        if (!hasFlash) return
        torchEnabled = !torchEnabled
        torchBtn.background = pillBg(if (torchEnabled) ACCENT else SURFACE, ACCENT)
        torchBtn.isSelected = torchEnabled
        torchBtn.setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.ENERGY,
            if (torchEnabled) 0xFF042823.toInt() else ACCENT,dp(22)),null,null,null)
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
        )
        runCatching { session.setRepeatingRequest(builder.build(), null, bgHandler) }
    }

    private fun processFrame(image: Image) {
        if (decodedOnce.get()) return
        val now = System.currentTimeMillis()
        if (now - lastDecodeMs < 130L) return
        lastDecodeMs = now

        val yPlane = image.planes.firstOrNull() ?: return
        val w = image.width
        val h = image.height
        val yData = extractYPlane(yPlane.buffer, w, h, yPlane.rowStride, yPlane.pixelStride)

        // Intentar decodificar en el centro (75 % del frame) primero y si no en frame completo
        val cropW = (w * 3) / 4
        val cropH = (h * 3) / 4
        val left = (w - cropW) / 2
        val top = (h - cropH) / 2

        val decodedText = decodeLuminance(yData, w, h, left, top, cropW, cropH)
            ?: decodeLuminance(yData, w, h, 0, 0, w, h)
            ?: return

        val parsed = CompanionQrPayload.decode(decodedText)
        val carLink = if (parsed == null) CarLinkQr.linkUrl(decodedText) else null
        if (carLink != null && decodedOnce.compareAndSet(false, true)) {
            // «Vincular este coche» (car ↔ qonecta.app account): it is not the bridge QR, open its page instead.
            vibrateSuccess()
            runOnUiThread {
                Toast.makeText(this, tr(
                    "Este QR vincula el coche a tu cuenta: se abre qonecta.app. Para emparejar Companion, en el coche: Ajustes › Conexión › «Emparejar móvil (PIN + QR)».",
                    "This QR links the car to your account: opening qonecta.app. To pair Companion, in the car: Settings › Connection › «Pair phone (PIN + QR)».",
                    "Dieser QR verknüpft das Auto mit deinem Konto: qonecta.app wird geöffnet. Companion koppeln im Auto: Einstellungen › Verbindung › «Handy koppeln (PIN + QR)».",
                    "Este QR liga o carro à tua conta: abre-se qonecta.app. Para emparelhar o Companion, no carro: Definições › Ligação › «Emparelhar telemóvel (PIN + QR)».",
                ), Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(carLink))) }
                finish()
            }
            return
        }
        if (parsed == null) {
            runOnUiThread {
                statusTv.text = tr(
                    "QR detectado pero no es de Qonecta Unit. Apunta al QR de la pantalla del coche.",
                    "QR detected, but it is not a Qonecta Unit pairing QR.",
                    "QR erkannt, aber kein Qonecta-Unit-Kopplungs-QR.",
                    "QR detetado, mas não é o QR de emparelhamento do Qonecta Unit.",
                )
            }
            return
        }

        if (decodedOnce.compareAndSet(false, true)) {
            vibrateSuccess()
            runOnUiThread {
                setResult(RESULT_OK, Intent().putExtra(EXTRA_QR_RAW, decodedText))
                finish()
            }
        }
    }

    private fun decodeLuminance(
        data: ByteArray,
        dataW: Int,
        dataH: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int,
    ): String? {
        val source = PlanarYUVLuminanceSource(data, dataW, dataH, left, top, width, height, false)
        return runCatching {
            zxingReader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        }.getOrNull() ?: runCatching {
            zxingReader.reset()
            zxingReader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
        }.getOrNull().also {
            zxingReader.reset()
        }
    }

    private fun extractYPlane(buf: java.nio.ByteBuffer, w: Int, h: Int, rowStride: Int, pixelStride: Int): ByteArray {
        val out = ByteArray(w * h)
        buf.rewind()
        if (pixelStride == 1 && rowStride == w) {
            buf.get(out, 0, out.size)
            return out
        }
        val row = ByteArray(rowStride)
        for (y in 0 until h) {
            val remaining = buf.remaining()
            if (remaining <= 0) break
            val toRead = min(rowStride, remaining)
            buf.get(row, 0, toRead)
            val dstOff = y * w
            if (pixelStride == 1) {
                System.arraycopy(row, 0, out, dstOff, min(w, toRead))
            } else {
                var x = 0
                var src = 0
                while (x < w && src < toRead) {
                    out[dstOff + x] = row[src]
                    x++
                    src += pixelStride
                }
            }
        }
        return out
    }

    private fun configureTransform(viewW: Int, viewH: Int) {
        if (viewW <= 0 || viewH <= 0) return
        val matrix = Matrix()
        val cx = viewW / 2f
        val cy = viewH / 2f
        val rotated = sensorOrientation == 90 || sensorOrientation == 270
        val bufW = if (rotated) previewSize.height.toFloat() else previewSize.width.toFloat()
        val bufH = if (rotated) previewSize.width.toFloat() else previewSize.height.toFloat()
        val scale = maxOf(viewW / bufW, viewH / bufH)
        matrix.setScale((bufW * scale) / viewW, (bufH * scale) / viewH, cx, cy)
        runOnUiThread { textureView.setTransform(matrix) }
    }

    private fun chooseBestSize(sizes: List<Size>, targetW: Int, targetH: Int): Size {
        if (sizes.isEmpty()) return Size(targetW, targetH)
        return sizes
            .filter { it.width in 480..1920 && it.height in 360..1440 }
            .minByOrNull { abs(it.width - targetW) + abs(it.height - targetH) }
            ?: sizes.minByOrNull { abs(it.width - targetW) + abs(it.height - targetH) }
            ?: Size(targetW, targetH)
    }

    @Suppress("DEPRECATION")
    private fun vibrateSuccess() {
        runCatching {
            val v = getSystemService(Vibrator::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(70L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(70L)
            }
        }
    }

    private fun startBackgroundThread() {
        bgThread = HandlerThread("QrScannerBg").apply { start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    private fun stopBackgroundThread() {
        bgThread?.quitSafely()
        runCatching { bgThread?.join(500L) }
        bgThread = null
        bgHandler = null
    }

    private fun closeCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
    }

    private fun pillBg(fill: Int, stroke: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(fill)
        setStroke(dp(1).coerceAtLeast(1), stroke)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Visor oscuro translúcido con marco cuadrado central y esquinas en verde menta Qonecta. */
    private class ScannerOverlayView(context: android.content.Context) : View(context) {
        private val scrimPaint = Paint().apply { color = 0x9905090F.toInt() }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 2f * resources.displayMetrics.density
        }
        private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ACCENT
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 4.5f * resources.displayMetrics.density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val side = min(width, height) * 0.68f
            val l = (width - side) / 2f
            val t = (height - side) / 2f
            val r = l + side
            val b = t + side

            // Oscurecer fuera del recuadro
            canvas.drawRect(0f, 0f, width.toFloat(), t, scrimPaint)
            canvas.drawRect(0f, b, width.toFloat(), height.toFloat(), scrimPaint)
            canvas.drawRect(0f, t, l, b, scrimPaint)
            canvas.drawRect(r, t, width.toFloat(), b, scrimPaint)

            val rad = 18f * resources.displayMetrics.density
            canvas.drawRoundRect(RectF(l, t, r, b), rad, rad, borderPaint)

            val cl = 32f * resources.displayMetrics.density
            // Las guías recorren las esquinas del mismo marco que delimita el QR.
            val left = floatArrayOf(l,r-2*rad,l,r-2*rad)
            val top = floatArrayOf(t,t,b-2*rad,b-2*rad)
            val angles = floatArrayOf(180f,270f,90f,0f)
            for (i in 0..3) {
                val x = left[i]
                val y = top[i]
                canvas.drawArc(x,y,x+2*rad,y+2*rad,angles[i],90f,false,cornerPaint)
                val sx = if (i%2 == 0) 1 else -1
                val sy = if (i<2) 1 else -1
                val cx = if (sx == 1) l else r
                val cy = if (sy == 1) t else b
                canvas.drawLine(cx,cy+sy*rad,cx,cy+sy*cl,cornerPaint)
                canvas.drawLine(cx+sx*rad,cy,cx+sx*cl,cy,cornerPaint)
            }
        }
    }
}
