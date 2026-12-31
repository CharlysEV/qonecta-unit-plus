package com.headqlink.unit.guest

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.IBinder
import android.util.Log
import android.view.MotionEvent
import android.view.Window
import android.view.inputmethod.InputMethodManager
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap

/**
 * Guest process side of two apps sharing the screen. For the system they are screens of one task, and only the one
 * on top is running: the other would stop its video as soon as the driver touches its neighbour. Here the guest is
 * told what the driver sees instead: while it is in view, it goes on; and each guest learns the size of its half,
 * so that it draws itself as on a screen like that.
 */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi")
internal object GuestLife {
    /** In an order to a screen already open: "come to the front", nothing for the guest to read. */
    const val EXTRA_FRONT = "qu.guest.front"
    private const val TAG = GuestStore.TAG

    lateinit var activityThread: Any
    lateinit var instrumentation: Instrumentation

    /** Screens the system believes paused and the guest does not know about. */
    private val held = WeakHashMap<Activity, Boolean>()
    /** Screens the system has running. */
    private val running = WeakHashMap<Activity, Boolean>()
    private val listening = WeakHashMap<Activity, Boolean>()

    private val called by lazy { Activity::class.java.getDeclaredField("mCalled").apply { isAccessible = true } }

    /** Pure: whether a pause of the system's is only "the other half was touched". */
    fun onlyLostFocus(shared: Boolean, inView: Boolean, topOfGuest: Boolean, leaving: Boolean): Boolean =
        shared && inView && topOfGuest && !leaving

    /** The system pauses [activity]; true when the guest is not to be told. */
    fun pause(activity: Activity): Boolean {
        running.remove(activity)
        val hold = !telling && onlyLostFocus(GuestInput.shared, GuestInput.place?.isEmpty == false, GuestInput.top() === activity, activity.isFinishing)
        if (hold) {
            held[activity] = true
            called.setBoolean(activity, true)
        }
        return hold
    }

    /** The system resumes [activity]; true when the guest never knew it had stopped running. */
    fun resume(activity: Activity): Boolean {
        running[activity] = true
        if (held.remove(activity) == null) return false
        called.setBoolean(activity, true)
        return true
    }

    /** Tells the guest, late, of the pause kept from it: its screen is really going (or another of its own covers it). */
    fun release(activity: Activity) {
        if (held.remove(activity) == null) return
        telling = true
        runCatching { instrumentation.callActivityOnPause(activity) }.onFailure { Log.w(TAG, "guest late pause: $it") }
        telling = false
    }

    private var telling = false

    fun releaseOthers(but: Activity) = held.keys.toList().forEach { if (it !== but) release(it) }

    fun destroyed(activity: Activity) {
        held.remove(activity)
        running.remove(activity)
    }

    /** Before the system stops or ends a screen: what comes next only makes sense to a guest that was told the pause. */
    fun beforeTransaction(transaction: Any) {
        if (held.isEmpty()) return
        val end = transaction.javaClass.getDeclaredMethod("getLifecycleStateRequest").apply { isAccessible = true }.invoke(transaction) ?: return
        val name = end.javaClass.simpleName
        if (name != "StopActivityItem" && name != "DestroyActivityItem") return
        val token = transaction.javaClass.getDeclaredMethod("getActivityToken").apply { isAccessible = true }.invoke(transaction) as? IBinder ?: return
        held.keys.toList().firstOrNull { token(it) === token }?.let(::release)
    }

    private val tokenField by lazy { Activity::class.java.getDeclaredField("mToken").apply { isAccessible = true } }
    fun token(a: Activity) = tokenField.get(a) as? IBinder

    // ------------------------------------------------------------------ coming to the front

    /** The guest's screen on top of the task again: the keyboard and "back" go to whoever is there. */
    fun front(activity: Activity) {
        runCatching {
            activity.startActivity(frontIntent(GuestTasks.hostPackage, GuestSlots.mine))
        }.onFailure { Log.w(TAG, "guest to the front: $it") }
    }

    /** The system finds a screen by its class, and every guest has its own: the topmost of that guest's comes up. */
    fun frontIntent(hostPackage: String, slot: GuestSlots.Slot): Intent =
        Intent().setClassName(hostPackage, slot.window.name).putExtra(EXTRA_FRONT, true)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    fun isRunning(activity: Activity) = running.containsKey(activity)

