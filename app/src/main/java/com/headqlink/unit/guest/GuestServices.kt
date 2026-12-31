package com.headqlink.unit.guest

import android.app.Application
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import java.lang.reflect.Method

/**
 * The guest's own services (a music player, a download…), run by Unit+ inside the guest process: the system
 * never hears of them, because it would look for them in a package it does not know.
 *
 * Same life cycle the system gives a service: created on first start or bind, `onStartCommand` per start,
 * `onBind` once per kind of intent, destroyed when it is neither started nor bound. Everything runs on the main
 * thread and never inside the call that asked for it, as the system does.
 */
internal object GuestServices {
    private const val TAG = GuestStore.TAG

    /** The answer to a call taken over here; null from [handle] means "not ours, ask the system". */
    class Handled(val value: Any?)

    private class Record(val name: ComponentName, val token: Binder) {
        var service: Service? = null
        var started = false
        var startId = 0
        var foreground = false
        /** Scheduled jobs it is doing right now ([GuestJobs]). */
        var jobs = 0
        var ownBinder: IBinder? = null
        /** What `onBind` answered for each kind of intent. */
        val binders = HashMap<Intent.FilterComparison, IBinder?>()
        /** Who is bound, by the connection's own binder, and with which kind of intent. */
        val bound = HashMap<IBinder, Pair<Any, Intent.FilterComparison>>()
    }

    private val main = Handler(Looper.getMainLooper())
    private val records = HashMap<ComponentName, Record>()
    private val connectionClass: Class<*>? by lazy { runCatching { Class.forName("android.app.IServiceConnection") }.getOrNull() }

    lateinit var host: Context
    lateinit var activityThread: Any
    /** Which guest service an intent means, if any. */
    lateinit var resolve: (Intent) -> Pair<GuestRuntime.Loaded, ServiceInfo>?
    lateinit var speakAsHost: (Context) -> Unit
    /** Readies a guest that serves others before its first service. */
    var ready: (GuestRuntime.Loaded) -> Unit = {}
    /** A guest that serves others: what it leaves in the foreground does not keep the process going. */
    var helper: (String) -> Boolean = { false }

    /** Called for every request the guest makes to the activity manager. */
    fun handle(method: Method, args: Array<Any?>): Handled? {
        when (method.name) {
            "startService" -> {
                val intent = args.firstOrNull { it is Intent } as? Intent ?: return null
                val (guest, info) = resolve(intent) ?: return null
                val name = ComponentName(info.packageName, info.name)
                main.post { start(guest, name, Intent(intent)) }
                return Handled(name)
            }
            "stopService" -> {
                val intent = args.firstOrNull { it is Intent } as? Intent ?: return null
                val (_, info) = resolve(intent) ?: return null
                val name = ComponentName(info.packageName, info.name)
                main.post { synchronized(records) { records[name] }?.let { it.started = false; destroyIfIdle(it) } }
                return Handled(1)
            }
            "bindService", "bindIsolatedService" -> {
                val intent = args.firstOrNull { it is Intent } as? Intent ?: return null
                val (guest, info) = resolve(intent) ?: return null
                val connection = args.firstOrNull { connectionClass?.isInstance(it) == true } ?: return Handled(0)
                val name = ComponentName(info.packageName, info.name)
                if (apart(info)) {
                    // bindIsolatedService(caller, token, intent, type, connection, flags, instance, package, user)
                    val i = args.indexOfFirst { it === intent }
                    args[i] = GuestChildren.assign(host, name, (if (args.size == 9) args[6] else null) as? String, asBinder(connection), intent)
                        ?: return Handled(0)
                    if (args.size == 9) args[6] = null
                    return null
                }
                main.post { bind(guest, name, Intent(intent), connection) }
                return Handled(1)
            }
            "unbindService" -> {
                val connection = args.firstOrNull { connectionClass?.isInstance(it) == true } ?: return null
                val binder = asBinder(connection) ?: return null
                GuestChildren.released(binder)
                val record = synchronized(records) { records.values.firstOrNull { binder in it.bound } } ?: return null
                main.post { unbind(record, binder) }
                return Handled(true)
            }
            "stopServiceToken" -> {
                val record = byToken(args) ?: return null
                val startId = args.firstOrNull { it is Int } as? Int ?: -1
                // stopSelf(id) only stops when no newer start is waiting, as in Android.
                if (startId >= 0 && startId != record.startId) return Handled(false)
                main.post { record.started = false; destroyIfIdle(record) }
                return Handled(true)
            }
            // setServiceForeground(name, token, id, notification, flags, type): id 0 = no longer in the foreground.
            "setServiceForeground" -> {
                val record = byToken(args) ?: return null
                val on = (args.firstOrNull { it is Int } as? Int ?: 0) != 0
                record.foreground = on && !helper(record.name.packageName)
                main.post { GuestNotices.foreground(synchronized(records) { records.values.any { it.foreground } }) }
                return Handled(null)
            }
            "getForegroundServiceType" -> return if (byToken(args) != null) Handled(0) else null
        }
        return null
    }

    /** A guest's service asked for by the system on its behalf (a notice's button, an alarm). Main thread. */
    fun startHere(intent: Intent) {
        intent.component?.let { GuestReceivers.application(it.packageName) }
        val (guest, info) = resolve(intent) ?: return
        start(guest, ComponentName(info.packageName, info.name), intent)
    }

    /** A guest's service bound by Unit+ itself (scheduled jobs, accounts), running; [jobServiceDone] lets it go. */
    fun jobService(name: ComponentName, intent: Intent = Intent().setComponent(name)): Service? {
        val (guest, info) = resolve(intent) ?: return null
        val record = obtain(guest, ComponentName(info.packageName, info.name), intent) ?: return null
        val service = record.service
        if (service != null && record.jobs++ == 0) record.ownBinder = guard(name, "onBind") { service.onBind(intent) }
        return service
    }

