package com.headqlink.unit.extended.emu

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

/**
 * Navegador SAF de ROMs en pendrive USB y persistencia ligera de partidas (.sav / .srm / .state).
 *
 * - NES y Mega Drive cargan directamente en RAM sin escribir ningún archivo de ROM en el coche.
 * - Super Nintendo (bsnes) usa un único archivo temporal efímero en `cacheDir/emu_active/` que se borra al cerrar.
 * - Las partidas guardadas se escriben primero en `QonectaSaves/<consola>/` dentro del USB elegido (y si el árbol
 *   USB fuera de solo lectura, en `filesDir/emu_saves/<consola>/`).
 */
object EmuUsbStorage {

    private const val TAG = "QonectaEmu"
    private const val MAX_CARTRIDGE_BYTES = 32 * 1024 * 1024
    private const val TEMP_DIR = "emu_active"
    private const val FALLBACK_SAVE_DIR = "emu_saves"

    data class Entry(
        val docId: String,
        val name: String,
        val isDir: Boolean,
        val sizeBytes: Long,
    ) : Comparable<Entry> {
        override fun compareTo(other: Entry): Int {
            if (isDir != other.isDir) return if (isDir) -1 else 1
            return name.compareTo(other.name, ignoreCase = true)
        }
    }

    data class LoadedRom(
        val romName: String,
        val bytes: ByteArray,
    )

    private val zipConsoleCache = ConcurrentHashMap<String, String>()

    fun listEntries(
        ctx: Context,
        treeUri: Uri,
        parentDocId: String,
        console: EmuConsole,
    ): List<Entry>? {
        val children = queryChildren(ctx, treeUri, parentDocId) ?: return null
        val out = ArrayList<Entry>()
        for (e in children) {
            if (e.name.equals("QonectaSaves", ignoreCase = true) && e.isDir) continue
            val lower = e.name.lowercase(Locale.ROOT)
            val bigBin = e.sizeBytes > EmuConsole.MD_MAX_BYTES && lower.endsWith(".bin")
            val match = e.isDir ||
                (console.accepts(e.name) && !(console == EmuConsole.MD && bigBin)) ||
                (EmuConsole.isZip(e.name) && detectZipConsole(ctx, treeUri, e.docId) == console)
            if (match) out += e
        }
        out.sort()
        return out
    }

