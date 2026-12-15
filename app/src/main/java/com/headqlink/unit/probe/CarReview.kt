package com.headqlink.unit.probe

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import com.andrerinas.openheadunit.utils.AppLog
import com.headqlink.unit.files.CarFiles
import com.headqlink.unit.probe.CarReviewLogic.Fingerprint
import com.headqlink.unit.probe.CarReviewLogic.OUR_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «Revisión del coche», solo lectura: junta la [CarProbe] con una revisión de las listas blancas y
 * permisos de `/system`, `/system_ext`, `/product`, `/vendor` y `/odm`, el inventario de paquetes y
 * lo que ha cambiado desde la revisión anterior (para ver al momento si una OTA de Leapmotor ha
 * tocado la lista blanca, donde Unit+ entra como `com.tencent.qqmusiccar`).
 *
 * Solo lee. Lo único que escribe es su huella en los ficheros internos de la app y, si se pide,
 * el informe en el USB o en la carpeta de la app.
 */
object CarReview {

    val ETC_ROOTS = listOf("/system", "/system_ext", "/product", "/vendor", "/odm")

    /** `etc` es el nivel 0; se baja como mucho a `etc/a/b`. */
    const val MAX_DEPTH = 2
    const val MAX_FILES_VISITED = 5000
    const val MAX_CANDIDATES = 500
    /** Hasta este tamaño se lee el contenido para buscar palabras y paquetes. */
    const val CONTENT_LIMIT = 2L * 1024 * 1024
    /** Por encima de este tamaño no se calcula ni el SHA-256. */
    const val HASH_LIMIT = 64L * 1024 * 1024
    const val SCAN_BUDGET_MS = 25_000L
    const val PROBE_TIMEOUT_MS = 40_000L
    /** Tope de toda la revisión, para la pantalla. */
    const val TOTAL_TIMEOUT_MS = 100_000L
    private const val PACKAGES_SHOWN_PER_FILE = 80

    private const val STORE_DIR = "car_review"
    private const val STORE_FILE = "last_fingerprint.txt"

    data class FileEntry(
        val path: String,
        val size: Long,
        val sha256: String?,
        val packages: List<String>,
        val mentionsUs: Boolean,
        val error: String?,
    )

    data class Scan(
        val files: List<FileEntry>,
        val notes: List<String>,
        val visited: Int,
        val partial: Boolean,
    )

    data class Pkg(
        val name: String,
        val version: String,
        val kind: String,
        val system: Boolean,
        val installer: String?,
        val canInstall: Boolean,
    )

    suspend fun run(context: Context): String = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val started = System.currentTimeMillis()
        val job = coroutineContext[Job]

        val scan = runCatching { scanWhitelists(started + SCAN_BUDGET_MS) { job?.isActive != false } }
            .getOrElse { Scan(emptyList(), listOf("la revisión de listas blancas falló: ${it.javaClass.simpleName}: ${it.message}"), 0, true) }
        val pkgs = runCatching { packages(app.packageManager) }.getOrDefault(emptyList())
        val build = "${Build.DISPLAY} | ${Build.FINGERPRINT} | parche ${Build.VERSION.SECURITY_PATCH}"

        val current = Fingerprint(
            time = started,
            build = build,
            files = scan.files.associate { it.path to (it.sha256 ?: "ilegible") },
            packages = pkgs.associate { it.name to it.version },
            partial = scan.partial,
        )
        val store = File(app.filesDir, "$STORE_DIR/$STORE_FILE")
        val previous = runCatching { if (store.isFile) CarReviewLogic.parse(store.readText()) else null }.getOrNull()

        val probe = try {
            withTimeoutOrNull(PROBE_TIMEOUT_MS) { CarProbe.run(app) } ?: "  la sonda no terminó en ${PROBE_TIMEOUT_MS / 1000} s\n"
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            "  la sonda falló: ${t.javaClass.simpleName}: ${t.message}\n"
        }

