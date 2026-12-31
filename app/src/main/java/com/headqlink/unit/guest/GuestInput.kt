package com.headqlink.unit.guest

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * Guest process side of [GuestWindowView]: keeps the guest's screens cut to the rectangle Unit+ gave them and
 * answers its "back" and "close".
 *
 * A guest opened in a place is still an ordinary activity for the system (full screen, see-through): only its
 * window is made smaller, here, and told to let touches outside it through to Unit+ underneath. It sits in
 * Unit+'s own task, on top of the screen that gave it the place: in a task of its own, the first touch on
 * Unit+ would bring Unit+'s task to the front and cover it.
 */
internal object GuestInput {
    const val EXTRA_HOST = "qu.guest.host"
    const val EXTRA_PLACE = "qu.guest.place"
    /** Which of the system's bars Unit+ has hidden ([BAR_STATUS], [BAR_NAV]). */
    const val EXTRA_BARS = "qu.guest.bars"
    const val BAR_STATUS = 1
    const val BAR_NAV = 2
    const val KEY_BINDER = "m"
    const val KEY_PLACE = "r"
    /** Another guest is on screen next to this one. */
    const val KEY_SHARED = "s"
    const val EXTRA_SHARED = "qu.guest.shared"
    /** How big the driver wants this guest drawn, in percent. */
    const val EXTRA_ZOOM = "qu.guest.zoom"
    const val KEY_ZOOM = "z"
    const val MSG_HELLO = 1
    const val MSG_PLACE = 2
    const val MSG_BACK = 3
    const val MSG_CLOSE = 4
    const val MSG_GONE = 5
    /** The car's wheel, -1..1, as the bits of a float. */
    const val MSG_WHEEL = 6
    private const val TAG = GuestStore.TAG
    /** What a guest in a place may not ask for when it opens a screen: the task it is in is Unit+'s. */
    const val TASK_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_TASK_ON_HOME

    class Answer(val value: Any?)

