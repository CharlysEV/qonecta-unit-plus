package com.headqlink.unit.probe

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.graphics.ImageFormat
import android.graphics.Point
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.storage.StorageManager
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.headqlink.unit.files.CarFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Sonda del coche, solo lectura (la de la 0.1.6, recuperada y ampliada con cámaras y dashcam).
 *
 * Lo que hace: lista los paquetes del coche, sus servicios y permisos, las pantallas, los
 * navegadores, los almacenamientos y, nuevo, todo lo que Android cuenta de las cámaras sin abrirlas
 * (ficha, formatos y si el coche las está usando ahora mismo) y las apps de cámara/DVR/360.
 *
 * Lo que NO hace: conectarse a `com.leapmotor.carcontrol` (se quitó en la base segura de la
 * v0.2.0-core y así sigue) ni abrir ninguna cámara. Solo se conecta a AutoSDK, que Unit+ ya usa.
 */
object CarProbe {

    data class Target(val pkg: String, val action: String, val bindAllowed: Boolean)

    val TARGETS = listOf(
        Target("com.leapmotor.carcontrol", "com.leapmotor.carcontrol.services.BINDER_POOL", bindAllowed = false),
        Target("com.leapmotor.carcontrol", "com.leapmotor.carcontrol.services.LP_BINDER_POOL", bindAllowed = false),
        Target("com.leapmotor.carcontrol", "com.leapmotor.carcontrol.CAR_CONTROL_SERVICE", bindAllowed = false),
        Target(SafeLeapBatteryProbe.AUTOSDK_PACKAGE, SafeLeapBatteryProbe.AUTOSDK_ACTION, bindAllowed = true),
    )

    val PERMISSIONS = listOf("com.leapmotor.autosdk.server.USE_SERVICE", "android.permission.CAMERA")

    private val CAR_PREFIXES = listOf("com.leapmotor", "com.neusoft", "com.android.car", "com.qualcomm.qti.car")

    /** Nombres que suelen tener las apps de dashcam, cámaras 360 o grabación. */
    private val CAMERA_HINTS = listOf("dvr", "camera", "cam", "avm", "panoram", "360", "record", "dashcam", "sentry", "evs", "rvc")

    const val BIND_TIMEOUT_MS = 4000L
    const val AVAILABILITY_WAIT_MS = 600L

    suspend fun run(context: Context): String {
        val app = context.applicationContext
        val pm = app.packageManager
        val out = StringBuilder()
        out.appendLine("Qonecta Unit · sonda del coche (solo lectura)")
        out.appendLine("Fecha: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
        out.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL} · ${Build.DISPLAY}")
        out.appendLine("android.car: " + if (runCatching { Class.forName("android.car.Car") }.isSuccess) "sí" else "no")
        val visible = installed(pm).size
        out.appendLine("Paquetes visibles para Qonecta: $visible" + if (visible < 40) " (pocos: Android oculta el resto a esta versión)" else "")

        if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) {
            section(out, "Cámaras (sin abrirlas)") { describeCameras(app) }
            section(out, "Apps de cámara / DVR / 360") { describeCameraApps(pm) }
        }
        section(out, "Almacenamientos y carpetas de grabación") { describeStorage(app) }

        section(out, "Paquetes del coche") { carPackages(pm).joinToString("") { "  $it\n" } }
        for (pkg in TARGETS.map { it.pkg }.distinct()) {
            section(out, pkg) { describePackage(pm, pkg) }
        }
        section(out, "Permisos") {
            PERMISSIONS.joinToString("") { name ->
                val info = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull()
                val granted = app.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
                "  $name: " + (info?.let { "existe, ${protectionName(protectionOf(it))}" } ?: "no existe") +
                    " · concedido a Qonecta: " + (if (granted) "sí" else "no") + "\n"
            }
        }
        out.appendLine()
        out.appendLine("== Servicios de Leapmotor")
        for (t in TARGETS) out.appendLine("  ${t.action}\n    " + bind(app, t))

        section(out, "Pantallas") { describeDisplays(app) }
        section(out, "Navegadores y tiendas") { describeBrowsers(pm) }
        section(out, "Fondo del coche") { "  " + com.headqlink.unit.look.CarWallpaper.describe(app) + "\n" }
        section(out, "Apps del lanzador") { launcherApps(pm).joinToString("") { "  $it\n" } }