    /** Touched while its neighbour is the one on top: it comes up, and the keyboard with it if a text field was touched. */
    fun listen(activity: Activity) {
        val window = activity.window ?: return
        if (listening.put(activity, true) != null) return
        val inner = window.callback ?: return
        var typing = false
        window.callback = Proxy.newProxyInstance(GuestLife::class.java.classLoader, arrayOf(Window.Callback::class.java)) { _, method: Method, args: Array<Any?>? ->
            when (method.name) {
                "dispatchTouchEvent" -> if ((args?.get(0) as? MotionEvent)?.actionMasked == MotionEvent.ACTION_DOWN &&
                    GuestInput.shared && !isRunning(activity) && !activity.isFinishing) { typing = true; front(activity) }
            }
            val result = try { method.invoke(inner, *(args ?: emptyArray())) } catch (e: InvocationTargetException) { throw e.targetException ?: e }
            if (method.name == "onWindowFocusChanged" && args?.get(0) == true && typing) {
                typing = false
                val field = activity.currentFocus
                if (field?.onCheckIsTextEditor() == true) field.post {
                    activity.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
                }
            }
            result
        } as Window.Callback
    }

    // ------------------------------------------------------------------ the size of its place

    /** Pure: [full] (the whole screen's) as a screen of [width] x [height] pixels would have it, drawn at [zoom] percent. */
    fun sized(full: Configuration, width: Int, height: Int, zoom: Int = GuestTaste.NORMAL): Configuration = Configuration(full).apply {
        val dpi = if (densityDpi > 0) densityDpi * zoom / 100 else return@apply
        densityDpi = dpi
        screenWidthDp = width * 160 / dpi
        screenHeightDp = height * 160 / dpi
        smallestScreenWidthDp = minOf(screenWidthDp, screenHeightDp)
        orientation = if (width > height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        val size = when {
            smallestScreenWidthDp >= 720 -> Configuration.SCREENLAYOUT_SIZE_XLARGE
            smallestScreenWidthDp >= 480 -> Configuration.SCREENLAYOUT_SIZE_LARGE
            else -> Configuration.SCREENLAYOUT_SIZE_NORMAL
        }
        screenLayout = (screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK.inv()) or size
    }

    fun fit(full: Configuration, at: Rect): Configuration = sized(full, at.width(), at.height(), GuestInput.zoom).also { c ->
        runCatching {
            val window = Configuration::class.java.getDeclaredField("windowConfiguration").apply { isAccessible = true }.get(c)!!
            for (set in arrayOf("setBounds", "setAppBounds"))
                window.javaClass.getMethod(set, Rect::class.java).invoke(window, Rect(at))
        }.onFailure { Log.w(TAG, "guest size: $it") }
    }

    /** The launch order of a screen in a place: it is born knowing its size. */
    fun fitLaunch(item: Any, at: Rect) {
        if (at.isEmpty) return
        runCatching {
            fun field(name: String) = item.javaClass.getDeclaredField(name).apply { isAccessible = true }
            val whole = field("mCurConfig").get(item) as Configuration
            full = Configuration(whole)
            val over = field("mOverrideConfig")
            val own = fit(Configuration(whole).apply { (over.get(item) as? Configuration)?.let(::updateFrom) }, at)
            over.set(item, own)
            tellProcess(own)
            sizeTold = Rect(at)
            zoomTold = GuestInput.zoom
        }.onFailure { Log.w(TAG, "guest size at launch: $it") }
    }

    /** The launch order of a screen with the whole screen for itself: only how big it draws is its own. */
    fun zoomLaunch(item: Any) {
        if (GuestInput.zoom == GuestTaste.NORMAL) return
        runCatching {
            fun field(name: String) = item.javaClass.getDeclaredField(name).apply { isAccessible = true }
            val whole = field("mCurConfig").get(item) as Configuration
            val over = field("mOverrideConfig")
            val now = Configuration(whole).apply { (over.get(item) as? Configuration)?.let(::updateFrom) }
            val own = sized(now, now.screenWidthDp * now.densityDpi / 160, now.screenHeightDp * now.densityDpi / 160, GuestInput.zoom)
            over.set(item, own)
            tellProcess(own)
        }.onFailure { Log.w(TAG, "guest zoom at launch: $it") }
    }

    private var full: Configuration? = null
    private var sizeTold: Rect? = null
    private var zoomTold = GuestTaste.NORMAL

    /** The guest's application too: many measure the screen from it and not from the screen that is open. */
    private fun tellProcess(own: Configuration) {
        val seq = Configuration::class.java.getDeclaredField("seq").apply { isAccessible = true }
        val copy = Configuration(own).also { seq.setInt(it, 0) } // no number: always taken as the newest
        activityThread.javaClass.getDeclaredMethod("updatePendingConfiguration", Configuration::class.java).apply { isAccessible = true }
            .invoke(activityThread, copy)
    }

    /** The place changed size (the screen was split, or is whole again) or is drawn bigger: as Android does when a window is resized. */
    fun resized(to: Rect) {
        val told = sizeTold ?: return
        val whole = full ?: return
        if (to.isEmpty || told.width() == to.width() && told.height() == to.height() && zoomTold == GuestInput.zoom) return
        val before = sized(whole, told.width(), told.height(), zoomTold)
        // Asked for by hand: also those that say they cope and then leave everything as big as it was.
        val redraw = zoomTold != GuestInput.zoom
        sizeTold = Rect(to)
        zoomTold = GuestInput.zoom
        val own = fit(whole, to)
        val diff = before.diff(own)
        runCatching {
            val seq = Configuration::class.java.getDeclaredField("seq").apply { isAccessible = true }
            activityThread.javaClass.getDeclaredMethod("handleConfigurationChanged", Configuration::class.java).apply { isAccessible = true }
                .invoke(activityThread, Configuration(own).also { seq.setInt(it, 0) })
        }.onFailure { Log.w(TAG, "guest size of the app: ${(it as? InvocationTargetException)?.targetException ?: it}") }
        for (a in GuestInput.screens()) runCatching {
            overrideOf(a)?.setTo(own)
            activityThread.javaClass.getDeclaredMethod("handleActivityConfigurationChanged", IBinder::class.java, Configuration::class.java, Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(activityThread, token(a), own, 0)
            if (!onlyOnce(a) && (redraw || mustStartAgain(diff, handledBy(a)))) {
                Log.i(TAG, "guest window: ${a.localClassName} starts again for its new size")
                release(a)
                a.recreate()
            }
        }.onFailure { Log.w(TAG, "guest size of ${a.localClassName}: ${(it as? InvocationTargetException)?.targetException ?: it}") }
    }

    /** Pure: a screen that did not say it copes with what changed is started again by Android, with its state. */
    fun mustStartAgain(changed: Int, handled: Int): Boolean = changed and SIZE_CHANGES and coping(handled).inv() != 0

    /**
     * One that copes with another size copes with what comes with it: the C10's own bar coming and going makes the
     * place a little lower, its shorter side with it, and many games only name the size (SuperTuxKart, 31-12).
     */
    private fun coping(handled: Int): Int =
        if (handled and ActivityInfo.CONFIG_SCREEN_SIZE == 0) handled
        else handled or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT

    /** A game whose whole code is native: started again in the same process it ends, or fails. */
    private fun onlyOnce(a: Activity): Boolean = a is android.app.NativeActivity ||
        generateSequence<Class<*>>(a.javaClass) { it.superclass }.any { it.name == "org.libsdl.app.SDLActivity" }

    private const val SIZE_CHANGES = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
        ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_DENSITY

    private fun handledBy(a: Activity): Int =
        (Activity::class.java.getDeclaredField("mActivityInfo").apply { isAccessible = true }.get(a) as ActivityInfo).configChanges

    /** The size Android keeps for a screen, used again when it is started again. */
    private fun overrideOf(a: Activity): Configuration? {
        val records = activityThread.javaClass.getDeclaredField("mActivities").apply { isAccessible = true }.get(activityThread) as Map<*, *>
        val record = records[token(a)] ?: return null
        return record.javaClass.getDeclaredField("overrideConfig").apply { isAccessible = true }.get(record) as? Configuration
    }
}
