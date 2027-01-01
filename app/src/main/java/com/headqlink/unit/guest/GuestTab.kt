package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.concurrent.thread

/**
 * Guest process side: the tab on the edge of a guest opened full screen, the way back to Qonecta. The car shows
 * nothing of Unit+ then, and its own bar brings back the guest, not Unit+.
 */
internal object GuestTab {
    /** By the window each one is on: a dialog covers the tab of its screen and keeps every touch, so it has its own. */
    private val tabs = WeakHashMap<View, View>()

    /** On the driver's side, like the bar of Unit+. */
    private val onRight: Boolean
        get() = runCatching { com.andrerinas.openheadunit.utils.Settings(GuestNotices.host).rightHandDrive }.getOrDefault(false)

    fun resumed(activity: Activity) {
        if (GuestInput.place != null) return
        val decor = activity.window?.peekDecorView() ?: return
        if (tabs[decor] != null) return
        decor.viewTreeObserver.addOnWindowFocusChangeListener { if (!it) decor.postDelayed({ onDialogs(activity, decor) }, 300) }
        // A dialog that was there from the start: the screen never had the focus, so it never loses it.
        for (wait in longArrayOf(1500, 4000)) decor.postDelayed({ onDialogs(activity, decor) }, wait)
        put(activity, decor, 6)
    }

    private fun onDialogs(activity: Activity, own: View) {
        if (activity.isDestroyed || activity.isFinishing || GuestInput.place != null) return
        val windows = GuestInput.windows()
        val token = windows.firstOrNull { it.first === own }?.second?.token ?: return
        for ((view, lp) in windows) {
            if (view === own || lp.type != WindowManager.LayoutParams.TYPE_APPLICATION || lp.token !== token) continue
            if (tabs[view] == null) put(activity, view, 2)
        }
    }

    private fun put(activity: Activity, on: View, tries: Int) {
        on.postDelayed({
            if (activity.isDestroyed || activity.isFinishing || tabs[on] != null || GuestInput.place != null) return@postDelayed
            val token = on.windowToken ?: return@postDelayed if (tries > 0) put(activity, on, tries - 1) else Unit
            runCatching {
                val right = onRight
                val tab = build(activity, right)
                activity.windowManager.addView(tab, WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = (if (right) Gravity.RIGHT else Gravity.LEFT) or Gravity.CENTER_VERTICAL
                    this.token = token
                })
                tabs[on] = tab
                on.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = Unit
                    override fun onViewDetachedFromWindow(v: View) = gone(activity, on)
                })
            }.onFailure { Log.w(GuestStore.TAG, "guest tab: $it") }
        }, 250)
    }

    private fun gone(activity: Activity, on: View) {
        tabs.remove(on)?.let { runCatching { activity.windowManager.removeViewImmediate(it) } }
    }

    fun destroyed(activity: Activity) {
        activity.window?.peekDecorView()?.let { gone(activity, it) }
    }

    private fun build(activity: Activity, right: Boolean): View {
        fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
        val menu = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; if (right) setPadding(dp(4), dp(10), dp(10), dp(10)) else setPadding(dp(10), dp(10), dp(4), dp(10)) }
        val closed = if (right) "‹" else "›"
        val opened = if (right) "›" else "‹"
        val handle = TextView(activity).apply {
            text = closed
            textSize = 34f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFF4FD1C5.toInt())
            contentDescription = "Qonecta"
            setOnClickListener {
                val open = menu.visibility != View.VISIBLE
                menu.visibility = if (open) View.VISIBLE else View.GONE
                text = if (open) opened else closed
            }
            // Not left to the click: narrow and flush with the edge, a finger that slides off it before lifting cancels it (#247).
            setOnTouchListener { v, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    v.performClick()
                }
                true
            }
        }
        fun item(label: String, color: Int, what: String) = menu.addView(TextView(activity).apply {
            text = label
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply { setColor(color); cornerRadius = dp(16).toFloat() }
            setOnClickListener { menu.visibility = View.GONE; handle.text = closed; door(activity, what) }
        }, LinearLayout.LayoutParams(dp(200), dp(64)).apply { topMargin = dp(5); bottomMargin = dp(5) })
        item(GuestNotices.host.qg(R.string.qg_to_qonecta), 0xFF1F8A5B.toInt(), GuestDoorActivity.QONECTA)
        item(GuestNotices.host.qg(R.string.qg_apps), 0xFF1F6FB5.toInt(), GuestDoorActivity.APPS)
        item("✕ " + GuestNotices.host.qg(R.string.qg_close), GuestDeskActivity.CLOSE, GuestDoorActivity.CLOSE)
        return LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(0xE6101A22.toInt())
                val r = dp(18).toFloat()
                cornerRadii = if (right) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) else floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
            if (!right) addView(menu)
            addView(handle, LinearLayout.LayoutParams(dp(44), dp(150)))
            if (right) addView(menu)
        }
    }

    private fun door(activity: Activity, what: String) {
        runCatching {
            activity.startActivity(Intent().setClassName(GuestTasks.hostPackage, GuestDoorActivity::class.java.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(GuestDoorActivity.WHAT, what).putExtra(GuestDoorActivity.PKG, activity.packageName))
        }.onFailure { Log.w(GuestStore.TAG, "guest tab: $it") }
    }
}

/** Unit+'s side of the tab: shows nothing, does what was asked and goes. */
class GuestDoorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(PKG)
        when (intent.getStringExtra(WHAT)) {
            QONECTA -> GuestDeskActivity.goQonecta(this)
            APPS -> GuestDeskActivity.open(this)
            CLOSE -> {
                GuestDeskActivity.open(this)
                val app: Context = applicationContext
                if (pkg != null) thread(name = "guest-close") { GuestDiary.collectNow(app); GuestSlots.stop(app, pkg); GuestDeskActivity.changed() }
            }
        }
        finish()
    }

    companion object {
        const val WHAT = "qu.what"
        const val PKG = "qu.pkg"
        const val QONECTA = "qonecta"
        const val APPS = "apps"
        const val CLOSE = "close"
    }
}