        val report = out.toString()
        // Al log también: así llega al informe de diagnóstico y a los logs en vivo.
        report.lineSequence().forEach { AppLog.i("[CarProbe] $it") }
        return report
    }

    private inline fun section(out: StringBuilder, title: String, body: () -> String) {
        out.appendLine()
        out.appendLine("== $title")
        out.append(runCatching(body).getOrElse { "  falló: ${it.javaClass.simpleName}: ${it.message}\n" })
    }

    // ------------------------------------------------------------------ cámaras

    /** Qué cámaras están libres y cuáles usa otra app (el coche) ahora mismo, sin abrir ninguna. */
    suspend fun cameraAvailability(context: Context): Map<String, Boolean> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyMap()
        val result = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        val thread = HandlerThread("QU-CamAvail").apply { start() }
        val cb = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) { result[cameraId] = true }
            override fun onCameraUnavailable(cameraId: String) { result[cameraId] = false }
        }
        return try {
            cm.registerAvailabilityCallback(cb, Handler(thread.looper))
            delay(AVAILABILITY_WAIT_MS)
            HashMap(result)
        } finally {
            runCatching { cm.unregisterAvailabilityCallback(cb) }
            thread.quitSafely()
        }
    }

    private suspend fun describeCameras(context: Context): String = withContext(Dispatchers.Default) {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return@withContext "  CameraManager no disponible\n"
        val ids = runCatching { cm.cameraIdList.toList() }.getOrElse { return@withContext "  cameraIdList falló: ${it.message}\n" }
        if (ids.isEmpty()) return@withContext "  Android no expone ninguna cámara a las apps\n"
        val avail = cameraAvailability(context)
        val sb = StringBuilder()
        sb.appendLine("  ${ids.size} cámara(s): ${ids.joinToString()}")
        for (id in ids) {
            val c = runCatching { cm.getCameraCharacteristics(id) }.getOrNull()
            if (c == null) {
                sb.appendLine("  • id=$id: sin ficha")
                continue
            }
            val state = when (avail[id]) {
                true -> "libre"
                false -> "EN USO por otra app (probablemente el coche)"
                null -> "estado desconocido"
            }
            sb.appendLine("  • id=$id · ${facingName(c.get(CameraCharacteristics.LENS_FACING))} · $state")
            sb.appendLine("      nivel=${levelName(c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL))}" +
                " · sensor=${c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)}" +
                " · orientación=${c.get(CameraCharacteristics.SENSOR_ORIENTATION)}°")
            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.joinToString { capName(it) }
            sb.appendLine("      capacidades=${caps ?: "?"}")
            if (Build.VERSION.SDK_INT >= 28) {
                val phys = runCatching { c.physicalCameraIds }.getOrNull().orEmpty()
                if (phys.isNotEmpty()) sb.appendLine("      cámaras físicas dentro: ${phys.joinToString()}")
            }
            val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (map != null) {
                val fmts = map.outputFormats.joinToString { formatName(it) }
                sb.appendLine("      formatos=$fmts")
                for (f in listOf(ImageFormat.JPEG, ImageFormat.YUV_420_888)) {
                    val sizes = runCatching { map.getOutputSizes(f) }.getOrNull()
                    if (!sizes.isNullOrEmpty()) {
                        sb.appendLine("      ${formatName(f)}: " + sizes.take(8).joinToString() + if (sizes.size > 8) " …(${sizes.size})" else "")
                    }
                }
                val fps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString()
                if (fps != null) sb.appendLine("      fps=$fps")
            }
        }
        sb.toString()
    }

    private fun describeCameraApps(pm: PackageManager): String {
        val pkgs = installedInfo(pm, PackageManager.GET_SERVICES or PackageManager.GET_PROVIDERS)
            .filter { p -> cameraHint(p.packageName) }
            .sortedBy { it.packageName }
        if (pkgs.isEmpty()) return "  ninguna visible con esos nombres\n"
        val sb = StringBuilder()
        for (p in pkgs) {
            sb.appendLine("  ${origin(pm, p.packageName)}")
            p.services?.forEach { sb.appendLine("    servicio ${it.name} · exportado=${it.exported} · permiso=${it.permission ?: "ninguno"}") }
            p.providers?.forEach { sb.appendLine("    proveedor ${it.authority} · exportado=${it.exported} · permiso lectura=${it.readPermission ?: "ninguno"}") }
        }
        return sb.toString()
    }

    /** Puro: ¿el nombre del paquete suena a cámara, DVR o 360? */
    fun cameraHint(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.ROOT)
        return CAMERA_HINTS.any { h -> p.split('.', '_').any { part -> part == h || part.startsWith(h) } }
    }

    private fun describeStorage(context: Context): String {
        val sb = StringBuilder()
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        sm?.storageVolumes?.forEach { v ->
            val dir = if (Build.VERSION.SDK_INT >= 30) v.directory else null
            sb.appendLine("  «${v.getDescription(context)}» · extraíble=${v.isRemovable} · ${v.state} · id=${v.uuid ?: "primary"}" +
                (dir?.let { " · ruta=${it.path}" } ?: ""))
            if (dir != null && v.isRemovable) {
                val names = runCatching { dir.list()?.sorted() }.getOrNull()
                sb.appendLine(
                    if (names == null) "    contenido: Android no deja listarlo sin elegir la carpeta (normal)"
                    else "    contenido (${names.size}): " + names.take(30).joinToString(),
                )
            }
        }
        sb.appendLine("  raíces para el selector: " + CarFiles.rootOrder(CarFiles.volumes(context)).joinToString().ifEmpty { "ninguna" })
        return sb.toString()
    }

    // ------------------------------------------------------------------ lo de la 0.1.6

    private fun describeDisplays(context: Context): String {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return "  sin DisplayManager\n"
        val presentation = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).map { it.displayId }.toSet()
        val sb = StringBuilder()
        for (d in dm.displays) {
            val size = Point().also { @Suppress("DEPRECATION") d.getRealSize(it) }
            sb.appendLine("  ${d.displayId}: «${d.name}» ${size.x}×${size.y} ${d.refreshRate.roundToInt()} Hz" +
                " · flags=0x${Integer.toHexString(d.flags)} · estado=${d.state}" +
                if (d.displayId in presentation) " · PRESENTACIÓN" else "")
        }
        return sb.toString()
    }

    private fun describeBrowsers(pm: PackageManager): String {
        val sb = StringBuilder()
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val market = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MARKET)
        val vivaldi = installed(pm).filter { it.contains("vivaldi") }
        sb.appendLine("  navegadores:")
        for (p in (vivaldi + handlers(pm, web)).distinct()) sb.appendLine("    " + origin(pm, p))
        sb.appendLine("  tiendas:")
        for (p in handlers(pm, market)) sb.appendLine("    " + origin(pm, p))
        return sb.toString()
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(pm: PackageManager, flags: Int): List<PackageInfo> =
        runCatching { pm.getInstalledPackages(flags) }.getOrDefault(emptyList())

    private fun installed(pm: PackageManager): List<String> = installedInfo(pm, 0).map { it.packageName }

    private fun handlers(pm: PackageManager, intent: Intent): List<String> =
        runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_ALL) }
            .getOrDefault(emptyList())
            .map { it.activityInfo.packageName }
            .distinct()

    private fun launcherApps(pm: PackageManager): List<String> =
        runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0) }
            .getOrDefault(emptyList())
            .map { "${it.loadLabel(pm)} · ${it.activityInfo.packageName}/${it.activityInfo.name}" }
            .distinct().sorted()

    @Suppress("DEPRECATION")
    private fun origin(pm: PackageManager, pkg: String): String {
        val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return "$pkg (no visible)"
        val flags = info.applicationInfo?.flags ?: 0
        val kind = when {
            flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 -> "de fábrica, actualizada"
            flags and ApplicationInfo.FLAG_SYSTEM != 0 -> "de fábrica"
            else -> "instalada después"
        }
        val installer = runCatching {
            if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).let { it.installingPackageName ?: it.initiatingPackageName }
            else pm.getInstallerPackageName(pkg)
        }.getOrNull()
        val since = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(info.firstInstallTime))
        return "$pkg ${info.versionName ?: ""} · $kind · instalada por ${installer ?: "?"} · desde $since"
    }

    @Suppress("DEPRECATION")
    private fun carPackages(pm: PackageManager): List<String> =
        installedInfo(pm, 0)
            .filter { p -> CAR_PREFIXES.any { p.packageName.startsWith(it) } }
            .sortedBy { it.packageName }
            .map { "${it.packageName} ${it.versionName ?: ""} (${if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()})" }

    @Suppress("DEPRECATION")
    private fun describePackage(pm: PackageManager, pkg: String): String {
        val info = runCatching {
            pm.getPackageInfo(pkg, PackageManager.GET_SERVICES or PackageManager.GET_PERMISSIONS)
        }.getOrNull() ?: return "  no instalado (o Android no nos deja verlo)\n"
        val sb = StringBuilder()
        sb.appendLine("  versión ${info.versionName} · sistema: ${(info.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0}")
        info.permissions?.forEach { sb.appendLine("  declara permiso ${it.name}: ${protectionName(protectionOf(it))}") }
        info.services?.forEach { sb.appendLine("  servicio ${it.name} · exportado=${it.exported} · permiso=${it.permission ?: "ninguno"}") }
        return sb.toString()
    }

    @Suppress("DEPRECATION")
    private fun protectionOf(info: PermissionInfo): Int =
        if (Build.VERSION.SDK_INT >= 28) info.protection or info.protectionFlags else info.protectionLevel

    /** Solo AutoSDK se conecta (y se suelta al momento); de carcontrol solo se dice si existe. */
    private suspend fun bind(context: Context, t: Target): String = withContext(Dispatchers.Main) {
        val intent = Intent(t.action).setPackage(t.pkg)
        val si = context.packageManager.resolveService(intent, 0)?.serviceInfo
            ?: return@withContext "no hay servicio para esa acción (o no es visible)"
        val head = "${si.name} (exportado=${si.exported}, permiso=${si.permission ?: "ninguno"})"
        if (!t.bindAllowed) return@withContext "$head\n    → no se conecta (decisión de seguridad desde la v0.2.0-core)"
        var conn: ServiceConnection? = null
        val result = try {
            withTimeoutOrNull(BIND_TIMEOUT_MS) {
                suspendCancellableCoroutine<String> { cont ->
                    fun done(s: String) {
                        if (cont.isActive) cont.resume(s)
                    }
                    val c = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
                            val desc = runCatching { binder?.interfaceDescriptor }.getOrNull() ?: "?"
                            val snap = SafeLeapBatteryProbe.snapshot.value
                            done("CONECTA · interfaz $desc · sondas en vivo ${snap.activeLiveProbes}/${snap.totalLiveProbes}")
                        }

                        override fun onServiceDisconnected(name: ComponentName) {}

                        override fun onNullBinding(name: ComponentName) = done("conecta, pero el servicio no da interfaz")

                        override fun onBindingDied(name: ComponentName) = done("la conexión se cayó")
                    }
                    conn = c
                    try {
                        if (!context.bindService(intent, c, Context.BIND_AUTO_CREATE)) done("Android no deja conectar (bindService = false)")
                    } catch (e: SecurityException) {
                        done("RECHAZADO: ${e.message}")
                    }
                }
            } ?: "sin respuesta en ${BIND_TIMEOUT_MS / 1000} s"
        } finally {
            conn?.let { runCatching { context.unbindService(it) } }
        }
        "$head\n    → $result"
    }

    // ------------------------------------------------------------------ nombres

    fun protectionName(level: Int): String {
        val base = when (level and PermissionInfo.PROTECTION_MASK_BASE) {
            PermissionInfo.PROTECTION_NORMAL -> "normal"
            PermissionInfo.PROTECTION_DANGEROUS -> "dangerous"
            PermissionInfo.PROTECTION_SIGNATURE -> "signature"
            PermissionInfo.PROTECTION_SIGNATURE or PermissionInfo.PROTECTION_DANGEROUS -> "signatureOrSystem"
            4 -> "internal"
            else -> "base ${level and PermissionInfo.PROTECTION_MASK_BASE}"
        }
        val flags = FLAGS.filter { (bit, _) -> level and bit != 0 }.map { it.second }
        return if (flags.isEmpty()) base else base + " + " + flags.joinToString(" + ")
    }

    private val FLAGS = listOf(
        0x10 to "privileged",
        0x20 to "development",
        0x40 to "appop",
        0x80 to "pre23",
        0x100 to "installer",
        0x200 to "verifier",
        0x400 to "preinstalled",
    )

    fun facingName(f: Int?): String = when (f) {
        CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
        CameraCharacteristics.LENS_FACING_BACK -> "BACK"
        CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
        else -> "?"
    }

    private fun levelName(l: Int?): String = when (l) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "?"
    }

    private fun capName(c: Int): String = when (c) {
        0 -> "BACKWARD_COMPATIBLE"
        1 -> "MANUAL_SENSOR"
        2 -> "MANUAL_POST"
        3 -> "RAW"
        4 -> "PRIVATE_REPROCESS"
        5 -> "READ_SENSOR_SETTINGS"
        6 -> "BURST"
        7 -> "YUV_REPROCESS"
        8 -> "DEPTH"
        9 -> "HIGH_SPEED_VIDEO"
        10 -> "MOTION_TRACKING"
        11 -> "LOGICAL_MULTI_CAMERA"
        12 -> "MONOCHROME"
        13 -> "SECURE_IMAGE_DATA"
        14 -> "SYSTEM_CAMERA"
        else -> "cap$c"
    }

    fun formatName(f: Int): String = when (f) {
        ImageFormat.JPEG -> "JPEG"
        ImageFormat.YUV_420_888 -> "YUV_420_888"
        ImageFormat.PRIVATE -> "PRIVATE"
        ImageFormat.RAW_SENSOR -> "RAW"
        ImageFormat.NV21 -> "NV21"
        ImageFormat.YV12 -> "YV12"
        ImageFormat.RAW10 -> "RAW10"
        ImageFormat.DEPTH16 -> "DEPTH16"
        else -> "0x${Integer.toHexString(f)}"
    }
}
