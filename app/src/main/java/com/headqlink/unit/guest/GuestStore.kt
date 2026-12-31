package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Guest apps: APKs the driver brings on a USB stick, kept in Unit+'s private storage and run inside Unit+
 * (see [GuestRuntime]) without being installed in the car.
 *
 * Each guest has its own folder: `files/guests/<package>/` with `base.apk`, `lib/<processor>/` (its native
 * libraries for this car) and `data/` (what the app itself saves).
 */
object GuestStore {
    const val TAG = "QuGuest"
    const val EXTRA_GUEST_INTENT = "qu.guest.intent"

    class Guest(val pkg: String, val dir: File) {
        val apk: File get() = File(dir, "base.apk")
        val libRoot: File get() = File(dir, "lib")
        /** As in an installed app, the folder says the processor: Android tells foreign code by it. */
        val libDir: File get() = libRoot.listFiles()?.singleOrNull { it.isDirectory } ?: libRoot
        val dataDir: File get() = File(dir, "data")
        /** Pieces of an app that comes split (.xapk / .apks): pictures for this screen, languages, native code. */
        val splitsDir: File get() = File(dir, "splits")
        val splits: List<File> get() = splitsDir.listFiles()?.filter { it.name.endsWith(".apk") }?.sortedBy { it.name }.orEmpty()
        /** Written at import: "ok", "none" (no native code) or "missing" (native code, but not for this car). */
        val abiState: String get() = runCatching { File(dir, "abi.txt").readText().trim() }.getOrDefault("none")
    }

    private val manifests = ConcurrentHashMap<String, GuestManifest.Parsed>()

    fun root(ctx: Context): File = File(ctx.filesDir, "guests")

    fun list(ctx: Context): List<Guest> =
        root(ctx).listFiles()?.filter { it.isDirectory && File(it, "base.apk").isFile }?.map { Guest(it.name, it) }
            ?.sortedBy { it.pkg }.orEmpty()

    /** Room left where the guests live. */
    fun freeSpace(ctx: Context): Long = ctx.filesDir.usableSpace

    /**
     * What an import must leave untouched: Android itself starts to complain below 5 % of the disk (some 450 MB in
     * a C10, whose apps share less than 9 GB).
     */
    const val KEEP_FREE = 700_000_000L

    /** Pure: how much is missing to keep an app of [size] bytes and its native code unpacked ([copies] times its size), 0 when it fits. */
    internal fun missing(free: Long, size: Long, copies: Double): Long = ((size * copies).toLong() + KEEP_FREE - free).coerceAtLeast(0L)

    /** Throws with a message for the driver when the app does not fit, once what Unit+ no longer needs is gone. */
    fun checkRoom(ctx: Context, size: Long, copies: Double) {
        if (missing(freeSpace(ctx), size, copies) > 0) dropLeftovers(ctx)
        val short = missing(freeSpace(ctx), size, copies)
        Log.i(TAG, "room: free ${freeSpace(ctx) / 1_000_000} MB, app ${size / 1_000_000} MB, missing ${short / 1_000_000} MB")
        if (short > 0) throw IllegalStateException(ctx.qg(R.string.qg_no_room, (short / 1_000_000 + 1).toString()))
    }

    /** Old versions of Unit+ already downloaded and installers cut short. An hour old at least: nobody is using them. */
    private fun dropLeftovers(ctx: Context) {
        val old = System.currentTimeMillis() - 3_600_000
        listOf("ota_apks", "guest-install").flatMap { File(ctx.cacheDir, it).listFiles().orEmpty().toList() }
            .plus(ctx.cacheDir.listFiles { f -> f.name.startsWith("tienda-") }.orEmpty())
            .filter { it.lastModified() < old }.forEach { it.deleteRecursively() }
    }

    fun find(ctx: Context, pkg: String): Guest? =
        Guest(pkg, File(root(ctx), pkg)).takeIf { safeName(pkg) && it.apk.isFile }

