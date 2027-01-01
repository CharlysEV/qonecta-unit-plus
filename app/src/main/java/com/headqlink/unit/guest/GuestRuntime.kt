package com.headqlink.unit.guest

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.content.pm.Signature
import android.os.Bundle
import android.os.Handler
import android.net.Uri
import android.os.IBinder
import android.os.Message
import android.os.PersistableBundle
import android.os.Process
import android.util.Log
import android.view.WindowManager
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

/**
 * Runs a guest app (an APK kept by [GuestStore]) inside Unit+'s `:guest` process, without installing it in the
 * car. Lab only; written against Android 11, the C10's system.
 *
 * How: the system only ever sees Unit+'s own [GuestStubActivity]. When the order to create that screen reaches
 * this process, it is swapped for the guest's screen ([swapLaunch]); from there Android itself builds the guest's
 * code, resources and Application from our copy of the APK, because the package manager it asks is ours too
 * ([packageManagerCall]). Screens the guest opens later go out as the stub again ([toStub]).
 */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
object GuestRuntime {
    private const val TAG = GuestStore.TAG
    /** `ActivityThread.H.EXECUTE_TRANSACTION`. */
    private const val EXECUTE_TRANSACTION = 159
    private const val GMS = "com.google.android.gms"
    private const val STORE = "com.android.vending"
    /** Guests that serve the others: the free stand-ins for Google's services and store (microG). */
    private val HELPERS = setOf(GMS, STORE)
    private const val GET_ANY_SIGNATURE = 0x40 or 0x08000000
    private const val LAUNCH_ITEM = "android.app.servertransaction.LaunchActivityItem"
    private const val ALL_COMPONENTS = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
        PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA or
        PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS

    class Loaded(val guest: GuestStore.Guest, val info: PackageInfo, val manifest: GuestManifest.Parsed?) {
        /** Android's `LoadedApk` for the guest. Android only keeps it weakly: held here so there is ever just one. */
        @Volatile var apk: Any? = null
        @Volatile var app: Application? = null
        /** Pieces of itself the guest has turned on or off, kept between runs. */
        val switches = ConcurrentHashMap<String, Int>().also { map ->
            runCatching { switchFile.readLines().forEach { l -> l.split(' ').let { map[it[0]] = it[1].toInt() } } }
        }
        private val switchFile get() = java.io.File(guest.dir, "switches.txt")

        @Synchronized
        fun switch(name: String, state: Int) {
            if (switches.put(name, state) == state) return
            runCatching { switchFile.writeText(switches.entries.joinToString("\n") { "${it.key} ${it.value}" }) }
        }
        val authorities: Map<String, ProviderInfo> = info.providers.orEmpty()
            .flatMap { p -> p.authority.orEmpty().split(';').filter { it.isNotEmpty() }.map { it to p } }.toMap()
    }

    /** On in its manifest, unless the guest itself has switched it since. */
    private fun isOn(c: ComponentInfo): Boolean = when (loaded[c.packageName]?.switches?.get(c.name)) {
        null, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> c.enabled
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        else -> false
    }

    private lateinit var host: Application
    private lateinit var activityThread: Any
    private val loaded = ConcurrentHashMap<String, Loaded>()
    /** Every guest in «Mis apps», running or not: for a guest that asks, they are the installed apps. */
    private val kept: MutableSet<String> = ConcurrentHashMap.newKeySet()
    /** Guests whose code runs in this process; replaced only at the next start. */
    private val running: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @JvmStatic
    fun install(app: Application) {
        host = app
        GuestSlots.settle()
        val opened = HiddenApiBypass.addHiddenApiExemptions("")
        Log.i(TAG, "guest runtime starting (internals opened: $opened)")
        val threadClass = Class.forName("android.app.ActivityThread")
        activityThread = threadClass.getDeclaredMethod("currentActivityThread").invoke(null)!!
        GuestServices.host = app
        GuestServices.activityThread = activityThread
        GuestNotices.host = app
        GuestNotices.guestContext = { current()?.app }
        GuestJobs.host = app
        GuestDisk.hostPackage = app.packageName
        GuestTasks.hostPackage = app.packageName
        GuestInput.screenOf(app)
        GuestContent.owned = { authority -> loaded.values.any { authority in it.authorities } }
        GuestReceivers.application = ::applicationOf
        GuestReceivers.targets = ::manifestReceivers
        GuestAccounts.folder = { current()?.guest?.dir }
        GuestAccounts.googleFolder = { if (googleOn) loaded[GMS]?.guest?.dir else null }
        GuestServices.ready = { if (it.apk == null) helperReady(it) }
        GuestServices.helper = { it in HELPERS && it != currentPkg }
        GuestAccounts.guestPackage = { current()?.guest?.pkg.orEmpty() }
        GuestAccounts.makers = ::accountMakers
        GuestServices.resolve = ::guestService
        GuestServices.speakAsHost = ::speakAsHost
        GuestInstaller.host = app
        GuestInstaller.onAdded = { kept += it; if (it !in running) loaded.remove(it) }
        GuestInstaller.receiver = ::receiverOf
        GuestStore.list(app).mapTo(kept) { it.pkg }
        step("system services") { hookServiceManager() }
        step("permissions") {
            // Asked for before our filter was there: asked for again. "Does my app hold this?" goes through here.
            threadClass.getDeclaredField("sPermissionManager").apply { isAccessible = true }.set(null, null)
            val again = threadClass.getMethod("getPermissionManager").invoke(null)
            app.packageManager.javaClass.getDeclaredField("mPermissionManager").apply { isAccessible = true }.set(app.packageManager, again)
        }
        step("package manager") { hookPackageManager(threadClass) }
        step("activity task manager") {
            hookSingleton("android.app.ActivityTaskManager", "IActivityTaskManagerSingleton", "android.app.IActivityTaskManager")
        }
        step("activity manager") {
            hookSingleton("android.app.ActivityManager", "IActivityManagerSingleton", "android.app.IActivityManager")
        }
        step("window session") { hookWindowSession() }
        step("launch") { hookLaunch(threadClass) }
        step("instrumentation") { hookInstrumentation(threadClass) }
        step("failures") { endQuietly() }
    }