        val out = StringBuilder()
        out.appendLine("Qonecta Unit · revisión del coche (solo lectura)")
        out.appendLine("Fecha: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(started)))
        out.appendLine("Sistema: $build")
        out.appendLine()
        out.append(CarReviewLogic.describeDiff(previous, current))
        out.appendLine()
        out.append(describeOurId(scan, app.packageName))
        out.appendLine()
        out.append(describeScan(scan))
        out.appendLine()
        out.append(describePackages(app.packageManager, pkgs))
        out.appendLine()
        out.appendLine("== Sonda del coche")
        out.append(probe)
        out.appendLine()
        out.appendLine("(revisión hecha en ${(System.currentTimeMillis() - started) / 1000} s)")

        // La huella se guarda después de compararla: la próxima revisión se compara con esta.
        runCatching {
            store.parentFile?.mkdirs()
            val tmp = File(store.parentFile, "$STORE_FILE.tmp")
            tmp.writeText(CarReviewLogic.serialize(current))
            if (!tmp.renameTo(store)) {
                store.writeText(CarReviewLogic.serialize(current))
                tmp.delete()
            }
        }.onFailure { AppLog.w("[CarReview] no se pudo guardar la huella: ${it.message}") }

        val report = out.toString()
        AppLog.i("[CarReview] revisión hecha: ${scan.files.size} ficheros, ${pkgs.size} paquetes, " +
            "anterior=${previous?.let { CarReviewLogic.formatTime(it.time) } ?: "ninguna"}")
        report
    }

    // ------------------------------------------------------------------ listas blancas

    private class Walker(private val deadline: Long, private val active: () -> Boolean) {
        val files = ArrayList<FileEntry>()
        val notes = ArrayList<String>()
        val seenDirs = HashSet<String>()
        var visited = 0
        var unreadableSkipped = 0
        var partial = false

        private fun mustStop(): Boolean {
            if (partial) return true
            val why = when {
                !active() -> "cancelada"
                System.currentTimeMillis() > deadline -> "tiempo agotado (${SCAN_BUDGET_MS / 1000} s)"
                visited >= MAX_FILES_VISITED -> "tope de $MAX_FILES_VISITED ficheros"
                files.size >= MAX_CANDIDATES -> "tope de $MAX_CANDIDATES listas"
                else -> return false
            }
            partial = true
            notes += "recorrido cortado: $why"
            return true
        }

        fun walk(dir: File, depth: Int) {
            if (mustStop()) return
            val canon = runCatching { dir.canonicalPath }.getOrDefault(dir.path)
            if (!seenDirs.add(canon)) return
            val children = runCatching { dir.listFiles() }.getOrNull()
            if (children == null) {
                notes += "${dir.path}: no se puede listar"
                return
            }
            for (f in children.sortedBy { it.name }) {
                if (mustStop()) return
                val isDir = runCatching { f.isDirectory }.getOrDefault(false)
                if (isDir) {
                    if (depth < MAX_DEPTH) walk(f, depth + 1)
                } else {
                    visited++
                    consider(f)
                }
            }
        }

        private fun consider(f: File) {
            val path = f.path
            val nameHit = CarReviewLogic.isWhitelistCandidate(f.name)
            val size = runCatching { f.length() }.getOrDefault(-1L)
            if (!runCatching { f.canRead() }.getOrDefault(false)) {
                if (nameHit) files += FileEntry(path, size, null, emptyList(), false, "no se puede leer (permiso)")
                else unreadableSkipped++
                return
            }
            val text = CarReviewLogic.isTextFile(f.name)
            if (!nameHit && (!CarReviewLogic.isSniffable(f.name) || size > CONTENT_LIMIT)) return
            try {
                if (text && size in 0..CONTENT_LIMIT) {
                    val bytes = f.readBytes()
                    val content = String(bytes, Charsets.UTF_8)
                    if (!nameHit && !CarReviewLogic.isWhitelistCandidate(f.name, content)) return
                    files += FileEntry(
                        path, bytes.size.toLong(), sha256(bytes),
                        CarReviewLogic.extractPackages(content),
                        CarReviewLogic.mentionsId(content), null,
                    )
                } else if (size in 0..HASH_LIMIT) {
                    files += FileEntry(path, size, sha256(f), emptyList(), false, null)
                } else {
                    files += FileEntry(path, size, null, emptyList(), false, "demasiado grande para el SHA-256")
                }
            } catch (t: Throwable) {
                if (nameHit) files += FileEntry(path, size, null, emptyList(), false, "no se puede leer: ${t.javaClass.simpleName}: ${t.message}")
                else unreadableSkipped++
            }
        }
    }