    fun lastBinder(name: ComponentName): IBinder? = synchronized(records) { records[name] }?.ownBinder

    /** In a process of its own ([GuestChildService]): the service, and what it answers to whoever binds. */
    fun bindHere(intent: Intent): IBinder? {
        val name = intent.component ?: return null
        return jobService(name, intent)?.let { lastBinder(name) }
    }

    /** Services that only make sense in another process: a browser's pages, and what asks for a sandbox. */
    private fun apart(info: ServiceInfo): Boolean =
        info.flags and ServiceInfo.FLAG_ISOLATED_PROCESS != 0 || info.name.startsWith("org.mozilla.gecko.")

    fun jobServiceDone(name: ComponentName) {
        val record = synchronized(records) { records[name] } ?: return
        if (record.jobs > 0) record.jobs--
        destroyIfIdle(record)
    }

    private fun byToken(args: Array<Any?>): Record? = synchronized(records) {
        records.values.firstOrNull { r -> args.any { it === r.token } }
    }

    private fun asBinder(connection: Any): IBinder? =
        runCatching { connection.javaClass.getMethod("asBinder").invoke(connection) as? IBinder }.getOrNull()

    private fun start(guest: GuestRuntime.Loaded, name: ComponentName, intent: Intent) {
        val record = obtain(guest, name, intent) ?: return
        record.started = true
        record.startId++
        guard(name, "onStartCommand") { record.service?.onStartCommand(intent, 0, record.startId) }
    }

    private fun bind(guest: GuestRuntime.Loaded, name: ComponentName, intent: Intent, connection: Any) {
        val record = obtain(guest, name, intent) ?: return
        val service = record.service ?: return
        val kind = Intent.FilterComparison(intent)
        val binder = if (kind in record.binders) record.binders[kind]
        else guard(name, "onBind") { service.onBind(intent) }.also { record.binders[kind] = it }
        asBinder(connection)?.let { synchronized(records) { record.bound[it] = connection to kind } }
        if (binder == null) return
        runCatching {
            connection.javaClass.getMethod("connected", ComponentName::class.java, IBinder::class.java, Boolean::class.javaPrimitiveType)
                .invoke(connection, name, binder, false)
        }.onFailure { Log.w(TAG, "guest service ${name.shortClassName}: connection not told", it) }
    }

    private fun unbind(record: Record, connection: IBinder) {
        val (_, kind) = synchronized(records) { record.bound.remove(connection) } ?: return
        val stillBound = synchronized(records) { record.bound.values.any { it.second == kind } }
        if (!stillBound) {
            guard(record.name, "onUnbind") { record.service?.onUnbind(kind.intent) }
            record.binders.remove(kind)
        }
        destroyIfIdle(record)
    }

    private fun destroyIfIdle(record: Record) {
        if (record.started || record.jobs > 0 || synchronized(records) { record.bound.isNotEmpty() }) return
        synchronized(records) { records.remove(record.name) }
        val service = record.service ?: return
        record.service = null
        guard(record.name, "onDestroy") { service.onDestroy() }
        if (record.foreground) GuestNotices.foreground(synchronized(records) { records.values.any { it.foreground } })
        Log.i(TAG, "guest service stopped: ${record.name.shortClassName}")
    }

    /** The running service, created now if it was not: the steps Android's own `handleCreateService` takes. */
    private fun obtain(guest: GuestRuntime.Loaded, name: ComponentName, intent: Intent): Record? {
        synchronized(records) { records[name] }?.let { return it }
        ready(guest)
        val apk = guest.apk ?: run {
            Log.w(TAG, "guest service ${name.shortClassName} asked before the app was opened")
            return null
        }
        val record = Record(name, Binder())
        return runCatching {
            val apkClass = apk.javaClass
            val instrumentation = activityThread.javaClass.getMethod("getInstrumentation").invoke(activityThread)
            val app = apkClass.getMethod("makeApplication", Boolean::class.javaPrimitiveType, android.app.Instrumentation::class.java)
                .invoke(apk, false, instrumentation) as Application
            val loader = apkClass.getMethod("getClassLoader").invoke(apk) as ClassLoader
            val factory = apkClass.getMethod("getAppFactory").invoke(apk) as android.app.AppComponentFactory
            val service = factory.instantiateService(loader, name.className, intent)
            val contextClass = Class.forName("android.app.ContextImpl")
            val context = contextClass.getDeclaredMethod("createAppContext", activityThread.javaClass, apkClass)
                .apply { isAccessible = true }.invoke(null, activityThread, apk) as Context
            contextClass.getDeclaredMethod("setOuterContext", Context::class.java).apply { isAccessible = true }.invoke(context, service)
            speakAsHost(context)
            val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
            Service::class.java.declaredMethods.first { it.name == "attach" && it.parameterTypes.size == 6 }
                .apply { isAccessible = true }
                .invoke(service, context, activityThread, name.className, record.token, app, manager)
            record.service = service
            synchronized(records) { records[name] = record }
            service.onCreate()
            Log.i(TAG, "guest service running: ${name.shortClassName}")
            record
        }.onFailure {
            synchronized(records) { records.remove(name) }
            Log.e(TAG, "guest service ${name.shortClassName} could not start", (it as? java.lang.reflect.InvocationTargetException)?.targetException ?: it)
        }.getOrNull()
    }

    /** A guest's mistake in one of its service callbacks stays the guest's: logged, never thrown into Unit+'s plumbing. */
    private fun <T> guard(name: ComponentName, what: String, block: () -> T): T? =
        runCatching(block).onFailure { Log.e(TAG, "guest service ${name.shortClassName}.$what failed", it) }.getOrNull()
}
