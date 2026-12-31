package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.extended.CarStatusActivity
import com.headqlink.unit.extended.ExtendedShellView
import com.headqlink.unit.extended.PanelFormat
import kotlin.concurrent.thread

/**
 * «Mis apps» inside the Extended panel, next to Android Auto: the guests as tiles, and the one that is open
 * in a [GuestWindowView] under a slim bar.
 */
@SuppressLint("ViewConstructor")
class GuestPanel private constructor(context: Context, private val shell: ExtendedShellView) :
    LinearLayout(context), ExtendedShellView.LabApps {

    private val body = FrameLayout(context)
    private val title = TextView(context)
    private val backButton: View
    private val listButton: View
    private val shopButton: View
    private var window: GuestWindowView? = null
    private var opened: String? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(PanelFormat.BG)
        isClickable = true // nothing of the panel underneath gets its touches
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        backButton = button("← " + context.qg(R.string.qg_back)) { window?.back() }
        listButton = button("▦ " + context.qg(R.string.qg_apps)) { showList() }
        title.apply {
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            setTextColor(PanelFormat.TEXT)
            setPadding(dp(16), 0, dp(16), 0)
        }
        bar.addView(backButton)
        bar.addView(title, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(button("🛍 " + context.qg(R.string.qg_shop)) {
            runCatching { context.startActivity(Intent(context, GuestShopActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.also { shopButton = it }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        bar.addView(listButton)
        bar.addView(View(context), LayoutParams(dp(10), 1))
        bar.addView(button("⛶ " + context.qg(R.string.qg_big)) { enlarge() })
        bar.addView(View(context), LayoutParams(dp(10), 1))
        bar.addView(button("✕") { if (window != null) showList() else shell.onAppsTab?.invoke(false) })
        addView(bar)
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showList()
    }

    override val busy: Boolean get() = window != null

    /** Back from the car: to the guest while one is open; in the list, out to the projection (false). */
    override fun handleBack(): Boolean {
        val open = window ?: return false
        open.back()
        return true
    }

    private var inView = true

    /** Back from the shop, or from another tab: there may be new apps. */
    override fun onShown() {
        if (inView) return
        inView = true
        if (window == null) showList()
    }

    override fun onHidden() { inView = false }

    private fun showList() {
        closeGuest()
        GuestDiary.collect(context)
        title.text = "🧩 " + context.qg(R.string.qg_apps)
        backButton.visibility = View.GONE
        listButton.visibility = View.GONE
        shopButton.visibility = View.VISIBLE
        val column = LinearLayout(context).apply { orientation = VERTICAL; setPadding(dp(8), dp(6), dp(8), dp(16)) }
        val grid = GuestGrid(context, ::openGuest) { g ->
            thread(name = "guest-close") { GuestDiary.collectNow(context); GuestSlots.stop(context, g.pkg); post { if (window == null) showList() } }
        }
        column.addView(grid, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        column.addView(button("＋ " + context.qg(R.string.qg_add_remove)) {
            runCatching {
                context.startActivity(Intent().setClassName(context, "com.headqlink.unit.guest.GuestLabActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12); leftMargin = dp(8)
        })
        body.removeAllViews()
        body.addView(column)
        grid.post { grid.refresh() }
    }

    /** All the screen for the guests, two at a time if wanted; the one open here starts again there. */
    private fun enlarge() {
        val pkg = opened?.takeIf { window != null }
        val app = context
        if (window != null) showList()
        // The time it takes to leave its place here: it cannot be in two.
        shell.postDelayed({ GuestDeskActivity.open(app, pkg) }, if (pkg == null) 0L else 1500L)
    }

    private fun openGuest(guest: GuestStore.Guest) {
        if (!GuestDeskActivity.told(context)) {
            runCatching { GuestDeskActivity.beforeFirst(context) { openGuest(guest) } }
            return
        }
        closeGuest()
        opened = guest.pkg
        title.text = GuestStore.packageInfo(context, guest, 0)?.let { GuestStore.label(context, it) } ?: guest.pkg
        backButton.visibility = View.VISIBLE
        listButton.visibility = View.VISIBLE
        shopButton.visibility = View.GONE
        val view = GuestWindowView(context)
        view.onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); showList() }
        view.onClosed = { showList() }
        window = view
        body.removeAllViews()
        body.addView(view)
        view.open(guest)
    }

    private fun closeGuest() {
        window?.let { it.onClosed = null; it.close() }
        window = null
    }

    override fun onDetachedFromWindow() {
        closeGuest()
        super.onDetachedFromWindow()
    }

    private fun button(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(PanelFormat.TEXT)
        background = GradientDrawable().apply { setColor(PanelFormat.SURFACE_TOP); cornerRadius = dp(14).toFloat() }
        setPadding(dp(20), dp(12), dp(20), dp(12))
        minimumHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        /**
         * Opens «Mis apps» from [from]: in the panel when it is next to Android Auto, else on a screen of its own
         * ([GuestDeskActivity]).
         */
        @JvmStatic
        fun open(from: View): Boolean {
            var parent = from.parent
            while (parent != null && parent !is ExtendedShellView) parent = parent.parent
            val shell = parent as? ExtendedShellView
            val toTab = shell?.onAppsTab
            if (shell == null || toTab == null || shell.context is CarStatusActivity) GuestDeskActivity.open(from.context) else toTab(true)
            return true
        }

        /** The tab of the panel [shell]. */
        @JvmStatic
        fun create(shell: ExtendedShellView): View = GuestPanel(shell.context, shell)
    }
}