    private fun scanWhitelists(deadline: Long, active: () -> Boolean): Scan {
        val w = Walker(deadline, active)
        for (root in ETC_ROOTS) {
            val etc = File(root, "etc")
            if (!runCatching { etc.isDirectory }.getOrDefault(false)) {
                w.notes += "${etc.path}: no existe o no es visible"
                continue
            }
            val canon = runCatching { etc.canonicalPath }.getOrDefault(etc.path)
            if (canon in w.seenDirs) {
                w.notes += "${etc.path}: es ${canon}, ya revisado"
                continue
            }
            // Las dos carpetas que importan, dichas siempre aunque luego se corte el recorrido.
            for (sub in listOf("permissions", "sysconfig")) {
                val d = File(etc, sub)
                val n = runCatching { d.list()?.size }.getOrNull()
                w.notes += "${d.path}: " + when {
                    !runCatching { d.exists() }.getOrDefault(false) -> "no existe"
                    n == null -> "no se puede listar"
                    else -> "$n ficheros"
                }
            }
            w.walk(etc, 0)
        }
        if (w.unreadableSkipped > 0) {
            w.notes += "${w.unreadableSkipped} ficheros ilegibles sin pista en el nombre (no se listan)"
        }
        return Scan(w.files.sortedBy { it.path }, w.notes, w.visited, w.partial)
    }

    private fun describeOurId(scan: Scan, ownPackage: String): String {
        val sb = StringBuilder()
        sb.appendLine("== ¿Está $OUR_ID en las listas blancas?")
        val hits = scan.files.filter { it.mentionsUs || OUR_ID in it.packages }.map { it.path }
        val readable = scan.files.count { it.error == null }
        if (hits.isEmpty()) {
            sb.appendLine("  NO aparece en ninguno de los $readable ficheros legibles revisados.")
            sb.appendLine("  (La lista blanca de instalación del coche puede estar en otra parte que Android no deja leer.)")
        } else {
            sb.appendLine("  SÍ aparece en ${hits.size} fichero(s):")
            hits.forEach { sb.appendLine("    $it") }
        }
        if (ownPackage != OUR_ID) sb.appendLine("  Ojo: esta compilación se llama $ownPackage, no $OUR_ID.")
        return sb.toString()
    }