    /** A package name is used as a folder name: nothing but what a package name may hold. */
    fun safeName(pkg: String): Boolean = pkg.isNotEmpty() && pkg.all { it.isLetterOrDigit() || it == '.' || it == '_' }

    /**
     * Copies an APK into the store. Also takes the split packages sites hand out (.xapk, .apks): the base
     * APK plus its pieces. Throws with a message for the driver when it is not something we can use.
     */
    fun importApk(ctx: Context, source: InputStream): Guest = keep(ctx) { tmp -> tmp.outputStream().use { out -> source.copyTo(out) } }

    /** The same with a file of ours, which is moved: no second copy while it is being kept. */
    fun importFile(ctx: Context, file: File): Guest = keep(ctx) { tmp ->
        if (!file.renameTo(tmp)) file.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
    }

    private fun keep(ctx: Context, bring: (File) -> Unit): Guest {
        val root = root(ctx).apply { mkdirs() }
        // What an import cut short (the car switched off) left behind.
        root.listFiles { f -> f.name.startsWith("import-") && System.currentTimeMillis() - f.lastModified() > 3_600_000 }?.forEach { it.deleteRecursively() }
        val tmp = File(root, "import-${System.nanoTime()}.tmp")
        val unpacked = File(root, "${tmp.name}.d")
        var fresh: File? = null
        try {
            bring(tmp)
            var base = tmp
            var splits = emptyList<File>()
            if (ctx.packageManager.getPackageArchiveInfo(tmp.path, 0) == null) {
                val bundle = unpackBundle(ctx, tmp, unpacked) ?: throw IllegalArgumentException(tooNew(ctx, tmp, unpacked) ?: ctx.qg(R.string.qg_not_apk))
                base = bundle.first
                splits = bundle.second
            }
            val info = ctx.packageManager.getPackageArchiveInfo(base.path, 0)
                ?: throw IllegalArgumentException(ctx.qg(R.string.qg_not_apk))
            val pkg = info.packageName
            if (!safeName(pkg) || pkg == ctx.packageName) throw IllegalArgumentException(ctx.qg(R.string.qg_bad_pkg, "$pkg"))
            val shipped = nativeAbis(listOf(base) + splits)
            if (shipped.isNotEmpty() && processAbis().none { it in shipped }) throw IllegalArgumentException(wrongAbi(ctx, shipped.toList()))
            val guest = Guest(pkg, File(root, pkg))
            // Same package again = update: the app's own data stays.
            if (!guest.dir.exists()) fresh = guest.dir
            guest.dir.mkdirs()
            guest.libRoot.deleteRecursively()
            guest.splitsDir.deleteRecursively()
            guest.apk.delete()
            if (!base.renameTo(guest.apk)) throw IllegalStateException(ctx.qg(R.string.qg_no_save, "APK"))
            guest.apk.setReadOnly()
            if (splits.isNotEmpty()) guest.splitsDir.mkdirs()
            for (split in splits) {
                val target = File(guest.splitsDir, split.name)
                if (!split.renameTo(target)) throw IllegalStateException(ctx.qg(R.string.qg_no_save, split.name))
                target.setReadOnly()
            }
            guest.dataDir.mkdirs()
            File(guest.dir, "abi.txt").writeText(extractNativeLibs(guest))
            manifests.remove(pkg)
            fresh = null
            return guest
        } finally {
            tmp.delete()
            unpacked.deleteRecursively()
            // Cut short half way: an app without its native code would stay in the list and never open.
            fresh?.deleteRecursively()
        }
    }

    /** "This version is for a newer Android", when that is why the APK (or the ones in the package) cannot be read. */
    private fun tooNew(ctx: Context, file: File, unpacked: File): String? = (listOf(file) + unpacked.listFiles().orEmpty()).firstNotNullOfOrNull { apk ->
        runCatching {
            ZipFile(apk).use { zip -> zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { GuestAxml.minSdk(it.readBytes()) } }
        }.getOrNull()?.takeIf { it > Build.VERSION.SDK_INT }
    }?.let { ctx.qg(R.string.qg_too_new, GuestAxml.androidName(it), Build.VERSION.RELEASE) }

