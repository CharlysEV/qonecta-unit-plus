package com.headqlink.unit.probe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Base64
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.bridge.BridgeMessage
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Car lab over the Companion bridge: the phone can run the car probe, list the cameras and take a
 * parked snapshot, and whatever the driver runs on the car's own screen is also sent to the phone
 * (which forwards it to the developer's PC in lab builds).
 *
 * The same guards as on the car's screen apply: [CameraSnapshotTest] refuses to open a camera
 * while the car moves or while the car is using it, and only one camera test runs at a time.
 */
object CarLabBridge {

    /** Longest side of the copy sent over the bridge; the full photo stays on the car. */
    const val BRIDGE_MAX_SIDE = 1280

    private val cameraBusy = AtomicBoolean(false)
    private val carSeq = AtomicInteger(1)

    /** Runs on a bridge thread: blocking is fine. */
    fun handle(context: Context, cmd: BridgeMessage.LabCommand): BridgeMessage.LabResult {
        val app = context.applicationContext
        AppLog.i("[CarLab] Orden del móvil: ${cmd.cmd} ${cmd.arg}".trim())
        // Cámaras: solo en la compilación «lab» (fuera de la versión pública).
        if (!com.andrerinas.openheadunit.BuildConfig.CAR_LAB &&
            (cmd.cmd == BridgeMessage.LabCommand.CAMERAS || cmd.cmd == BridgeMessage.LabCommand.SNAPSHOT)
        ) {
            return BridgeMessage.LabResult(cmd.id, cmd.cmd, ok = false, text = "Las cámaras no están en esta versión de Qonecta Unit.")
        }
        return when (cmd.cmd) {
            BridgeMessage.LabCommand.PROBE -> {
                val report = runCatching { runBlocking { CarProbe.run(app) } }.getOrElse { "La sonda falló: $it" }
                BridgeMessage.LabResult(cmd.id, cmd.cmd, ok = true, text = report)
            }
            BridgeMessage.LabCommand.CAMERAS -> {
                val (text, data) = cameraList(app)
                BridgeMessage.LabResult(cmd.id, cmd.cmd, ok = true, text = text, data = data)
            }
            BridgeMessage.LabCommand.SNAPSHOT -> snapshot(app, cmd.id, cmd.arg)
            else -> BridgeMessage.LabResult(cmd.id, cmd.cmd, ok = false, text = "Orden desconocida: ${cmd.cmd}")
        }
    }

    /** Camera list as a readable text plus JSON (`id`, `facing`, `state`, `size`) for the phone's picker. */
    fun cameraList(context: Context): Pair<String, String> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "CameraManager no disponible." to "[]"
        val ids = runCatching { cm.cameraIdList.toList() }.getOrNull().orEmpty()
        if (ids.isEmpty()) return "Android no expone ninguna cámara." to "[]"
        val avail = runCatching { runBlocking { CarProbe.cameraAvailability(context) } }.getOrDefault(emptyMap())
        val arr = JSONArray()
        val lines = ArrayList<String>()
        val park = CameraSnapshotTest.currentParkState()
        lines += "Coche: $park"
        for (id in ids) {
            val chars = runCatching { cm.getCameraCharacteristics(id) }.getOrNull()
            val facing = CarProbe.facingName(chars?.get(CameraCharacteristics.LENS_FACING))
            val size = runCatching {
                chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?.getOutputSizes(android.graphics.ImageFormat.JPEG)
                    ?.maxByOrNull { it.width.toLong() * it.height }
                    ?.let { "${it.width}×${it.height}" }
            }.getOrNull() ?: "?"
            val state = when (avail[id]) { true -> "free"; false -> "busy"; null -> "unknown" }
            lines += "Cámara $id · $facing · $size · " + when (state) {
                "free" -> "libre"
                "busy" -> "EN USO por el coche"
                else -> "estado ?"
            }
            arr.put(JSONObject().put("id", id).put("facing", facing).put("state", state).put("size", size))
        }
        lines.forEach { AppLog.i("[CarLab] $it") }
        return lines.joinToString("\n") to arr.toString()
    }

    private fun snapshot(context: Context, id: String, cameraId: String): BridgeMessage.LabResult {
        if (cameraId.isBlank()) return BridgeMessage.LabResult(id, BridgeMessage.LabCommand.SNAPSHOT, false, "Falta la cámara.")
        if (!cameraBusy.compareAndSet(false, true)) {
            return BridgeMessage.LabResult(id, BridgeMessage.LabCommand.SNAPSHOT, false, "Ya hay una prueba de cámara en marcha.")
        }
        try {
            val available = runCatching { runBlocking { CarProbe.cameraAvailability(context) } }.getOrDefault(emptyMap())[cameraId]
            val res = runCatching { CameraSnapshotTest.run(context, cameraId, available) }
                .getOrElse { CameraSnapshotTest.Result(false, "Falló: $it") }
            return toLabResult(id, cameraId, res)
        } finally {
            cameraBusy.set(false)
        }
    }

    /** True while a camera test (from the phone or from the car's screen) holds a camera. */
    fun tryClaimCamera(): Boolean = cameraBusy.compareAndSet(false, true)

    fun releaseCamera() = cameraBusy.set(false)

    private fun toLabResult(id: String, cameraId: String, res: CameraSnapshotTest.Result): BridgeMessage.LabResult {
        val text = res.message + "\n\n" + res.log.joinToString("\n")
        val jpeg = res.file?.let { bridgeJpeg(it) }
        val data = JSONObject().put("camera", cameraId).apply { res.file?.let { put("file", it.name) } }.toString()
        return BridgeMessage.LabResult(
            id = id,
            cmd = BridgeMessage.LabCommand.SNAPSHOT,
            ok = res.ok,
            text = text,
            data = data,
            jpegBase64 = jpeg?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty(),
        )
    }

    /** A copy no larger than [BRIDGE_MAX_SIDE] so it crosses Bluetooth in a few seconds too. */
    private fun bridgeJpeg(file: File): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest in 1..BRIDGE_MAX_SIDE) return@runCatching file.readBytes()
        var sample = 1
        while (longest / (sample * 2) >= BRIDGE_MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@runCatching file.readBytes()
        val scale = BRIDGE_MAX_SIDE.toFloat() / maxOf(bmp.width, bmp.height)
        val out = if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
        } else bmp
        ByteArrayOutputStream().use { bos ->
            out.compress(Bitmap.CompressFormat.JPEG, 82, bos)
            bos.toByteArray()
        }
    }.getOrNull()

    // ------------------------------------------------------------------ Car screen → phone

    fun publishProbe(report: String) = publish(BridgeMessage.LabCommand.PROBE, true, report)

    fun publishSnapshot(cameraId: String, res: CameraSnapshotTest.Result) {
        Thread({
            val msg = toLabResult(nextCarId(), cameraId, res)
            val sent = CompanionBridgeHost.sendLabResult(msg)
            AppLog.i("[CarLab] Foto de la cámara $cameraId ${if (sent) "enviada al móvil" else "sin móvil conectado"}")
        }, "CarLab-publish").apply { isDaemon = true }.start()
    }

    private fun publish(cmd: String, ok: Boolean, text: String) {
        Thread({
            val sent = CompanionBridgeHost.sendLabResult(BridgeMessage.LabResult(nextCarId(), cmd, ok, text))
            AppLog.i("[CarLab] Resultado $cmd ${if (sent) "enviado al móvil" else "sin móvil conectado"}")
        }, "CarLab-publish").apply { isDaemon = true }.start()
    }

    private fun nextCarId() = BridgeMessage.LabResult.FROM_CAR_PREFIX + carSeq.getAndIncrement()
}