    /** The place in force: every screen the guest opens while it is set goes there. Null = full screen. */
    @Volatile var place: Rect? = null
        private set
    @Volatile var bars = 0
        private set
    /** The view of Unit+ that gave the place, to pass on with the guest's next screens. */
    @Volatile var host: Bundle? = null
        private set
    /** Another guest is in view beside this one: losing the front to it is not leaving the screen ([GuestLife]). */
    @Volatile var shared = false
        private set
    @Volatile var zoom = GuestTaste.NORMAL
    private var toHost: Messenger? = null
    /** The place of the screen being created right now (set when its launch order arrives). */
    private var arriving: Rect? = null
    private val placed = ArrayList<WeakReference<Activity>>()

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { msg ->
        runCatching {
            when (msg.what) {
                MSG_PLACE -> {
                    msg.data.classLoader = Rect::class.java.classLoader
                    shared = msg.data.getBoolean(KEY_SHARED)
                    zoom = msg.data.getInt(KEY_ZOOM, zoom)
                    msg.data.getParcelable<Rect>(KEY_PLACE)?.let { move(it) }
                }
                MSG_BACK -> alive().lastOrNull()?.onBackPressed()
                MSG_CLOSE -> leave()
                MSG_WHEEL -> GuestPad.steer(Float.fromBits(msg.arg1))
                else -> Unit
            }
        }.onFailure { Log.w(TAG, "guest window: ${it.message}") }
        true
    })

    /** Closed means closed: whatever the guest left running (a player's sound) ends with it. */
    private fun leave() {
        toHost = null
        place = null
        host = null
        for (a in alive().asReversed()) a.finish()
        // Once its screens have had the time to save what they save on the way out.
        Handler(Looper.getMainLooper()).postDelayed({
            if (place == null) Process.killProcess(Process.myPid())
        }, 1200)
    }

    /** A launch order arrived for a guest screen: in a place of Unit+ (then it says where) or full screen. */
    fun arriving(newPlace: Rect?, newHost: Bundle?, newBars: Int, newShared: Boolean) {
        arriving = newPlace
        if (newPlace == null) return
        shared = newShared
        place = newPlace
        bars = newBars
        val binder: IBinder = newHost?.getBinder(KEY_BINDER) ?: return
        if (host?.getBinder(KEY_BINDER) === binder) return
        host = newHost
        toHost = Messenger(binder)
        // Unit+ itself went away (an update, a crash): nobody is left to close this guest.
        runCatching { binder.linkToDeath({ Handler(Looper.getMainLooper()).post { if (host?.getBinder(KEY_BINDER) === binder) leave() } }, 0) }
        runCatching { toHost?.send(Message.obtain(null, MSG_HELLO).apply { replyTo = inbox }) }
            .onFailure { Log.w(TAG, "guest window: host not reached: ${it.message}") }
    }

    /** Before the guest screen's onCreate: cut its window if it was opened in a place. */
    fun created(activity: Activity) {
        // Without a launch order: started again by itself (a change of size), where it was.
        val at = arriving ?: place ?: return
        arriving = null
        placed.removeAll { it.get() == null }
        placed.add(WeakReference(activity))
        cut(activity, at)
        Log.i(TAG, "guest window: ${activity.localClassName} born at $at bars=$bars shared=$shared")
    }

    /** Before every onResume: guests set their own window flags in onCreate, the cut must outlive that. */
    fun resumed(activity: Activity) {
        val at = place ?: return
        if (alive().none { it === activity }) return
        cut(activity, at)
        if (shared) GuestLife.listen(activity)
    }

    /** The guest's screens in a place, the first opened first. */
    fun screens(): List<Activity> = alive()

    fun top(): Activity? = alive().lastOrNull { !it.isFinishing }

    /** The guest's screen that shows when the one of [token], its topmost, closes. */
    fun under(token: IBinder?): Activity? {
        if (place?.isEmpty != false) return null
        val open = alive().filter { !it.isFinishing }
        return if (open.size > 1 && GuestLife.token(open.last()) === token) open[open.size - 2] else null
    }

    private var asked = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    fun destroyed(activity: Activity) {
        val was = placed.any { it.get() === activity }
        placed.removeAll { it.get() == null || it.get() === activity }
        // Started again for its new size: it is about to come back, in the same place.
        if (activity.isChangingConfigurations) return
        if (was && placed.isEmpty()) {
            runCatching { toHost?.send(Message.obtain(null, MSG_GONE)) }
            toHost = null
            place = null
            host = null
        }
    }

    /**
     * What a guest in a place asks the system about "its task", which is Unit+'s: closing the task closes only
     * the guest's screens, and it cannot send Unit+ to the background. Null = not one of those, go on.
     */
    fun taskCall(name: String, args: Array<Any?>): Answer? {
        if (place == null) return null
        when (name) {
            // finishActivity(token, resultCode, resultData, finishTask): never the task.
            "finishActivity" -> if (args.size == 4 && args[3] is Int) args[3] = 0
            "finishActivityAffinity" -> {
                val all = alive().asReversed()
                Handler(Looper.getMainLooper()).post { for (a in all) a.finish() }
                return Answer(true)
            }
            "moveActivityTaskToBack" -> return Answer(false)
            // getTaskForActivity(token, onlyRoot): "am I the first of my task?" (isTaskRoot). The first is Unit+'s desk,
            // and many start-up screens close when told they are not (Adobe Reader, Facebook Lite).
            "getTaskForActivity" -> if (args.size == 2 && args[1] == true &&
                alive().firstOrNull { !it.isFinishing }?.let(GuestLife::token) === args[0]) args[1] = false
            // The car's screen does not turn because a guest in a corner of it would like to.
            "setRequestedOrientation" -> { (args.lastOrNull { it is Int } as? Int)?.let { asked = it }; return Answer(null) }
            "getRequestedOrientation" -> return Answer(asked)
        }
        return null
    }

    private fun alive(): List<Activity> = placed.mapNotNull { it.get() }.filter { !it.isDestroyed }

    private fun move(to: Rect) {
        place = to
        for (a in alive()) cut(a, to)
        moveDialogs()
        if (shared) for (a in alive()) GuestLife.listen(a)
        GuestLife.resized(to)
    }

    /**
     * A dialog of a guest in a place, as the system should have it: inside the place, without darkening the rest of
     * the screen, and leaving to Unit+ and to the other guest the touches outside it (a dialog keeps them all, and
     * nothing around it would answer). Null for any other window: the menus already go with the one they come from.
     */
    fun dialog(asked: WindowManager.LayoutParams): WindowManager.LayoutParams? {
        val at = place?.takeIf { !it.isEmpty } ?: return null
        if (asked.type != WindowManager.LayoutParams.TYPE_APPLICATION) return null
        val screen = screenSize ?: return null
        return WindowManager.LayoutParams().apply {
            copyFrom(asked)
            val (left, wide) = within(gravity and Gravity.HORIZONTAL_GRAVITY_MASK, Gravity.LEFT, Gravity.RIGHT, x, width, at.left, at.right, screen.x)
            val (top, high) = within(gravity and Gravity.VERTICAL_GRAVITY_MASK, Gravity.TOP, Gravity.BOTTOM, y, height, at.top, at.bottom, screen.y)
            x = left
            y = top
            width = wide
            height = high
            flags = (flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
        }
    }

    /**
     * Pure: the offset and size along one axis that put a window asked for the whole screen (0..[screen]) between
     * [from] and [to], keeping the side it leans on ([low], [high] or the middle).
     */
    fun within(side: Int, low: Int, high: Int, offset: Int, size: Int, from: Int, to: Int, screen: Int): Pair<Int, Int> {
        val room = to - from
        val fits = if (size == WindowManager.LayoutParams.MATCH_PARENT || size > room) room else size
        val moved = when (side) {
            low -> offset + from
            high -> offset + screen - to
            else -> offset + (from + to) / 2 - screen / 2
        }
        return moved to fits
    }

    private var screenSize: android.graphics.Point? = null

    /** The whole screen, asked for before the guest is told it is smaller. */
    @Suppress("DEPRECATION")
    fun screenOf(host: android.content.Context) {
        screenSize = runCatching {
            android.graphics.Point().also { host.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).getRealSize(it) }
        }.getOrNull()
    }

    /** Every window this process has on screen, with what it asked for. */
    fun windows(): List<Pair<View, WindowManager.LayoutParams>> = runCatching {
        val (cls, global) = windowGlobal()
        fun list(name: String) = cls.getDeclaredField(name).apply { isAccessible = true }.get(global) as List<*>
        val params = list("mParams").toList()
        list("mViews").toList().mapIndexedNotNull { i, v ->
            val lp = params.getOrNull(i) as? WindowManager.LayoutParams
            if (v is View && lp != null) v to lp else null
        }
    }.onFailure { Log.w(TAG, "guest windows: $it") }.getOrDefault(emptyList())

    private fun windowGlobal(): Pair<Class<*>, Any?> = Class.forName("android.view.WindowManagerGlobal").let { it to it.getMethod("getInstance").invoke(null) }

    /** The dialogs already open follow the place: the system hears of their position again. */
    private fun moveDialogs() {
        val dialogs = windows().filter { it.second.type == WindowManager.LayoutParams.TYPE_APPLICATION }
        if (dialogs.isEmpty()) return
        runCatching {
            val (cls, global) = windowGlobal()
            val update = cls.getMethod("updateViewLayout", View::class.java, android.view.ViewGroup.LayoutParams::class.java)
            for ((view, lp) in dialogs) update.invoke(global, view, lp)
        }.onFailure { Log.w(TAG, "guest dialogs: $it") }
    }

    private val watched = WeakHashMap<Activity, Boolean>()

    /**
     * Puts a guest window's bars back as Unit+ has them. Never more than every [EVERY] ms, but always with a last
     * look when it goes quiet: what is left otherwise is the old "any touch shows the bars", and the driver's first
     * touch is lost. And not for ever: the C10 keeps its own bar at the bottom whatever it is asked, each try lays
     * the window out again, and the guest would do nothing else.
     */
    private class BarKeeper(private val window: Window, private val decor: View) {
        private var last = 0L
        private var vain = 0
        private var waiting = false
        private val later = Runnable { waiting = false; look() }

        fun look() {
            if (place == null || waiting) return
            val loose = !barsSticky(window)
            // The bars go as the window in front wants them: from behind there is nothing to ask for.
            val showing = decor.hasWindowFocus() && barsShowing(decor)
            if (!showing) vain = 0
            if (!loose && (!showing || vain >= TRIES)) return
            val wait = last + EVERY - SystemClock.uptimeMillis()
            if (wait > 0) {
                waiting = true
                decor.postDelayed(later, wait)
                return
            }
            last = SystemClock.uptimeMillis()
            if (showing && ++vain == TRIES) Log.i(TAG, "guest window: the car keeps its bar, let it be")
            hideBars(window, decor)
            waiting = true
            decor.postDelayed(later, EVERY)
        }

        private companion object { const val EVERY = 400L; const val TRIES = 4 }
    }

    @Suppress("DEPRECATION")
    private fun barsShowing(decor: View): Boolean {
        val bars = bars
        if (bars == 0) return false
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = decor.rootWindowInsets ?: return false
            return (bars and BAR_STATUS != 0 && insets.isVisible(WindowInsets.Type.statusBars())) ||
                (bars and BAR_NAV != 0 && insets.isVisible(WindowInsets.Type.navigationBars()))
        }
        val ui = decor.windowSystemUiVisibility
        return (bars and BAR_STATUS != 0 && ui and View.SYSTEM_UI_FLAG_FULLSCREEN == 0) ||
            (bars and BAR_NAV != 0 && ui and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0)
    }

    private fun barsSticky(window: Window): Boolean =
        bars == 0 || Build.VERSION.SDK_INT < 30 ||
            window.insetsController?.systemBarsBehavior == WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

    /** The system's bars as Unit+ has them: a guest that showed them would bring them back over Unit+. */
    @Suppress("DEPRECATION")
    private fun hideBars(window: Window, decor: View) {
        val bars = bars
        if (bars == 0) return
        if (Build.VERSION.SDK_INT >= 30) {
            val types = (if (bars and BAR_STATUS != 0) WindowInsets.Type.statusBars() else 0) or
                (if (bars and BAR_NAV != 0) WindowInsets.Type.navigationBars() else 0)
            window.insetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(types)
            }
        } else {
            decor.systemUiVisibility = decor.systemUiVisibility or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                (if (bars and BAR_STATUS != 0) View.SYSTEM_UI_FLAG_FULLSCREEN else 0) or
                (if (bars and BAR_NAV != 0) View.SYSTEM_UI_FLAG_HIDE_NAVIGATION else 0)
        }
    }

    private fun cut(activity: Activity, at: Rect) {
        val window = activity.window ?: return
        // Never the cause of the window's content being built: before the guest's onCreate it would be built
        // with the theme of its manifest (its start-up picture) instead of the one it chooses there.
        val decor = window.peekDecorView()
        // An empty place: the panel of Unit+ is hidden, and the guest with it.
        decor?.visibility = if (at.isEmpty) View.GONE else View.VISIBLE
        if (at.isEmpty) return
        if (decor != null) {
            hideBars(window, decor)
            // Guests show the bars themselves when they feel like it (a player leaving full screen): each
            // time the window is laid out again they go back to how Unit+ has them. The way of hiding them
            // is watched too: asked before the window is on screen it does not stick, and what is left is
            // the old "any touch shows the bars", in which the system keeps the first touch for itself.
            if (watched.put(activity, true) == null) {
                var drawn = false
                decor.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (!drawn) {
                            drawn = true
                            val spot = IntArray(2).also(decor::getLocationOnScreen)
                            Log.i(TAG, "guest window: ${activity.localClassName} drawn ${decor.width}x${decor.height} at ${spot[0]},${spot[1]}")
                            decor.post { runCatching { decor.viewTreeObserver.removeOnPreDrawListener(this) } }
                        }
                        return true
                    }
                })
                val keeper = BarKeeper(window, decor)
                decor.viewTreeObserver.addOnGlobalLayoutListener { keeper.look() }
            }
        }
        val lp = window.attributes
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = at.left
        lp.y = at.top
        lp.width = at.width()
        lp.height = at.height()
        lp.dimAmount = 0f
        // Touches outside the rectangle belong to Unit+ underneath; the coordinates above are the screen's.
        // (Not FLAG_LAYOUT_NO_LIMITS: with it the guest's menus believe the screen has no edges.)
        lp.flags = (lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN) and
            (WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS).inv()
        window.attributes = lp
    }
}