    /**
     * A split package is a zip of APKs: one is the base (the only one the package manager reads on its own),
     * the rest are pieces named after what they carry. Pieces with native code for another processor are left out.
     * Returns the base and the pieces, each piece named `<split>.apk`, or null when the zip holds no app.
     */
    private fun unpackBundle(ctx: Context, zipFile: File, into: File): Pair<File, List<File>>? {
        val apks = runCatching {
            ZipFile(zipFile).use { zip ->
                val entries = zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".apk") && !it.name.startsWith("standalones/") }.toList()
                into.mkdirs()
                entries.mapIndexed { i, entry ->
                    val out = File(into, "$i.apk")
                    zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                    entry.name.substringAfterLast('/').removeSuffix(".apk") to out
                }
            }
        }.getOrNull().orEmpty()
        val bases = apks.filter { ctx.packageManager.getPackageArchiveInfo(it.second.path, 0) != null }
        val base = bases.firstOrNull { it.first == "base" || it.first == "base-master" }
            ?: bases.maxByOrNull { it.second.length() } ?: return null
        val ours = processAbis().map { it.replace('-', '_') }.toSet()
        val abiPieces = apks.filter { it !in bases }.mapNotNull { splitAbi(it.first) }
        if (abiPieces.isNotEmpty() && abiPieces.none { it in ours }) throw IllegalArgumentException(wrongAbi(ctx, abiPieces.map { it.replace('_', '-') }))
        val pieces = apks.filter { it !in bases } // other complete APKs in the zip (universal, standalone) are not pieces
            .filter { (name, _) -> splitAbi(name)?.let { it in ours } ?: true }
            .mapNotNull { (name, file) ->
                val clean = name.filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }.ifEmpty { return@mapNotNull null }
                File(into, "$clean.apk").takeIf { file.renameTo(it) }
            }
        return base.second to pieces
    }

    /**
     * The processors whose native code can run in Unit+'s process. Not every processor the device takes:
     * Unit+ runs as 64-bit, and a 64-bit process cannot load 32-bit code even where the car could run it.
     */
    internal fun processAbis(): List<String> =
        (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS).toList()

    /** The processors an APK's native code is built for (lib/<abi>/…so). */
    private fun nativeAbis(apks: List<File>): Set<String> = apks.flatMap { apk ->
        runCatching {
            ZipFile(apk).use { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    .map { it.name.removePrefix("lib/").substringBefore('/') }.toSet()
            }
        }.getOrDefault(emptySet())
    }.toSet()

    private fun wrongAbi(ctx: Context, shipped: List<String>): String =
        ctx.qg(R.string.qg_need_abi, shipped.distinct().joinToString(), processAbis().first())

    /** The processor a piece's native code is for, from its name (config.arm64_v8a, base-x86_64…), or null. */
    internal fun splitAbi(name: String): String? {
        val tail = name.substringAfterLast("config.", name).substringAfter("base-")
        return tail.takeIf { it in KNOWN_ABIS }
    }

    private val KNOWN_ABIS = setOf("arm64_v8a", "armeabi_v7a", "armeabi", "x86", "x86_64", "mips", "mips64")

    fun remove(ctx: Context, pkg: String) {
        GuestSlots.stop(ctx, pkg)
        GuestDiary.forget(ctx, pkg)
        find(ctx, pkg)?.dir?.deleteRecursively()
        manifests.remove(pkg)
    }

    /** Native libraries for the first of this device's ABIs that the APK ships. */
    private fun extractNativeLibs(guest: Guest): String {
        val zips = (listOf(guest.apk) + guest.splits).map { ZipFile(it) }
        try {
            val libs = zips.flatMap { zip ->
                zip.entries().asSequence().filter { !it.isDirectory && it.name.startsWith("lib/") && it.name.endsWith(".so") }
                    .map { zip to it }.toList()
            }
            if (libs.isEmpty()) return "none"
            val abi = processAbis().firstOrNull { a -> libs.any { it.second.name.startsWith("lib/$a/") } } ?: return "missing"
            val into = File(guest.libRoot, isa(abi)).apply { mkdirs() }
            for ((zip, entry) in libs.filter { it.second.name.startsWith("lib/$abi/") }) {
                val name = entry.name.substringAfterLast('/')
                if (name.isEmpty() || name.contains("..")) continue
                val out = File(into, name)
                out.delete()
                zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                out.setReadOnly()
            }
            return "ok"
        } finally {
            zips.forEach { runCatching { it.close() } }
        }
    }

    /** Pure: what Android calls the folder of a processor's code in an installed app. */
    internal fun isa(abi: String): String = when (abi) {
        "arm64-v8a" -> "arm64"
        "armeabi-v7a", "armeabi" -> "arm"
        else -> abi
    }

    /**
     * The code the system lends to apps that ask for it, or that are old enough to take it for granted
     * (what the package manager adds by itself when it installs them).
     */
    fun sharedLibraries(names: List<String>, targetSdk: Int): Array<String> {
        val all = LinkedHashSet(names)
        if (targetSdk < 28) all += "org.apache.http.legacy"
        if (targetSdk < 30) all += "android.test.base"
        if ("android.test.runner" in all) all += "android.test.mock"
        val folders = listOf("/system/framework", "/system_ext/framework", "/product/framework", "/vendor/framework")
        return all.mapNotNull { n -> folders.map { File(it, "$n.jar") }.firstOrNull { it.isFile }?.path }.toTypedArray()
    }

    /**
     * What the package manager would say about the guest if it were installed, with its paths pointing at
     * our copy and at the guest's own data folder.
     */
    fun packageInfo(ctx: Context, guest: Guest, flags: Int): PackageInfo? {
        val info = runCatching { ctx.packageManager.getPackageArchiveInfo(guest.apk.path, flags) }
            .onFailure { Log.w(TAG, "could not read ${guest.pkg}: ${it.message}") }.getOrNull() ?: return null
        val app = info.applicationInfo ?: return null
        fixPaths(app, guest)
        followHostNetworkRules(app, ctx.applicationInfo)
        info.activities?.forEach { it.applicationInfo = app }
        info.services?.forEach { it.applicationInfo = app }
        info.receivers?.forEach { it.applicationInfo = app }
        info.providers?.forEach { it.applicationInfo = app }
        return info
    }

    /**
     * Two apps in one process must agree on their network rules: when they differ and one names rules for
     * single sites, Android stops the second at start ("Found multiple conflicting per-domain rules"; ABRP does
     * this). The guest goes by Unit+'s rules, as it already goes by its permissions.
     */
    private fun followHostNetworkRules(app: ApplicationInfo, host: ApplicationInfo) {
        runCatching { ApplicationInfo::class.java.getField("networkSecurityConfigRes").setInt(app, 0) }
            .onFailure { Log.d(TAG, "network rules of ${app.packageName}: ${it.message}") }
        val clear = ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC
        app.flags = (app.flags and clear.inv()) or (host.flags and clear)
    }

    private fun fixPaths(app: ApplicationInfo, guest: Guest) {
        app.sourceDir = guest.apk.path
        app.publicSourceDir = guest.apk.path
        app.dataDir = guest.dataDir.path
        app.nativeLibraryDir = guest.libDir.path
        val splits = guest.splits
        if (splits.isNotEmpty()) {
            // The system adds these to the app's resources, as it does for an app installed in pieces.
            app.splitNames = splits.map { it.name.removeSuffix(".apk") }.toTypedArray()
            app.splitSourceDirs = splits.map { it.path }.toTypedArray()
            app.splitPublicSourceDirs = app.splitSourceDirs
        }
        app.uid = Process.myUid()
        if (app.processName.isNullOrEmpty()) app.processName = guest.pkg
        // Not in the public API; they only resolve inside the guest process, where GuestRuntime opened them.
        for (name in arrayOf("credentialProtectedDataDir", "deviceProtectedDataDir")) {
            runCatching { ApplicationInfo::class.java.getField(name).set(app, guest.dataDir.path) }
        }
        for (name in arrayOf("scanSourceDir", "scanPublicSourceDir")) {
            runCatching { ApplicationInfo::class.java.getField(name).set(app, guest.apk.path) }
        }
    }

    fun label(ctx: Context, info: PackageInfo): String =
        runCatching { ctx.packageManager.getApplicationLabel(info.applicationInfo!!).toString() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: info.packageName

    fun icon(ctx: Context, info: PackageInfo): Drawable? =
        runCatching { ctx.packageManager.getApplicationIcon(info.applicationInfo!!) }.getOrNull()

    /** The guest's manifest (screens and the intents they answer), read from the APK itself. */
    fun manifest(ctx: Context, guest: Guest): GuestManifest.Parsed? {
        manifests[guest.pkg]?.let { return it }
        val info = packageInfo(ctx, guest, 0) ?: return null
        val resources = runCatching { ctx.packageManager.getResourcesForApplication(info.applicationInfo!!) }
            .onFailure { Log.w(TAG, "no resources for ${guest.pkg}: ${it.message}") }.getOrNull() ?: return null
        // The APK is one of the asset sources (the platform's own come first): ask each until the manifest is the guest's.
        for (cookie in 1..12) {
            val parsed = runCatching {
                resources.assets.openXmlResourceParser(cookie, "AndroidManifest.xml").use { xml ->
                    GuestManifest.parse(xml) { raw ->
                        if (raw.startsWith("@")) raw.drop(1).toIntOrNull()?.let { id -> runCatching { resources.getString(id) }.getOrNull() } else raw
                    }
                }
            }.getOrNull() ?: continue
            if (parsed.pkg == guest.pkg) {
                manifests[guest.pkg] = parsed
                return parsed
            }
        }
        Log.w(TAG, "manifest of ${guest.pkg} not found among its assets")
        return null
    }

    /**
     * The intent the system sees: Unit+'s borrowed screen, carrying the guest's real intent. Each guest screen under
     * a name of its own: for the system two equal intents are the same screen, and asked for a "new task" it would
     * only bring forward the one there is (Audible stayed at its start-up picture and left).
     */
    fun stubIntent(hostPackage: String, guestIntent: Intent, windowed: Boolean = false, slot: GuestSlots.Slot = GuestSlots.mine): Intent =
        Intent().setClassName(hostPackage, (if (windowed) slot.window else slot.screen).name)
            .putExtra(EXTRA_GUEST_INTENT, guestIntent).setIdentifier(GuestRelay.identity(guestIntent))

    /** The intent that opens a guest as a launcher would, or null when it has no screen. */
    fun launchIntent(ctx: Context, guest: Guest, windowed: Boolean = false): Intent? {
        val cls = manifest(ctx, guest)?.launcher()
            ?: packageInfo(ctx, guest, PackageManager.GET_ACTIVITIES)?.activities?.firstOrNull()?.name
            ?: return null
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(guest.pkg, cls)
        val stub = stubIntent(ctx.packageName, main, windowed, GuestSlots.take(ctx, guest.pkg))
            .putExtra(GuestInput.EXTRA_ZOOM, GuestTaste.zoom(ctx, guest.pkg))
        // Full screen: a task of its own. In a place of Unit+: on top of the screen that opens it, same task.
        return if (windowed) stub else stub.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }

    /** True when the app declares Google Play services: most of those do not work as a guest (no Google in the car). */
    fun wantsGoogleServices(ctx: Context, guest: Guest): Boolean =
        packageInfo(ctx, guest, PackageManager.GET_META_DATA)?.applicationInfo?.metaData
            ?.containsKey("com.google.android.gms.version") == true
}