    private fun queryChildren(ctx: Context, treeUri: Uri, parentDocId: String): List<Entry>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        return try {
            ctx.contentResolver.query(childrenUri, projection, null, null, null)?.use { cur ->
                val list = ArrayList<Entry>()
                while (cur.moveToNext()) {
                    val docId = cur.getString(0) ?: continue
                    val name = cur.getString(1) ?: continue
                    val mime = cur.getString(2)
                    val isDir = DocumentsContract.Document.MIME_TYPE_DIR == mime
                    val size = if (cur.isNull(3)) -1L else cur.getLong(3)
                    list += Entry(docId, name, isDir, size)
                }
                list
            }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo leer la carpeta USB", e)
            null
        }
    }

    private fun detectZipConsole(ctx: Context, treeUri: Uri, docId: String): EmuConsole? {
        zipConsoleCache[docId]?.let { cached ->
            return if (cached.isEmpty()) null else runCatching { EmuConsole.valueOf(cached) }.getOrNull()
        }
        var detected = ""
        try {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            ctx.contentResolver.openInputStream(docUri)?.use { raw ->
                ZipInputStream(raw).use { z ->
                    var seen = 0
                    while (seen < 8) {
                        val ze = z.nextEntry ?: break
                        seen++
                        if (ze.isDirectory) continue
                        val c = EmuConsole.of(ze.name)
                        if (c != null) {
                            detected = c.name
                            break
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error leyendo cabecera ZIP", e)
        }
        zipConsoleCache[docId] = detected
        return if (detected.isEmpty()) null else runCatching { EmuConsole.valueOf(detected) }.getOrNull()
    }

    fun readRomBytes(
        ctx: Context,
        treeUri: Uri,
        entry: Entry,
        console: EmuConsole,
    ): LoadedRom {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.docId)
        ctx.contentResolver.openInputStream(docUri)?.use { raw ->
            if (!EmuConsole.isZip(entry.name)) {
                val bytes = readCapped(raw, MAX_CARTRIDGE_BYTES)
                return LoadedRom(entry.name, bytes)
            }
            ZipInputStream(raw).use { z ->
                while (true) {
                    val ze = z.nextEntry ?: break
                    if (ze.isDirectory || !console.accepts(ze.name)) continue
                    val romName = File(ze.name).name.ifBlank { entry.name }
                    val bytes = readCapped(z, MAX_CARTRIDGE_BYTES)
                    return LoadedRom(romName, bytes)
                }
            }
        }
        throw IllegalStateException(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_emu_no_rom, console.title, entry.name))
    }

    /** Para bsnes (SNES): escribe un único fichero temporal efímero en `cacheDir/emu_active/` tras limpiar el anterior. */
    fun prepareTempRomFile(ctx: Context, loaded: LoadedRom): File {
        cleanupTempDir(ctx)
        val dir = File(ctx.cacheDir, TEMP_DIR).apply { mkdirs() }
        val safeName = loaded.romName.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
        val file = File(dir, safeName)
        file.writeBytes(loaded.bytes)
        return file
    }

    fun prepareTempSaveDir(ctx: Context): File {
        val dir = File(File(ctx.cacheDir, TEMP_DIR), "srm")
        dir.mkdirs()
        return dir
    }

    fun cleanupTempDir(ctx: Context) {
        runCatching { File(ctx.cacheDir, TEMP_DIR).deleteRecursively() }
    }

    fun saveKeyBase(romName: String): String {
        val base = EmuConsole.title(romName).replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim()
        return base.ifEmpty { "partida" }
    }

    fun readSaveBytes(ctx: Context, treeUri: Uri, console: EmuConsole, fileName: String): ByteArray? {
        val usbDoc = findSaveDocUri(ctx, treeUri, console, fileName, createIfMissing = false)
        if (usbDoc != null) {
            runCatching {
                ctx.contentResolver.openInputStream(usbDoc)?.use { return readCapped(it, 8 * 1024 * 1024) }
            }
        }
        val local = localSaveFile(ctx, console, fileName)
        return if (local.isFile) runCatching { local.readBytes() }.getOrNull() else null
    }

    fun writeSaveBytes(ctx: Context, treeUri: Uri, console: EmuConsole, fileName: String, data: ByteArray): Boolean {
        if (data.isEmpty()) return false
        val usbDoc = findSaveDocUri(ctx, treeUri, console, fileName, createIfMissing = true)
        if (usbDoc != null) {
            val wroteUsb = runCatching {
                ctx.contentResolver.openOutputStream(usbDoc, "wt")?.use { out ->
                    out.write(data)
                    out.flush()
                    true
                } ?: false
            }.getOrDefault(false)
            if (wroteUsb) return true
        }
        return runCatching {
            val local = localSaveFile(ctx, console, fileName)
            local.parentFile?.mkdirs()
            local.writeBytes(data)
            true
        }.getOrDefault(false)
    }

    private fun localSaveFile(ctx: Context, console: EmuConsole, fileName: String): File {
        return File(File(File(ctx.filesDir, FALLBACK_SAVE_DIR), console.dir), fileName)
    }

    private fun findSaveDocUri(
        ctx: Context,
        treeUri: Uri,
        console: EmuConsole,
        fileName: String,
        createIfMissing: Boolean,
    ): Uri? {
        return try {
            val cr = ctx.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val savesDirDocId = findOrCreateSubdir(ctx, treeUri, rootDocId, rootUri, "QonectaSaves", createIfMissing)
                ?: return null
            val savesDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, savesDirDocId)
            val consoleDirDocId = findOrCreateSubdir(ctx, treeUri, savesDirDocId, savesDirUri, console.dir, createIfMissing)
                ?: return null
            val consoleDirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, consoleDirDocId)
            val existing = queryChildren(ctx, treeUri, consoleDirDocId)
                ?.firstOrNull { !it.isDir && it.name.equals(fileName, ignoreCase = true) }
            if (existing != null) {
                return DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
            }
            if (!createIfMissing) return null
            DocumentsContract.createDocument(cr, consoleDirUri, "application/octet-stream", fileName)
        } catch (e: Exception) {
            Log.w(TAG, "USB save fallback a almacenamiento local: ${e.message}")
            null
        }
    }

    private fun findOrCreateSubdir(
        ctx: Context,
        treeUri: Uri,
        parentDocId: String,
        parentUri: Uri,
        dirName: String,
        createIfMissing: Boolean,
    ): String? {
        val existing = queryChildren(ctx, treeUri, parentDocId)
            ?.firstOrNull { it.isDir && it.name.equals(dirName, ignoreCase = true) }
        if (existing != null) return existing.docId
        if (!createIfMissing) return null
        val created = DocumentsContract.createDocument(
            ctx.contentResolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            dirName,
        ) ?: return null
        return DocumentsContract.getDocumentId(created)
    }

    private fun readCapped(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qz_emu_too_big, (maxBytes / (1024 * 1024)).toString()))
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
