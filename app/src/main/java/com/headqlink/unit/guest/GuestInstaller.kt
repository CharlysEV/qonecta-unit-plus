package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.InputStream
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/**
 * The installer a guest app store talks to. What it «installs» is kept as another guest («Mis apps»): nothing is
 * installed in the car. Both ways a store has are covered: the system's install sessions ([installer]) and
 * handing the APK over to be opened ([takeInstallIntent]).
 */
internal object GuestInstaller {
    private const val TAG = GuestStore.TAG
    private const val APK_TYPE = "application/vnd.android.package-archive"

    lateinit var host: Application
    /** Tells the runtime there is one more guest. */
    var onAdded: (String) -> Unit = {}
    /** A guest's receiver class name to an instance of it, and the guest's own Application. */
    var receiver: (Intent) -> Pair<Context, BroadcastReceiver>? = { null }

    private val main = Handler(Looper.getMainLooper())
    private val nextId = AtomicInteger(1000)
    private val sessions = ConcurrentHashMap<Int, Session>()
    private val senders = ConcurrentHashMap<IBinder, Intent>()

    private class Session(val id: Int, val dir: File, val params: Any?) {
        @Volatile var progress = 0f
        val bridges = mutableListOf<Thread>()
    }

    // ------------------------------------------------------------------ sessions