    /**
     * A guest in a window that fails: for Android it is a crash of Unit+, and it closes the screen underneath as well
     * («Mis apps», or the panel with Android Auto). Its screens are closed and its process ended here instead; the
     * failure is already in the log by then (Android writes it before asking anybody).
     */
    private fun endQuietly() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (GuestInput.place == null) { before?.uncaughtException(thread, error); return@setDefaultUncaughtExceptionHandler }
            runCatching { Log.e(TAG, "guest failed: ${currentPkg}", error) }
            runCatching { GuestInput.screens().forEach { runCatching { it.finish() } } }
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }

    private inline fun step(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.e(TAG, "guest runtime: $name hook failed", it) }
    }

    // ------------------------------------------------------------------ guests

    private fun load(pkg: String): Loaded? {
        loaded[pkg]?.let { return it }
        val guest = GuestStore.find(host, pkg) ?: return null
        val info = GuestStore.packageInfo(host, guest, ALL_COMPONENTS) ?: return null
        return Loaded(guest, info, GuestStore.manifest(host, guest)).also {
            info.applicationInfo?.let { a -> a.sharedLibraryFiles = GuestStore.sharedLibraries(it.manifest?.libraries.orEmpty(), a.targetSdkVersion) }
            loaded[pkg] = it
            Log.i(TAG, "guest loaded: $pkg ${info.versionName} (${info.activities?.size ?: 0} screens)")
        }
    }

    /** The guest this process is for: the last one whose Application was started. */
    @Volatile private var currentPkg: String? = null
    private fun current(): Loaded? = currentPkg?.let(loaded::get)

    /** A permission the guest itself made up (to keep others out): it holds it, the system never heard of it. */
    private fun ownPermission(name: String): Boolean = loaded.values.any { g ->
        name.startsWith(g.guest.pkg + ".") || g.info.permissions?.any { it.name == name } == true
    }

    private fun <T : ComponentInfo> Array<T>?.named(className: String): T? = this?.firstOrNull { it.name == className }

    // ------------------------------------------------------------------ package manager

    private fun hookPackageManager(threadClass: Class<*>) {
        val real = threadClass.getDeclaredMethod("getPackageManager").invoke(null)!!
        val iface = Class.forName("android.content.pm.IPackageManager")
        val proxy = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            packageManagerCall(real, method, args)
        }
        threadClass.getDeclaredField("sPackageManager").apply { isAccessible = true }.set(null, proxy)
        // The host's PackageManager object was built before this and holds the real one.
        val pm = host.packageManager
        runCatching { pm.javaClass.getDeclaredField("mPM").apply { isAccessible = true }.set(pm, proxy) }
            .onFailure { Log.w(TAG, "host PackageManager keeps the real service: ${it.message}") }
    }

    /** Answers for a guest as if it were installed; everything else goes to the real package manager. */
    private fun packageManagerCall(real: Any, method: Method, args: Array<Any?>?): Any? {
        val a = args ?: emptyArray()
        a.forEach { v -> if (v is String && v in kept && !loaded.containsKey(v)) load(v) }
        when (method.name) {
            // Unit+ may not install in the car, and Android answers a store that only asks with an exception: Aptoide
            // closed at start. A guest's installs do not go to the car but to «Mis apps».
            "canRequestPackageInstalls" -> return true
            // Google Play turns away a store that says it runs in a car («App not supported»: Netflix through Aurora), and
            // these are the apps of a phone: no guest is told that this is a car.
            "hasSystemFeature" -> if (GuestSystem.carOnly(a.firstOrNull { it is String } as? String)) return false
            "getSystemSharedLibraryNames" -> (forward(real, method, args) as? Array<*>)?.let { names ->
                return names.filterIsInstance<String>().filterNot(GuestSystem::carOnly).toTypedArray()
            }
            "getSystemAvailableFeatures" -> {
                val all = forward(real, method, args) ?: return null
                val list = all.javaClass.getMethod("getList").invoke(all) as List<*>
                return GuestInstaller.slice(list.filterNotNull().filterNot { GuestSystem.carOnly((it as? android.content.pm.FeatureInfo)?.name) })
            }
            "getPackageInstaller" -> return GuestInstaller.installer
            // Google Play services turn a guest away (its name does not belong to our uid) with an exception most apps
            // do not expect. For a guest there are none, as in the C10: apps have a way out for that.
            // With microG among the guests, it answers for them.
            "getPackageInfo", "getApplicationInfo", "getServiceInfo" -> if (!googleOn && a.any { it in HELPERS || (it as? ComponentName)?.packageName in HELPERS }) return null
            "resolveService" -> if (!googleOn && a.any { (it as? Intent)?.`package` in HELPERS }) return null
            "checkPermission" -> if ((a.getOrNull(0) as? String)?.let(::ownPermission) == true) return PackageManager.PERMISSION_GRANTED
            // Several libraries look up the uid that calls them and expect to find their own app under it.
            "getPackagesForUid" -> if (a.getOrNull(0) == Process.myUid() && loaded.isNotEmpty())
                return (listOfNotNull(currentPkg) + (loaded.keys - currentPkg.orEmpty()) + host.packageName).toTypedArray()
            "getNameForUid" -> if (a.getOrNull(0) == Process.myUid()) currentPkg?.let { return it }
            "resolveContentProvider" -> (a.getOrNull(0) as? String)?.let { name -> loaded.values.firstNotNullOfOrNull { it.authorities[name] } }?.let { return it }
        }
        val pkg = a.firstOrNull { it is String && loaded.containsKey(it) } as? String
        val component = a.firstOrNull { it is ComponentName && loaded.containsKey(it.packageName) } as? ComponentName
        val guest = loaded[pkg ?: component?.packageName ?: ""]
        if (guest != null) {
            when (method.name) {
                "getPackageInfo" -> {
                    val flags = (a.getOrNull(1) as? Number)?.toInt() ?: 0
                    // Signatures and the like are not in the cached copy: read them when asked.
                    return if (flags and ALL_COMPONENTS.inv() == 0) guest.info
                    else (GuestStore.packageInfo(host, guest.guest, flags) ?: guest.info).also { if (flags and GET_ANY_SIGNATURE != 0) signedAs(guest, it) }
                }
                "getApplicationInfo" -> return guest.info.applicationInfo
                "getActivityInfo" -> component?.let { return guest.info.activities.named(it.className) }
                "getReceiverInfo" -> component?.let { return guest.info.receivers.named(it.className) }
                "getServiceInfo" -> component?.let { return guest.info.services.named(it.className) }
                "getProviderInfo" -> component?.let { return guest.info.providers.named(it.className) }
                "getPackageUid" -> return Process.myUid()
                "getInstallerPackageName" -> return null
                "isPackageAvailable" -> return true
                "getComponentEnabledSetting" -> return component?.let { guest.switches[it.className] } ?: PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                "setComponentEnabledSetting" -> {
                    val state = a.firstOrNull { it is Int } as? Int
                    if (component != null && state != null) guest.switch(component.className, state)
                    return null
                }
                "getApplicationEnabledSetting" -> return PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                "setApplicationEnabledSetting", "notifyPackageUse", "notifyDexLoad" ->
                    return null
            }
            // Anything else about the guest (permissions, target SDK…): what holds for Unit+ holds for it.
            if (pkg != null) for (i in a.indices) if (a[i] == pkg) a[i] = host.packageName
        }
        if (method.name == "resolveIntent" || method.name == "queryIntentActivities") {
            (a.firstOrNull { it is Intent } as? Intent)?.let { intent ->
                intent.`package`?.let { if (it in kept) load(it) }
                guestTarget(intent)?.let { target ->
                    val info = loaded[target.packageName]?.info?.activities.named(target.className)
                    if (info != null) {
                        val found = ResolveInfo().apply { activityInfo = info }
                        return if (method.name == "resolveIntent") found else GuestInstaller.slice(listOf(found))
                    }
                }
            }
        }
        when (method.name) {
            // "What is installed in this device?" An app counts on being on that list itself (Amazon's do).
            "getInstalledPackages", "getInstalledApplications", "queryContentProviders", "getPackagesHoldingPermissions" -> current()?.let { me ->
                val own: List<Any> = when (method.name) {
                    "getInstalledApplications" -> listOfNotNull(me.info.applicationInfo)
                    "queryContentProviders" -> me.info.providers.orEmpty().filter { a.getOrNull(0) == null || it.processName == a[0] }
                    else -> listOf(me.info)
                }
                val rest = forward(real, method, args) ?: return GuestInstaller.slice(own)
                val list = rest.javaClass.getMethod("getList").invoke(rest) as List<*>
                return GuestInstaller.slice(list.filterNotNull() + own)
            }
        }
        val kind = when (method.name) {
            "resolveService", "queryIntentServices" -> "service"
            "queryIntentReceivers", "queryBroadcastReceivers" -> "receiver"
            else -> null
        }
        if (kind != null) (a.firstOrNull { it is Intent } as? Intent)?.let { intent ->
            intent.`package`?.let { if (it in kept) load(it) }
            val found = components(kind, intent)
            if (found.isNotEmpty()) return if (method.name == "resolveService") found[0] else GuestInstaller.slice(found)
        }
        return try { forward(real, method, args) } catch (e: Exception) {
            (GuestSystem.refused("package", method, e) ?: throw e).value
        }
    }

    /** The guest's services or receivers an intent is for: by class, or (naming the package) by what they answer. */
    private fun components(kind: String, intent: Intent): List<ResolveInfo> {
        fun Loaded.of(className: String): ResolveInfo? = if (kind == "service")
            info.services.named(className)?.takeIf(::isOn)?.let { ResolveInfo().apply { serviceInfo = it } }
        else info.receivers.named(className)?.takeIf(::isOn)?.let { ResolveInfo().apply { activityInfo = it } }
        intent.component?.let { c -> return listOfNotNull(loaded[c.packageName]?.of(c.className)) }
        val guest = loaded[intent.`package` ?: return emptyList()] ?: return emptyList()
        return guest.manifest?.all(kind, intent.action, intent.categories.orEmpty(), intent.scheme).orEmpty().mapNotNull { guest.of(it) }
    }

    // ------------------------------------------------------------------ Google's services

    /** microG is among the guests and working in this process. */
    @Volatile private var googleOn = false

    /** Before a guest that uses Google starts: its stand-in, if the driver has added it. Without it, there is no Google. */
    private fun startGoogle(guest: Loaded) {
        if (googleOn || GMS !in kept || guest.guest.pkg in HELPERS || guestProcess != mainProcess(guest)) return
        if (guest.info.applicationInfo?.metaData?.containsKey("com.google.android.gms.version") != true) return
        val google = load(GMS) ?: return
        googleOn = true
        if (STORE in kept) load(STORE)
        runCatching { helperReady(google) }.onFailure { googleOn = false; Log.e(TAG, "guest: microG did not start", it) }
        Log.i(TAG, "guest: Google's services by microG: $googleOn")
    }

    private fun mainProcess(guest: Loaded): String = guest.info.applicationInfo?.processName ?: guest.guest.pkg

    private fun helperReady(guest: Loaded) {
        prepareApk(guest, DEFAULT_COMPAT)
        startApplication(guest)
    }

    /**
     * Apps check that Google's services are signed by Google. microG says in its manifest whose signature it stands
     * in for; that is what a guest is told. Only inside this process, and only of microG.
     */
    private fun signedAs(guest: Loaded, info: PackageInfo) {
        if (guest.guest.pkg !in HELPERS) return
        val signature = guest.info.applicationInfo?.metaData?.getString("fake-signature")?.let { runCatching { Signature(it) }.getOrNull() } ?: return
        @Suppress("DEPRECATION")
        info.signatures = arrayOf(signature)
        runCatching {
            val details = Class.forName("android.content.pm.PackageParser\$SigningDetails")
                .getConstructor(Array<Signature>::class.java, Int::class.javaPrimitiveType).newInstance(arrayOf(signature), 2)
            info.signingInfo = android.content.pm.SigningInfo::class.java.getDeclaredConstructor(details.javaClass).apply { isAccessible = true }.newInstance(details)
        }.onFailure { Log.w(TAG, "guest signature: $it") }
    }

    private fun manifestReceivers(intent: Intent): List<ComponentName> =
        components("receiver", intent).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }

    /** The guest's Application, started if the process was born for something other than a screen. */
    private fun applicationOf(pkg: String): Application? {
        val guest = load(pkg) ?: return null
        return guest.app ?: runCatching {
            prepareApk(guest, DEFAULT_COMPAT)
            startApplication(guest)
            guest.app
        }.onFailure { Log.e(TAG, "guest $pkg could not start", it) }.getOrNull()
    }

    private val DEFAULT_COMPAT: Any? by lazy {
        Class.forName("android.content.res.CompatibilityInfo").getField("DEFAULT_COMPATIBILITY_INFO").get(null)
    }

    /** For [GuestChildService]: a guest's service in this process, with its Application. */
    @JvmStatic
    fun childBinder(intent: Intent): IBinder? {
        val name = intent.component ?: return null
        val guest = load(name.packageName) ?: return null
        val info = guest.info.services.named(name.className) ?: return null
        prepareApk(guest, DEFAULT_COMPAT, info.processName)
        startApplication(guest)
        return GuestServices.bindHere(intent)
    }

    private fun accountMakers(): List<GuestAccounts.Maker> =
        listOfNotNull(current(), loaded[GMS].takeIf { googleOn }).distinct().flatMap(::accountMakers)

    private fun accountMakers(guest: Loaded): List<GuestAccounts.Maker> {
        val app = guest.app ?: return emptyList()
        return guest.info.services.orEmpty().mapNotNull { s ->
            val res = s.metaData?.getInt("android.accounts.AccountAuthenticator") ?: 0
            if (res == 0) return@mapNotNull null
            runCatching {
                app.resources.getXml(res).use { x ->
                    while (x.next() != org.xmlpull.v1.XmlPullParser.START_TAG) { /* up to the first tag */ }
                    val ns = GuestManifest.ANDROID_NS
                    val typeRes = x.getAttributeResourceValue(ns, "accountType", 0)
                    val type = if (typeRes != 0) app.getString(typeRes) else x.getAttributeValue(ns, "accountType")
                    GuestAccounts.Maker(type, ComponentName(s.packageName, s.name), x.getAttributeResourceValue(ns, "label", 0),
                        x.getAttributeResourceValue(ns, "icon", 0), x.getAttributeResourceValue(ns, "smallIcon", 0))
                }
            }.onFailure { Log.w(TAG, "guest account maker ${s.name}: $it") }.getOrNull()
        }
    }

    private fun forward(real: Any, method: Method, args: Array<Any?>?): Any? = try {
        if (args == null) method.invoke(real) else method.invoke(real, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException ?: e
    }

    // ------------------------------------------------------------------ activity (task) manager

    private fun hookSingleton(holderClass: String, field: String, ifaceName: String) {
        val singleton = Class.forName(holderClass).getDeclaredField(field).apply { isAccessible = true }.get(null)!!
        val singletonClass = Class.forName("android.util.Singleton")
        singletonClass.getDeclaredMethod("get").invoke(singleton)
        val instance = singletonClass.getDeclaredField("mInstance").apply { isAccessible = true }
        val real = instance.get(singleton)!!
        val iface = Class.forName(ifaceName)
        instance.set(singleton, Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            systemCall(real, method, args)
        })
    }

    /** What the guest asks of the system: its own screens leave as the stub; its package-wide broadcasts stay in. */
    private fun systemCall(real: Any, method: Method, args: Array<Any?>?): Any? {
        val name = method.name
        if (name == "getRunningAppProcesses") return forward(real, method, args).also { list ->
            val mine = (list as? List<*>)?.firstOrNull { (it as? android.app.ActivityManager.RunningAppProcessInfo)?.pid == Process.myPid() }
            (mine as? android.app.ActivityManager.RunningAppProcessInfo)?.let { p ->
                guestProcess?.let { p.processName = it }
                // microG tells who is asking by this list when it names just one; here several apps share the process.
                currentPkg?.let { p.pkgList = (listOf(it) + (loaded.keys - it) + host.packageName).toTypedArray() }
            }
        }
        if (args == null || loaded.isEmpty()) return forward(real, method, args)
        if (name == "finishActivity") {
            // In the log for the computer: which part of the app closed its screen (many just leave without a word).
            val who = Throwable().stackTrace.map { "${it.className.substringAfterLast('.')}.${it.methodName}" }
                .dropWhile { !it.startsWith("Activity.finish") }.filterNot { it.startsWith("Activity.finish") }.take(7)
            Log.i(TAG, "guest screen closes itself: ${who.joinToString(" < ")}")
        }
        when (name) {
            // The numbers are of the guest's own resources, and the system looks them up in Unit+'s, where they are
            // something else: an animation it cannot read leaves the car's screen half way between two for good.
            "overridePendingTransition" -> for (i in args.indices) (args[i] as? Int)?.let { args[i] = GuestSystem.knownResource(it) }
            "getAppTasks" -> {
                for (i in args.indices) if ((args[i] as? String)?.let(loaded::containsKey) == true) args[i] = host.packageName
                return (forward(real, method, args) as? List<*>)?.map { if (it is IBinder) appTask(it) else it }
            }
            "getTasks", "getFilteredTasks" -> return forward(real, method, args).also { (it as? List<*>)?.forEach(GuestTasks::disguise) }
            "checkPermission", "checkPermissionWithToken" -> (args[0] as? String)?.let { if (it == ACCOUNT_MANAGER || ownPermission(it)) return PackageManager.PERMISSION_GRANTED }
            // Google's settings, in a car without Google: "there is none" instead of "not for you".
            "getContentProvider" -> if (args.any { it is String && (it.startsWith("com.google.android.gsf") || it.startsWith("$GMS.")) }) return null
        }
        // A package name told to the system must be one it knows for our uid.
        for (i in args.indices) {
            val v = args[i]
            if (v is String && loaded.containsKey(v)) args[i] = host.packageName
        }
        if (name.startsWith("startActivit")) overOwnScreen(method, args)
        when {
            name.startsWith("startActivit") -> for (i in args.indices) {
                if ((args[i] as? Intent)?.let(GuestInstaller::takeInstallIntent) == true) return 0 // START_SUCCESS
                // startActivity(…, requestCode, …): the first number. One that waits for an answer always opens a screen.
                if (args[i] is Intent && (args.firstOrNull { it is Int } as? Int ?: -1) < 0 && alreadyOpen(args[i] as Intent)) return 3 // START_DELIVERED_TO_TOP
                when (val v = args[i]) {
                    is Intent -> args[i] = toOpen(v)
                    is Array<*> -> if (v.isArrayOf<Intent>()) {
                        @Suppress("UNCHECKED_CAST")
                        val intents = v as Array<Intent>
                        for (j in intents.indices) intents[j] = toOpen(intents[j])
                    }
                    else -> Unit
                }
            }
            name.startsWith("broadcastIntent") -> {
                val i = args.indexOfFirst { it is Intent }
                val intent = args.getOrNull(i) as? Intent
                if (intent != null) {
                    if (GuestReceivers.deliver(intent, args.firstOrNull { INTENT_RECEIVER.isInstance(it) })) return 0 // BROADCAST_SUCCESS
                    // "Only inside my app": for the system, our app is Unit+.
                    if (intent.`package`?.let(loaded::containsKey) == true) args[i] = Intent(intent).setPackage(host.packageName)
                    dropOwnPermissions(args)
                }
            }
            name.startsWith("registerReceiver") -> dropOwnPermissions(args)
            name.startsWith("getIntentSender") -> return senderCall(real, method, args)
        }
        GuestInput.taskCall(name, args)?.let { return it.value }
        GuestServices.handle(method, args)?.let { return it.value }
        // Google Play services are not there for a guest (see packageManagerCall).
        if (name.startsWith("bindService") || name.startsWith("bindIsolatedService")) {
            if (args.any { it is Intent && (it.`package` in HELPERS || it.component?.packageName in HELPERS) }) return 0
        }
        // The screen it had underneath may have Unit+ or another guest over it: it comes up in its place.
        val next = if (name == "finishActivity") GuestInput.under(args.getOrNull(0) as? IBinder) else null
        return try { forward(real, method, args) } catch (e: Exception) {
            (GuestSystem.refused("activity", method, e) ?: throw e).value
        }.also { if (next != null && it == true) GuestLife.front(next) }
    }

    /** One of the guest's tasks, telling of the guest's screens. */
    private fun appTask(real: IBinder): IBinder = runCatching {
        val iface = Class.forName("android.app.IAppTask")
        val direct = Class.forName("android.app.IAppTask\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, real)!!
        asLocal(real, iface) { method, args ->
            if (method.name == "startActivity") (args?.indexOfFirst { it is Intent } ?: -1).let { if (it >= 0) args!![it] = toOpen(args[it] as Intent) }
            forward(direct, method, args).also { if (method.name == "getTaskInfo") GuestTasks.disguise(it) }
        }
    }.onFailure { Log.w(TAG, "guest task: $it") }.getOrDefault(real)

    private const val ACCOUNT_MANAGER = "android.permission.ACCOUNT_MANAGER"
    private val INTENT_RECEIVER: Class<*> by lazy { Class.forName("android.content.IIntentReceiver") }

    /**
     * A screen opened from the app and not from one of its screens: the system gives it a task of its own, and in a
     * place of Unit+ that would be another one, over everything. It goes on top of the guest's.
     */
    private fun overOwnScreen(method: Method, args: Array<Any?>) {
        if (GuestInput.place == null) return
        val i = method.parameterTypes.indexOf(IBinder::class.java)
        if (i >= 0 && args[i] == null) args[i] = GuestInput.top()?.let(GuestLife::token)
    }

    private fun alreadyOpen(intent: Intent): Boolean {
        val target = guestTarget(intent) ?: return false
        val info = loaded[target.packageName]?.info?.activities.named(target.className) ?: return false
        return GuestTasks.reuse(target, info, intent, GuestInput.place != null)
    }

    /** "Only from/to who holds my permission": nobody holds one the system does not know, not even the guest. */
    private fun dropOwnPermissions(args: Array<Any?>) {
        for (i in args.indices) when (val v = args[i]) {
            is String -> if (ownPermission(v)) args[i] = null
            is Array<*> -> if (v.isArrayOf<String>() && v.any { it is String && ownPermission(it) })
                args[i] = v.filterIsInstance<String>().filterNot(::ownPermission).toTypedArray()
        }
    }

    /** "Do this for me later" (PendingIntent): what it is for only exists here, so it goes out as one of ours. */
    private fun senderCall(real: Any, method: Method, args: Array<Any?>): Any? {
        val i = args.indexOfFirst { it is Array<*> && it.isArrayOf<Intent>() }
        val given = (args.getOrNull(i) as? Array<*>)?.filterIsInstance<Intent>()
        if (given.isNullOrEmpty()) return forward(real, method, args)
        val asked = Intent(given.last())
        val type = args.firstOrNull { it is Int } as? Int ?: 0
        args[i] = given.map { senderIntent(type, it) }.toTypedArray()
        return forward(real, method, args).also { GuestInstaller.remember(it, asked) }
    }

    private fun senderIntent(type: Int, intent: Intent): Intent = when (type) {
        1 -> manifestReceivers(intent).firstOrNull()?.let { GuestRelay.wrap(host.packageName, GuestSlots.mine.receiver, Intent(intent).setComponent(it)) }
            ?: if (intent.`package`?.let(loaded::containsKey) == true) Intent(intent).setPackage(host.packageName) else intent
        2 -> toStub(intent)
        4, 5 -> guestService(intent)?.let { (_, info) ->
            GuestRelay.wrap(host.packageName, GuestSlots.mine.relay, Intent(intent).setComponent(ComponentName(info.packageName, info.name)))
        } ?: intent
        else -> intent
    }

    /** The guest's own screen an intent points at, by class or (inside the package) by action. */
    private fun guestTarget(intent: Intent): ComponentName? {
        intent.component?.let { return it.takeIf { c -> loaded.containsKey(c.packageName) } }
        val action = intent.action ?: return null
        val pkg = intent.`package`
        if (action == Intent.ACTION_VIEW && (pkg == null || pkg == currentPkg)) ownLink(intent.data)?.let { return it }
        // Without a package, only the app's own actions: "open a web page" must still reach the car's browser.
        val candidates = if (pkg != null) listOfNotNull(loaded[pkg])
        else if (action.startsWith("android.")) emptyList() else loaded.values.toList()
        for (guest in candidates) {
            val cls = guest.manifest?.activityFor(action, intent.categories.orEmpty(), intent.scheme) ?: continue
            return ComponentName(guest.guest.pkg, cls)
        }
        return null
    }

    /** The guest's screen for a link that is its own (`myapp:…`, or a web address it says is its): no one else in the car knows it. */
    private fun ownLink(uri: Uri?): ComponentName? {
        val me = current() ?: return null
        val link = me.manifest?.linkFor(uri?.scheme?.lowercase() ?: return null, uri.host, uri.path) ?: return null
        return ComponentName(me.guest.pkg, link.className)
    }

    /**
     * A page the guest wanted in a browser has led to [uri]: when that is one of the guest's own links, the guest gets it
     * (this is how signing in on a web page ends). [from]: the page it began with.
     */
    fun backToGuest(screen: Activity, uri: Uri, from: Uri): Boolean {
        val me = current() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val link = me.manifest?.linkFor(scheme, uri.host, uri.path) ?: return false
        if (GuestWeb.isWeb(scheme) && !GuestWeb.comesBack(uri.toString(), uri.host, from.toString(), from.host, link.narrow)) return false
        Log.i(TAG, "guest: a page came back to ${link.className} ($scheme)")
        screen.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE).setClassName(me.guest.pkg, link.className))
        return true
    }

    fun guestName(): String = current()?.let { GuestStore.label(host, it.info) }.orEmpty()

    /** The guest's own service an intent points at, by class or (inside the package) by action. */
    private fun guestService(intent: Intent): Pair<Loaded, ServiceInfo>? {
        intent.component?.let { c ->
            val guest = loaded[c.packageName] ?: return null
            return guest.info.services.named(c.className)?.let { guest to it }
        }
        val action = intent.action ?: return null
        val candidates = intent.`package`?.let { listOfNotNull(loaded[it]) } ?: loaded.values.toList()
        for (guest in candidates) {
            val cls = guest.manifest?.serviceFor(action) ?: continue
            guest.info.services.named(cls)?.let { return guest to it }
        }
        return null
    }

    /**
     * [toStub] for a screen opened now. The system only brings a task to the front when it is asked for the intent
     * that began it, which is right while that first screen is there. Once it has closed (Signal's goes through a
     * step of its own and comes back) the screen has to open again: another identity, so that it is another intent.
     */
    private fun toOpen(intent: Intent): Intent {
        val target = guestTarget(intent) ?: return webScreen(intent) ?: intent
        val cls = loaded[target.packageName]?.info?.activities.named(target.className)?.targetActivity ?: target.className
        return toStub(intent).apply { if (!GuestTasks.beganWith(cls)) identifier = "$identifier|${opened.incrementAndGet()}" }
    }

    private val opened = java.util.concurrent.atomic.AtomicInteger()

    /** "Open this page": on a screen of the guest's own ([GuestWeb]), since the car's browser could not come back to it. */
    private fun webScreen(intent: Intent): Intent? {
        if (current() == null || intent.hasExtra(GuestWeb.EXTRA_OUT) || !GuestWeb.takes(intent.action, intent.scheme, intent.type)) return null
        val place = GuestInput.place
        val stub = Intent().setClassName(host.packageName, (if (place != null) GuestSlots.mine.window else GuestSlots.mine.screen).name)
            .putExtra(GuestWeb.EXTRA_WEB, intent.dataString).setIdentifier("web|${opened.incrementAndGet()}")
        return placed(stub, intent, place)
    }

    private fun toStub(intent: Intent): Intent {
        val target = guestTarget(intent) ?: return intent
        val place = GuestInput.place
        return placed(GuestStore.stubIntent(host.packageName, Intent(intent).setComponent(target), windowed = place != null), intent, place)
    }

    private fun placed(stub: Intent, intent: Intent, place: android.graphics.Rect?): Intent {
        // Which screen is on top or already open is GuestTasks' to say: for the system they are all the same one.
        stub.flags = intent.flags and GuestTasks.SCREEN_FLAGS.inv()
        if (place != null) {
            // In a place of Unit+ the guest lives in Unit+'s own task (see GuestWindowView): no task of its own.
            stub.flags = stub.flags and GuestInput.TASK_FLAGS.inv()
            stub.putExtra(GuestInput.EXTRA_PLACE, place).putExtra(GuestInput.EXTRA_HOST, GuestInput.host)
                .putExtra(GuestInput.EXTRA_BARS, GuestInput.bars).putExtra(GuestInput.EXTRA_SHARED, GuestInput.shared)
        }
        return stub
    }

    // ------------------------------------------------------------------ every other system service

    /**
     * Android keeps the system services a process has asked for in one map. Ours hands each of them out
     * behind a filter ([serviceCall]), so whatever service the guest reaches for, the package name it gives
     * is Unit+'s. Services already asked for before this point keep talking directly (they have their own
     * hooks above where it matters).
     */
    private fun hookServiceManager() {
        val manager = Class.forName("android.os.ServiceManager")
        val field = manager.getDeclaredField("sCache").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val known = field.get(null) as Map<String, IBinder>
        val raw = manager.getDeclaredMethod("rawGetService", String::class.java).apply { isAccessible = true }
        field.set(null, ServiceMap(known) { name -> raw.invoke(null, name) as? IBinder })
    }

    private class ServiceMap(
        private val known: Map<String, IBinder>,
        private val fetch: (String) -> IBinder?,
    ) : HashMap<String, IBinder>() {
        @Synchronized
        override fun get(key: String): IBinder? {
            super.get(key)?.let { return it }
            val real = known[key] ?: runCatching { fetch(key) }.getOrNull() ?: return null
            val filtered = if (key in OWN_HOOKS) real else runCatching { filterService(key, real) }
                .onFailure { Log.w(TAG, "service $key left unfiltered: $it") }.getOrDefault(real)
            super.put(key, filtered)
            return filtered
        }
    }

    private val RESULT_RECEIVER: Class<*> by lazy { Class.forName("com.android.internal.os.IResultReceiver") }
    private val AUTOFILL_ANSWER: Method by lazy {
        RESULT_RECEIVER.getMethod("send", Int::class.javaPrimitiveType, android.os.Bundle::class.java)
    }

    /** Hooked on their own, with more than names to change. */
    private val OWN_HOOKS = setOf("activity", "activity_task", "package")

    /**
     * The service's binder, answering "which interface are you?" with a filtered one. Native services
     * (sound mixer, screen composer…) have no Java interface and take no package names: left as they are.
     */
    private fun filterService(name: String, real: IBinder): IBinder {
        val descriptor = real.interfaceDescriptor ?: return real
        val stub = runCatching { Class.forName("$descriptor\$Stub") }.getOrNull() ?: return real
        val iface = runCatching { Class.forName(descriptor) }.getOrNull()?.takeIf { it.isInterface } ?: return real
        val direct = stub.getDeclaredMethod("asInterface", IBinder::class.java).invoke(null, real) ?: return real
        return asLocal(real, iface) { method, args -> serviceCall(name, direct, method, args) }
    }

    /** The same binder, answering "which interface are you?" with [answer] in the middle. */
    private fun asLocal(real: IBinder, iface: Class<*>, answer: (Method, Array<Any?>?) -> Any?): IBinder {
        val filtered = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args -> answer(method, args) }
        return Proxy.newProxyInstance(IBinder::class.java.classLoader, arrayOf(IBinder::class.java)) { _, method, args ->
            if (method.name == "queryLocalInterface") filtered else forward(real, method, args)
        } as IBinder
    }

    /** The receiver of a guest an intent names, ready to be called, with the guest's Application. */
    private fun receiverOf(intent: Intent): Pair<Context, android.content.BroadcastReceiver>? {
        val name = intent.component ?: return null
        val guest = loaded[name.packageName] ?: return null
        val app = guest.app ?: return null
        if (guest.info.receivers.named(name.className) == null) return null
        return runCatching {
            app to app.classLoader.loadClass(name.className).getDeclaredConstructor().newInstance() as android.content.BroadcastReceiver
        }.onFailure { Log.w(TAG, "guest receiver ${name.shortClassName}: $it") }.getOrNull()
    }

    /**
     * Touching a text field asks the autofill service who fills it in, and waits up to 5 s for the answer on
     * the main thread. For an activity the system does not know the answer never comes, so every text field
     * froze the guest until "not responding". It is told at once that nobody fills it in.
     */
    private fun autofillCall(method: Method, args: Array<Any?>?): Any? {
        args?.firstOrNull { RESULT_RECEIVER.isInstance(it) }?.let { AUTOFILL_ANSWER.invoke(it, 0, null) }
        return GuestInstaller.defaultFor(method)
    }

    private fun serviceCall(service: String, real: Any, method: Method, args: Array<Any?>?): Any? {
        if (method.declaringClass == Any::class.java || method.name == "asBinder" || loaded.isEmpty()) return forward(real, method, args)
        when (service) {
            "autofill" -> return autofillCall(method, args)
            "jobscheduler" -> return GuestJobs.handle(method, args)
            "account" -> return GuestAccounts.handle(method, args).value
            "content" -> GuestContent.handle(method, args)?.let { return it.value }
            "permissionmgr" -> if (method.name.startsWith("check") && (args?.getOrNull(0) as? String)?.let(::ownPermission) == true) return PackageManager.PERMISSION_GRANTED
            GuestKeys.SERVICE -> if (args != null) currentPkg?.let { GuestKeys.rename(it, args) }
        }
        GuestSystem.answer(service, method, args)?.let { return it.value }
        if (args != null) {
            for (i in args.indices) {
                val v = args[i]
                if (v is String && loaded.containsKey(v)) args[i] = host.packageName
                // The keyboard only opens for a window of a package that is the caller's.
                if (v is android.view.inputmethod.EditorInfo && v.packageName != null && loaded.containsKey(v.packageName)) v.packageName = host.packageName
            }
            if (service == "notification") GuestNotices.handle(method, args)?.let { return it.value }
        }
        return try { forward(real, method, args) } catch (e: Exception) {
            (GuestSystem.refused(service, method, e) ?: throw e).value
        }.let { if (service == "mount") GuestDisk.volumes(method, it) else it }
    }

    // ------------------------------------------------------------------ windows

    /** Every window says which package it belongs to; for the system, the guest's windows are Unit+'s. */
    private fun hookWindowSession() {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val real = global.getDeclaredMethod("getWindowSession").invoke(null)!!
        val iface = Class.forName("android.view.IWindowSession")
        val proxy = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            if (args != null && loaded.isNotEmpty()) for (i in args.indices) {
                val v = args[i] as? WindowManager.LayoutParams ?: continue
                if (v.packageName != null && loaded.containsKey(v.packageName)) v.packageName = host.packageName
                v.windowAnimations = GuestSystem.knownResource(v.windowAnimations)
                GuestInput.dialog(v)?.let { args[i] = it }
            }
            forward(real, method, args)
        }
        global.getDeclaredField("sWindowSession").apply { isAccessible = true }.set(null, proxy)
    }

    // ------------------------------------------------------------------ launch

    private fun hookLaunch(threadClass: Class<*>) {
        val handler = threadClass.getDeclaredField("mH").apply { isAccessible = true }.get(activityThread) as Handler
        val callbackField = Handler::class.java.getDeclaredField("mCallback").apply { isAccessible = true }
        val previous = callbackField.get(handler) as? Handler.Callback
        callbackField.set(handler, Handler.Callback { msg ->
            if (msg.what == EXECUTE_TRANSACTION) runCatching { onTransaction(msg) }
                .onFailure { Log.e(TAG, "guest launch could not be prepared", it) }.getOrNull()?.let(::startApplication)
            previous?.handleMessage(msg) ?: false
        })
    }

    private fun onTransaction(msg: Message): Loaded? {
        val transaction = msg.obj ?: return null
        GuestLife.beforeTransaction(transaction)
        val callbacks = transaction.javaClass.getDeclaredMethod("getCallbacks").apply { isAccessible = true }
            .invoke(transaction) as? List<*> ?: return null
        var opened: Loaded? = null
        for (item in callbacks) if (item != null && item.javaClass.name == LAUNCH_ITEM) swapLaunch(item)?.let { opened = it }
        return opened
    }

    /** The stub's launch order becomes the guest screen's: its intent and its ActivityInfo. */
    private fun swapLaunch(item: Any): Loaded? {
        val intentField = item.javaClass.getDeclaredField("mIntent").apply { isAccessible = true }
        val stub = intentField.get(item) as? Intent ?: return null
        stub.setExtrasClassLoader(host.classLoader)
        val guestIntent = stub.getParcelableExtra<Intent>(GuestStore.EXTRA_GUEST_INTENT)
        if (guestIntent == null && !stub.hasExtra(GuestWeb.EXTRA_WEB)) return null
        GuestInput.arriving(
            stub.getParcelableExtra(GuestInput.EXTRA_PLACE),
            stub.getBundleExtra(GuestInput.EXTRA_HOST),
            stub.getIntExtra(GuestInput.EXTRA_BARS, 0),
            stub.getBooleanExtra(GuestInput.EXTRA_SHARED, false),
        )
        GuestInput.zoom = stub.getIntExtra(GuestInput.EXTRA_ZOOM, GuestInput.zoom)
        val at = stub.getParcelableExtra<android.graphics.Rect>(GuestInput.EXTRA_PLACE)
        if (at != null) GuestLife.fitLaunch(item, at) else GuestLife.zoomLaunch(item)
        val target = guestIntent?.component ?: return null
        val guest = load(target.packageName)
        val info = guest?.info?.activities.named(target.className)
        if (guest == null || info == null) {
            Log.e(TAG, "guest screen not found: $target")
            return null
        }
        prepareApk(guest, item.javaClass.getDeclaredField("mCompatInfo").apply { isAccessible = true }.get(item))
        intentField.set(item, guestIntent)
        item.javaClass.getDeclaredField("mInfo").apply { isAccessible = true }.set(item, ActivityInfo(info))
        Log.i(TAG, "guest screen: ${target.flattenToShortString()}")
        return guest
    }

    /**
     * The guest's Application, before its first screen is even built, as Android does for an installed app: many
     * screens use it in their constructor. An error here is the guest's and closes it, with its cause in sight.
     */
    private fun startApplication(guest: Loaded) {
        if (guest.app != null) return
        startGoogle(guest)
        val apk = guest.apk ?: return
        val instrumentation = activityThread.javaClass.getMethod("getInstrumentation").invoke(activityThread)
        try {
            apk.javaClass.getMethod("makeApplication", Boolean::class.javaPrimitiveType, Instrumentation::class.java).invoke(apk, false, instrumentation)
        } catch (e: InvocationTargetException) {
            throw e.targetException ?: e
        }
    }

    /**
     * Builds Android's `LoadedApk` for the guest before Android does, and marks it the way Android marks
     * system code loaded into another app's process: every context made from it then names this process's
     * package (Unit+) to the system, from its very first call, while the guest still sees its own name.
     */
    private fun prepareApk(guest: Loaded, compatInfo: Any?, process: String? = null) {
        if (guest.apk != null) return
        val helper = guest.guest.pkg in HELPERS && currentPkg != null
        if (!helper) currentPkg = guest.guest.pkg
        // What old apps may still do depends on the age they declare, and the process was born with Unit+'s.
        if (!helper) runCatching {
            val vm = Class.forName("dalvik.system.VMRuntime")
            vm.getMethod("setTargetSdkVersion", Int::class.javaPrimitiveType)
                .invoke(vm.getMethod("getRuntime").invoke(null), guest.info.applicationInfo!!.targetSdkVersion)
        }.onFailure { Log.w(TAG, "target sdk: $it") }
        runCatching { host.getExternalFilesDir("sd") }
        val own = ApplicationInfo(guest.info.applicationInfo)
        val apk = activityThread.javaClass
            .getDeclaredMethod("getPackageInfoNoCheck", ApplicationInfo::class.java, Class.forName("android.content.res.CompatibilityInfo"))
            .invoke(activityThread, own, compatInfo)!!
        val kept = apk.javaClass.getDeclaredField("mApplicationInfo").apply { isAccessible = true }.get(apk) as ApplicationInfo
        kept.uid = Process.SYSTEM_UID
        guest.apk = apk
        if (!helper) nameProcess(process ?: mainProcess(guest))
    }

    /**
     * The process goes by the guest's name for the guest: many apps start one thing or another by it, and some
     * (Spotify) stop when it is not one of theirs. The system keeps knowing it as Unit+'s `:guest`.
     */
    private fun nameProcess(name: String) {
        guestProcess = name
        runCatching {
            val bound = activityThread.javaClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }.get(activityThread)!!
            bound.javaClass.getDeclaredField("processName").apply { isAccessible = true }.set(bound, name)
        }.onFailure { Log.w(TAG, "process name: $it") }
        runCatching { Process::class.java.getDeclaredMethod("setArgV0", String::class.java).invoke(null, name) }
            .onFailure { Log.w(TAG, "process title: $it") }
    }

    @Volatile private var guestProcess: String? = null

    // ------------------------------------------------------------------ instrumentation

    private fun hookInstrumentation(threadClass: Class<*>) {
        val field = threadClass.getDeclaredField("mInstrumentation").apply { isAccessible = true }
        val base = field.get(activityThread) as Instrumentation
        val mine = GuestInstrumentation()
        for (f in Instrumentation::class.java.declaredFields) {
            if (Modifier.isStatic(f.modifiers)) continue
            runCatching { f.isAccessible = true; f.set(mine, f.get(base)) }
        }
        field.set(activityThread, mine)
        GuestTasks.instrumentation = mine
        GuestLife.instrumentation = mine
        GuestLife.activityThread = activityThread
    }

    private class GuestInstrumentation : Instrumentation() {
        override fun newApplication(cl: ClassLoader, className: String, context: Context): Application {
            speakAsHost(context)
            return super.newApplication(cl, className, context).also { app -> loaded[context.packageName]?.app = app }
        }

        override fun callApplicationOnCreate(app: Application) {
            if (loaded.containsKey(app.packageName)) {
                running += app.packageName
                // Libraries ask the process for "the application": in this process that is the guest's.
                if (app.packageName == currentPkg) runCatching {
                    activityThread.javaClass.getDeclaredField("mInitialApplication").apply { isAccessible = true }
                        .set(activityThread, app)
                }.onFailure { Log.w(TAG, "initial application: ${it.message}") }
                runCatching { installProviders(app) }.onFailure { Log.w(TAG, "guest providers: ${it.message}") }
            }
            super.callApplicationOnCreate(app)
        }

        override fun callActivityOnDestroy(activity: Activity) {
            GuestTasks.destroyed(activity)
            GuestInput.destroyed(activity)
            GuestLife.destroyed(activity)
            GuestTab.destroyed(activity)
            super.callActivityOnDestroy(activity)
        }

        override fun callActivityOnResume(activity: Activity) {
            GuestInput.resumed(activity)
            GuestTab.resumed(activity)
            if (!GuestLife.resume(activity)) super.callActivityOnResume(activity)
        }

        override fun callActivityOnPause(activity: Activity) {
            if (!GuestLife.pause(activity)) super.callActivityOnPause(activity)
        }

        override fun callActivityOnNewIntent(activity: Activity, intent: Intent?) {
            // "Come to the front" is between Unit+ and the system.
            if (intent != null && intent.component?.packageName == host.packageName && intent.hasExtra(GuestLife.EXTRA_FRONT)) return
            super.callActivityOnNewIntent(activity, intent)
        }

        override fun callActivityOnCreate(activity: Activity, icicle: Bundle?) {
            GuestTasks.created(activity)
            GuestInput.created(activity)
            GuestLife.releaseOthers(activity)
            speakAsHost(activity.baseContext)
            super.callActivityOnCreate(activity, icicle)
        }

        override fun callActivityOnCreate(activity: Activity, icicle: Bundle?, persistentState: PersistableBundle?) {
            GuestTasks.created(activity)
            GuestInput.created(activity)
            GuestLife.releaseOthers(activity)
            speakAsHost(activity.baseContext)
            super.callActivityOnCreate(activity, icicle, persistentState)
        }

        override fun onException(obj: Any?, e: Throwable): Boolean {
            Log.e(TAG, "guest failed in ${obj?.javaClass?.name}", e)
            return false
        }
    }

    /**
     * The guest's context keeps answering with the guest's package name to the guest itself, but tells the
     * system "Unit+": the system checks that the name belongs to our uid, and the guest's does not.
     */
    private fun speakAsHost(context: Context?) {
        var impl = context
        while (impl is ContextWrapper) impl = impl.baseContext
        if (impl == null || !loaded.containsKey(impl.packageName)) return
        val hostName = host.packageName
        for (name in arrayOf("mBasePackageName", "mOpPackageName")) {
            runCatching { impl.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(impl, hostName) }
                .onFailure { Log.w(TAG, "context $name: ${it.message}") }
        }
        runCatching {
            val resolver = impl.contentResolver
            android.content.ContentResolver::class.java.getDeclaredField("mPackageName")
                .apply { isAccessible = true }.set(resolver, hostName)
        }.onFailure { Log.w(TAG, "resolver package: ${it.message}") }
    }

    /** As Android does before Application.onCreate: the guest's own content providers, created in this process. */
    private fun installProviders(app: Application) {
        val guest = loaded[app.packageName] ?: return
        // A process apart gets only its own, as in Android; the guest's main one also does for those it has none for.
        val main = app.packageName != currentPkg || guestProcess == mainProcess(guest)
        val providers = guest.info.providers.orEmpty()
            .filter { !it.authority.isNullOrEmpty() && isOn(it) && (main || it.multiprocess || it.processName == guestProcess) }
            .sortedByDescending { it.initOrder }
        if (providers.isEmpty()) return
        val install = activityThread.javaClass.declaredMethods
            .firstOrNull { it.name == "installProvider" && it.parameterTypes.size == 6 }
            ?.apply { isAccessible = true } ?: return
        for (provider in providers) {
            runCatching { install.invoke(activityThread, app, null, provider, false, true, true) }
                .onFailure { Log.w(TAG, "guest provider ${provider.name}: ${(it as? InvocationTargetException)?.targetException ?: it}") }
        }
        Log.i(TAG, "guest providers ready: ${providers.size}")
    }
}
