package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets

/**
 * The place a guest app takes inside a screen of Unit+: the piece that lets it sit in the Extended panel next
 * to Android Auto.
 *
 * This view draws nothing. It is the hole: the guest opens as a real window of its own, cut to this view's
 * rectangle on the screen ([GuestInput] does the cutting in the guest process), with Unit+ still visible and
 * touchable around it. Being a real window, the guest's menus, dialogs and keyboard work as always.
 */
class GuestWindowView(context: Context) : View(context) {
    private var guest: GuestStore.Guest? = null
    private var launched = false
    private val place = Rect()
    private var shown = false
    private val spot = IntArray(2)
    /** Where the guest process listens; it introduces itself when its first screen is created. */
    private var toGuest: Messenger? = null
    private val fromGuest = Messenger(Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            GuestInput.MSG_HELLO -> {
                toGuest = msg.replyTo
                Log.i(GuestStore.TAG, "guest window: ${guest?.pkg} says hello")
                val its = msg.replyTo?.binder
                runCatching { its?.linkToDeath({ post { if (toGuest?.binder === its) died() } }, 0) }
                sendPlace()
            }
            // The guest closed its last screen itself (its own "exit", or back on its first screen).
            GuestInput.MSG_GONE -> if (launched) {
                Log.i(GuestStore.TAG, "guest window: ${guest?.pkg} closed its last screen")
                launched = false
                guest = null
                onClosed?.invoke()
            }
        }
        true
    })

    var onError: ((String) -> Unit)? = null
    var onClosed: (() -> Unit)? = null
    /** Its process has just ended, whatever the reason. */
    var onEnded: (() -> Unit)? = null
    /** Another guest is in view beside this one. */
    var shared = false
        set(value) {
            if (field == value) return
            field = value
            if (launched) sendPlace()
        }

    private var wheel: GuestWheel? = null

    /** The car's wheel steers this game: 1 as it comes, -1 the other way round, 0 not at all. */
    var wheelSide = 0
        set(value) {
            field = value
            if (value == 0) { wheel?.stop(); wheel = null }
            else if (wheel == null) wheel = GuestWheel(context, { v ->
                val bits = (v * wheelSide).toRawBits()
                runCatching { toGuest?.send(Message.obtain(null, GuestInput.MSG_WHEEL, bits, 0)) }
            }) { state -> post { onWheel?.invoke(state) } }
        }
    internal var onWheel: ((GuestWheel.State) -> Unit)? = null

    /** How big it draws itself was changed. */
    fun zoomed() { if (launched) sendPlace() }

    /** Its process ended without a word (it crashed, or the car needed the memory): the system may bring it back. */
    private fun died() {
        toGuest = null
        if (launched) onEnded?.invoke()
        postDelayed({
            if (launched && toGuest == null) {
                Log.i(GuestStore.TAG, "guest window: ${guest?.pkg} ended without a word")
                launched = false
                guest = null
                onClosed?.invoke()
            }
        }, 2500)
    }

    /** On top of Unit+ and of any other guest again; false when it has yet to open (it will open on top). */
    fun front(): Boolean {
        val pkg = guest?.pkg ?: return false
        if (!launched) return false
        val slot = GuestSlots.alive(context, pkg) ?: return false
        return runCatching { (activity() ?: context).startActivity(GuestLife.frontIntent(context.packageName, slot)) }
            .onFailure { Log.w(GuestStore.TAG, "guest window: to the front: $it") }.isSuccess
    }

    fun open(guest: GuestStore.Guest) {
        this.guest = guest
        launched = false
        post { launchIfReady() }
    }

    /** The guest's "back": to whichever of its windows is on top (a menu, a dialog, the screen). */
    fun back() = send(GuestInput.MSG_BACK)

    /** Closes the guest's screens. */
    fun close() {
        send(GuestInput.MSG_CLOSE)
        guest = null
        launched = false
        toGuest = null
    }

    /** Before every frame of Unit+: the panel can move (split, swap) or hide without this view being laid out. */
    private val follow = ViewTreeObserver.OnPreDrawListener {
        if (measure()) {
            if (launched) sendPlace() else launchIfReady()
        }
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(follow)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(follow)
        super.onDetachedFromWindow()
        wheelSide = 0
        if (guest != null) close()
    }

    /** Hidden with its panel: the guest's window hides too (an empty place), and comes back with it. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        shown = isVisible
        if (measure() && launched) sendPlace()
    }

    /** This view's rectangle on the screen (empty while hidden); true when it changed. */
    private fun measure(): Boolean {
        if (width <= 0 || height <= 0 || !isAttachedToWindow) return false
        val now = if (shown) {
            getLocationOnScreen(spot)
            Rect(spot[0], spot[1], spot[0] + width, spot[1] + height)
        } else Rect()
        if (now == place) return false
        // The guest's own keyboard pushed Unit+'s panel up. Made smaller, most guests start their screen again, the
        // keyboard goes, the panel comes back down, and so on without end.
        if (launched && shrunkFromBelow(place, now) && keyboardUp()) return false
        place.set(now)
        return true
    }

    private fun keyboardUp(): Boolean =
        Build.VERSION.SDK_INT >= 30 && rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    private fun launchIfReady() {
        val guest = guest ?: return
        if (launched) return
        measure()
        if (place.isEmpty) return
        val intent = GuestStore.launchIntent(context, guest, windowed = true) ?: run {
            onError?.invoke(context.qg(R.string.qg_no_screen, guest.pkg))
            return
        }
        val from = activity()
        // No task of its own (see GuestInput). Not from a screen: the system puts it in Unit+'s task anyway.
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or if (from == null) Intent.FLAG_ACTIVITY_NEW_TASK else 0)
            .putExtra(GuestInput.EXTRA_PLACE, Rect(place))
            .putExtra(GuestInput.EXTRA_BARS, hiddenBars())
            .putExtra(GuestInput.EXTRA_SHARED, shared)
            .putExtra(GuestInput.EXTRA_HOST, Bundle().apply { putBinder(GuestInput.KEY_BINDER, fromGuest.binder) })
        runCatching { (from ?: context).startActivity(intent) }
            .onSuccess {
                launched = true
                Log.i(GuestStore.TAG, "guest window: ${guest.pkg} asked for at $place from ${from?.javaClass?.simpleName}")
                GuestDiary.opened(context, guest.pkg)
            }
            .onFailure {
                Log.e(GuestStore.TAG, "guest window: could not open ${guest.pkg}", it)
                onError?.invoke(context.qg(R.string.qg_open_fail, "${it.message}"))
            }
    }

    /** The system's bars Unit+ has hidden right now, for the guest to leave them hidden. */
    @Suppress("DEPRECATION")
    private fun hiddenBars(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            val insets = rootWindowInsets ?: return 0
            return (if (insets.isVisible(WindowInsets.Type.statusBars())) 0 else GuestInput.BAR_STATUS) or
                (if (insets.isVisible(WindowInsets.Type.navigationBars())) 0 else GuestInput.BAR_NAV)
        }
        val ui = windowSystemUiVisibility
        return (if (ui and SYSTEM_UI_FLAG_FULLSCREEN != 0) GuestInput.BAR_STATUS else 0) or
            (if (ui and SYSTEM_UI_FLAG_HIDE_NAVIGATION != 0) GuestInput.BAR_NAV else 0)
    }

    private fun activity(): Activity? {
        var c = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }

    companion object {
        /** Pure. */
        fun shrunkFromBelow(was: Rect, now: Rect): Boolean =
            !now.isEmpty && now.left == was.left && now.right == was.right && now.top == was.top && now.bottom < was.bottom
    }

    private fun sendPlace() {
        val target = toGuest ?: return
        val pkg = guest?.pkg ?: return
        val msg = Message.obtain(null, GuestInput.MSG_PLACE)
        msg.data = Bundle().apply {
            putParcelable(GuestInput.KEY_PLACE, Rect(place))
            putBoolean(GuestInput.KEY_SHARED, shared)
            putInt(GuestInput.KEY_ZOOM, GuestTaste.zoom(context, pkg))
        }
        runCatching { target.send(msg) }.onFailure { toGuest = null }
    }

    private fun send(what: Int) {
        val target = toGuest ?: return
        runCatching { target.send(Message.obtain(null, what)) }.onFailure { toGuest = null }
    }
}