    val installer: Any by lazy {
        val iface = Class.forName("android.content.pm.IPackageInstaller")
        Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args -> installerCall(method, args ?: emptyArray()) }
    }

    private fun installerCall(method: Method, a: Array<Any?>): Any? = when (method.name) {
        "createSession" -> {
            val id = nextId.incrementAndGet()
            val dir = File(host.cacheDir, "guest-install/$id").apply { deleteRecursively(); mkdirs() }
            sessions[id] = Session(id, dir, a.getOrNull(0))
            Log.i(TAG, "guest store: install session $id")
            id
        }
        "openSession" -> sessionFor(sessions[a[0] as Int] ?: throw SecurityException("No session ${a[0]}"))
        "getSessionInfo" -> sessions[a[0] as Int]?.let(::infoOf)
        "getMySessions", "getAllSessions" -> slice(sessions.values.map(::infoOf))
        "getStagedSessions" -> slice(emptyList<Any>())
        "abandonSession" -> { drop(a[0] as Int); null }
        else -> defaultFor(method)
    }

    private fun sessionFor(session: Session): Any {
        val iface = Class.forName("android.content.pm.IPackageInstallerSession")
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            val a = args ?: emptyArray()
            when (method.name) {
                "openWrite" -> openWrite(session, a[0] as String, a[1] as Long)
                "openRead" -> ParcelFileDescriptor.open(fileOf(session, a[0] as String), ParcelFileDescriptor.MODE_READ_ONLY)
                "getNames" -> session.dir.list() ?: emptyArray<String>()
                "removeSplit", "removeFile" -> null
                "setClientProgress" -> { session.progress = a[0] as Float; null }
                "addClientProgress" -> { session.progress += a[0] as Float; null }
                "commit" -> { commit(session, a.firstOrNull { it is IntentSender } as? IntentSender); null }
                "abandon" -> { drop(session.id); null }
                "getParentSessionId" -> -1
                else -> defaultFor(method)
            }
        }
    }

    private fun fileOf(session: Session, name: String): File {
        val clean = name.filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }.trimStart('.').ifEmpty { "base" }
        return File(session.dir, if (clean.endsWith(".apk")) clean else "$clean.apk")
    }

    /** The store's process writes through a small protocol of its own ([android.os.FileBridge]) unless told otherwise. */
    @android.annotation.SuppressLint("BlockedPrivateApi") // opened by GuestRuntime in this process
    private fun openWrite(session: Session, name: String, offset: Long): ParcelFileDescriptor {
        val pfd = ParcelFileDescriptor.open(
            fileOf(session, name), ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE
        )
        if (offset > 0) Os.lseek(pfd.fileDescriptor, offset, OsConstants.SEEK_SET)
        val plain = runCatching {
            PackageInstaller::class.java.getDeclaredField("ENABLE_REVOCABLE_FD").apply { isAccessible = true }.getBoolean(null)
        }.getOrDefault(false)
        if (plain) return pfd
        val bridgeClass = Class.forName("android.os.FileBridge")
        val bridge = bridgeClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance() as Thread
        bridgeClass.declaredMethods.first { it.name == "setTargetFile" }.apply { isAccessible = true }.let {
            it.invoke(bridge, if (it.parameterTypes[0] == ParcelFileDescriptor::class.java) pfd else pfd.fileDescriptor)
        }
        val client = bridgeClass.getDeclaredMethod("getClientSocket").apply { isAccessible = true }.invoke(bridge)
        bridge.start()
        synchronized(session.bridges) { session.bridges += bridge }
        return client as? ParcelFileDescriptor ?: ParcelFileDescriptor.dup(client as java.io.FileDescriptor)
    }

    private fun commit(session: Session, sender: IntentSender?) {
        thread(name = "guest-install") {
            synchronized(session.bridges) { session.bridges.toList() }.forEach { it.join(5_000) }
            val result = runCatching {
                val files = session.dir.listFiles()?.filter { it.length() > 0 }.orEmpty()
                if (files.isEmpty()) throw IllegalArgumentException(host.qg(R.string.qg_shop_no_apk))
                if (files.size == 1) add(files[0].inputStream()) else {
                    val zip = File(session.dir, "bundle.zip")
                    ZipOutputStream(zip.outputStream()).use { out ->
                        out.setLevel(0)
                        for (f in files) { out.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(out) }; out.closeEntry() }
                    }
                    add(zip.inputStream())
                }
            }
            tell(result)
            answer(session, sender, result)
            drop(session.id)
        }
    }

    private fun answer(session: Session, sender: IntentSender?, result: Result<GuestStore.Guest>) {
        sender ?: return
        val extras = Intent()
            .putExtra(PackageInstaller.EXTRA_SESSION_ID, session.id)
            .putExtra(PackageInstaller.EXTRA_STATUS, if (result.isSuccess) PackageInstaller.STATUS_SUCCESS else PackageInstaller.STATUS_FAILURE_INVALID)
            .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, result.exceptionOrNull()?.message ?: "INSTALL_SUCCEEDED")
        result.getOrNull()?.let { extras.putExtra(PackageInstaller.EXTRA_PACKAGE_NAME, it.pkg) }
        val own = binderOf(sender)?.let { senders[it] }
        val target = own?.let(receiver)
        if (own != null && target != null) {
            // A receiver declared in the guest's manifest: the system does not know it, so it is called from here.
            main.post {
                runCatching { target.second.onReceive(target.first, Intent(own).putExtras(extras)) }
                    .onFailure { Log.w(TAG, "guest store: its receiver failed", it) }
            }
        } else {
            runCatching { sender.sendIntent(host, 0, extras, null, null) }.onFailure { Log.w(TAG, "guest store not told: $it") }
        }
    }

    private fun drop(id: Int) { sessions.remove(id)?.dir?.deleteRecursively() }

    private fun infoOf(session: Session): Any {
        val info = PackageInstaller.SessionInfo::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        fun set(name: String, value: Any?) = runCatching {
            info.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(info, value)
        }
        set("sessionId", session.id)
        set("installerPackageName", host.packageName)
        set("progress", session.progress)
        set("active", true)
        set("sealed", false)
        session.params?.let { p ->
            set("appPackageName", runCatching { p.javaClass.getField("appPackageName").get(p) }.getOrNull())
        }
        return info
    }

    // ------------------------------------------------------------------ "open this APK"

    /** True when the intent asked to install an APK: it is being added to «Mis apps» and the system need not see it. */
    fun takeInstallIntent(intent: Intent): Boolean {
        val uri = intent.data ?: return false
        val asks = when (intent.action) {
            "android.intent.action.INSTALL_PACKAGE" -> true
            Intent.ACTION_VIEW -> intent.type == APK_TYPE || uri.lastPathSegment.orEmpty().endsWith(".apk", ignoreCase = true) && uri.scheme != "http" && uri.scheme != "https"
            else -> false
        }
        if (!asks) return false
        thread(name = "guest-install") {
            tell(runCatching {
                add(host.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException(host.qg(R.string.qg_cant_read_apk)))
            })
        }
        return true
    }

    // ------------------------------------------------------------------ common

    private fun add(source: InputStream): GuestStore.Guest = source.use { GuestStore.importApk(host, it) }.also {
        Log.i(TAG, "guest store: added ${it.pkg}")
        onAdded(it.pkg)
    }

    private fun tell(result: Result<GuestStore.Guest>) {
        result.exceptionOrNull()?.let { Log.w(TAG, "guest store: not added", it) }
        val text = result.fold({ guest ->
            val name = GuestStore.packageInfo(host, guest, 0)?.let { GuestStore.label(host, it) } ?: guest.pkg
            host.qg(R.string.qg_added_named, name)
        }, { host.qg(R.string.qg_add_fail, "${it.message}") })
        main.post { Toast.makeText(host, text, Toast.LENGTH_LONG).show() }
    }

    /** Remembers what a guest's PendingIntent was for; the system only keeps it, it cannot deliver it to a guest. */
    fun remember(sender: Any?, intent: Intent) {
        val binder = runCatching { sender?.javaClass?.getMethod("asBinder")?.invoke(sender) as? IBinder }.getOrNull() ?: return
        if (senders.size > 200) senders.clear()
        senders[binder] = Intent(intent)
    }

    private fun binderOf(sender: IntentSender): IBinder? = runCatching {
        val target = IntentSender::class.java.getDeclaredMethod("getTarget").apply { isAccessible = true }.invoke(sender)
        target?.javaClass?.getMethod("asBinder")?.invoke(target) as? IBinder
    }.getOrNull()

    fun slice(items: List<Any>): Any =
        Class.forName("android.content.pm.ParceledListSlice").getConstructor(List::class.java).newInstance(items)

    fun defaultFor(method: Method): Any? = GuestSystem.defaultFor(method)
}