    private fun describeScan(scan: Scan): String {
        val sb = StringBuilder()
        val unreadable = scan.files.count { it.error != null }
        sb.appendLine("== Listas blancas y permisos (${scan.files.size} ficheros; $unreadable ilegibles; ${scan.visited} mirados)")
        scan.notes.forEach { sb.appendLine("  · $it") }
        for (f in scan.files) {
            sb.appendLine("  ${f.path}")
            if (f.error != null) {
                sb.appendLine("    ${if (f.size >= 0) "${f.size} B · " else ""}${f.error}")
                continue
            }
            sb.appendLine("    ${f.size} B · sha256 ${f.sha256 ?: "?"}")
            if (f.packages.isNotEmpty()) {
                val shown = f.packages.take(PACKAGES_SHOWN_PER_FILE).joinToString()
                val more = f.packages.size - PACKAGES_SHOWN_PER_FILE
                sb.appendLine("    paquetes (${f.packages.size}): $shown" + if (more > 0) " …y $more más" else "")
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ paquetes

    @Suppress("DEPRECATION")
    private fun packages(pm: PackageManager): List<Pkg> {
        val list: List<PackageInfo> = runCatching { pm.getInstalledPackages(PackageManager.GET_PERMISSIONS) }
            .getOrElse { runCatching { pm.getInstalledPackages(0) }.getOrDefault(emptyList()) }
        return list.map { p ->
            val flags = p.applicationInfo?.flags ?: 0
            val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
            val installer = runCatching {
                if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(p.packageName).let { it.installingPackageName ?: it.initiatingPackageName }
                else pm.getInstallerPackageName(p.packageName)
            }.getOrNull()
            val perms = p.requestedPermissions.orEmpty()
            Pkg(
                name = p.packageName,
                version = "${p.versionName ?: "?"} ($code)",
                kind = when {
                    flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0 -> "de fábrica, actualizada"
                    flags and ApplicationInfo.FLAG_SYSTEM != 0 -> "de fábrica"
                    else -> "instalada después"
                },
                system = flags and ApplicationInfo.FLAG_SYSTEM != 0,
                installer = installer,
                canInstall = "android.permission.REQUEST_INSTALL_PACKAGES" in perms || "android.permission.INSTALL_PACKAGES" in perms,
            )
        }.sortedBy { it.name }
    }

    private fun handlers(pm: PackageManager, intent: Intent): Set<String> =
        runCatching { pm.queryIntentActivities(intent, PackageManager.MATCH_ALL) }
            .getOrDefault(emptyList())
            .map { it.activityInfo.packageName }
            .toSet()

    private fun describePackages(pm: PackageManager, pkgs: List<Pkg>): String {
        val sb = StringBuilder()
        sb.appendLine("== Paquetes instalados (${pkgs.size}; ${pkgs.count { it.system }} de sistema)")
        if (pkgs.size < 40) sb.appendLine("  (pocos: Android oculta el resto a esta versión)")
        fun line(p: Pkg) = "  ${p.name} ${p.version} · ${p.kind} · instalada por ${p.installer ?: "?"}"

        val markets = handlers(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MARKET))
        val apkHandlers = handlers(
            pm,
            Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x/y.apk"), "application/vnd.android.package-archive"),
        )
        val leap = pkgs.filter { CarReviewLogic.isCarMakerPackage(it.name) }
        val stores = pkgs.filter { it.name in markets || CarReviewLogic.isStorePackage(it.name) }
        val installers = pkgs.filter { it.canInstall || it.name in apkHandlers }
        val installedBy = pkgs.mapNotNull { it.installer }.toSet()

        sb.appendLine("  -- Leapmotor y Neusoft (${leap.size})")
        leap.forEach { sb.appendLine(line(it)) }
        sb.appendLine("  -- Tiendas (${stores.size})")
        stores.forEach { sb.appendLine(line(it)) }
        sb.appendLine("  -- Instaladores: piden instalar paquetes o abren APK (${installers.size})")
        installers.forEach { sb.appendLine(line(it)) }
        sb.appendLine("  -- Quién ha instalado apps: " + installedBy.sorted().joinToString().ifEmpty { "nadie conocido" })
        sb.appendLine("  -- Todos")
        pkgs.forEach { sb.appendLine(line(it)) }
        return sb.toString()
    }

    // ------------------------------------------------------------------ SHA-256

    private fun hex(d: ByteArray) = d.joinToString("") { "%02x".format(it) }

    private fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    // ------------------------------------------------------------------ guardar el informe

    /** Dónde quedó el informe: [usb] si fue al pendrive; [where] para enseñárselo al usuario. */
    data class Saved(val usb: Boolean, val where: String)

    fun fileName(): String = "QonectaUnit-revision-coche-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"

    /**
     * Guarda el informe: en la carpeta del USB que el usuario ya eligió para los diagnósticos; si no,
     * en la carpeta de la app dentro del USB; si no hay USB, en la carpeta de la app en la memoria interna.
     */
    fun save(context: Context, report: String, usbTreeUri: String): Saved {
        val name = fileName()
        val bytes = report.toByteArray(Charsets.UTF_8)
        val tree = usbTreeUri.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (tree != null && CarFiles.hasPersistedWriteAccess(context, tree)) {
            val ok = runCatching {
                val doc = CarFiles.createFileInTree(context, tree, name, "text/plain") ?: error("sin USB")
                context.contentResolver.openOutputStream(doc)?.use { it.write(bytes) } ?: error("sin salida")
            }.isSuccess
            if (ok) return Saved(usb = true, where = CarFiles.friendlyTreeLabel(tree.toString()) + " / " + name)
        }
        val usbDir = runCatching { context.getExternalFilesDirs(null).toList() }.getOrDefault(emptyList())
            .filterNotNull()
            .firstOrNull { d -> runCatching { Environment.isExternalStorageRemovable(d) }.getOrDefault(false) }
        if (usbDir != null) {
            val ok = runCatching { usbDir.mkdirs(); File(usbDir, name).writeBytes(bytes) }.isSuccess
            if (ok) return Saved(usb = true, where = File(usbDir, name).path)
        }
        val internal = runCatching { context.getExternalFilesDir(null) }.getOrNull() ?: context.filesDir
        val dir = File(internal, STORE_DIR).apply { mkdirs() }
        val out = File(dir, name)
        out.writeBytes(bytes)
        return Saved(usb = false, where = out.path)
    }
}
