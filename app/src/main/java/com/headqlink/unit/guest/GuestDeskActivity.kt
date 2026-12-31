package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.Insets
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.utils.SystemUI
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelIcons
import java.lang.ref.WeakReference
import kotlin.concurrent.thread

/**
 * Where the guests are used: Unit+'s bar always at hand (back to Qonecta, the open apps, split the screen) and each
 * app in a window with its ✕, one alone or two side by side.
 *
 * It is a task of its own: going back to Qonecta leaves it behind as it was. The guests' screens are in that task,
 * see-through and cut to their window ([GuestWindowView]); those out of view are kept under this screen, where the
 * system stops them as it would any app one leaves.
 */
class GuestDeskActivity : Activity() {
    private lateinit var dock: LinearLayout
    private lateinit var tab: TextView
    private lateinit var stage: Stage
    private lateinit var home: LinearLayout
    private lateinit var homeTitle: TextView
    private lateinit var homeNote: TextView
    private lateinit var homeButtons: LinearLayout
    private lateinit var pairs: LinearLayout
    private lateinit var grid: GuestGrid
    private val main = Handler(Looper.getMainLooper())

    /** The open guests, in the order they were opened. */
    private val windows = LinkedHashMap<String, GuestWindowView>()
    /** Those in view, left to right: none (the list), one or two. */
    private var shown = listOf<String>()
    /** The list is in the second half, to choose what goes next to the one in view. */
    private var picking = false
    /** On their way out: their process has yet to end. */
    private val closing = HashSet<String>()
    private var share = 50
    private var bare = false
    private var started = false
    /** The order of the screens has to be put right as soon as this one is in view. */
    private var pending: List<String>? = null

    override fun attachBaseContext(base: Context) = super.attachBaseContext(com.andrerinas.openheadunit.utils.LocaleHelper.wrapContext(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = App.provide(this).settings
        com.headqlink.unit.extended.PanelTheme.syncFromSettings(this, settings)
        val right = settings.rightHandDrive
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(PanelFormat.RAIL_BG)
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        tab = TextView(this).apply {
            text = if (right) "‹" else "›"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(PanelFormat.TEXT)
            setBackgroundColor(PanelFormat.RAIL_BG)
            contentDescription = qg(R.string.qg_show_bar)
            visibility = View.GONE
            setOnClickListener { setBare(false) }
        }
        homeTitle = TextView(this).apply {
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(PanelFormat.TEXT)
        }
        homeNote = TextView(this).apply { textSize = 15f; setTextColor(PanelFormat.DIM) }
        homeButtons = LinearLayout(this)
        pairs = LinearLayout(this).apply { setPadding(dp(8), 0, dp(8), 0) }
        grid = GuestGrid(this, { open(it.pkg) }, { close(it.pkg) })
        home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PanelFormat.BG)
            isClickable = true
            setPadding(dp(16), dp(14), dp(16), 0)
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(homeTitle)
                    addView(homeNote)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(homeButtons)
            })
            addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(pairs) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        }
        stage = Stage(this)
        val root = object : LinearLayout(this) {
            /** The keyboard is always a guest's, and the guest makes room for it itself: here nothing moves. */
            override fun dispatchApplyWindowInsets(insets: WindowInsets): WindowInsets = super.dispatchApplyWindowInsets(
                if (Build.VERSION.SDK_INT < 30) insets
                else WindowInsets.Builder(insets).setInsets(WindowInsets.Type.ime(), Insets.NONE).setVisible(WindowInsets.Type.ime(), false).build())
        }.apply {
            setBackgroundColor(PanelFormat.BG)
            isClickable = true
            val bars = listOf(
                dock to LinearLayout.LayoutParams(dp(100), ViewGroup.LayoutParams.MATCH_PARENT),
                tab to LinearLayout.LayoutParams(dp(30), ViewGroup.LayoutParams.MATCH_PARENT),
            )
            if (!right) bars.forEach { (v, lp) -> addView(v, lp) }
            addView(stage, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            if (right) bars.forEach { (v, lp) -> addView(v, lp) }
        }
        setContentView(root)
        SystemUI.apply(window, root, settings.fullscreenMode) {}
        live = WeakReference(this)
        refresh()
    }

    override fun onStart() {
        super.onStart()
        started = true
        pending?.let { pending = null; order(it) }
        takeWanted()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from adding or removing apps, or a guest that ended while this was behind.
        windows.keys.filter { GuestStore.find(this, it) == null }.forEach(::drop)
        refresh()
        firstTime()
    }

    override fun onStop() {
        started = false
        super.onStop()
        GuestDiary.collect(this)
    }

    /**
     * [pkg]'s process has just ended. If its native code failed, Android has already closed this screen as well (it
     * ends the one underneath the one that failed), without a word to us: it opens again, saying what happened.
     */
    private fun ended(pkg: String) {
        if (isFinishing || isDestroyed) return
        val name = label(pkg)
        val app = applicationContext
        fun look(tries: Int) {
            if (!closedBySystem()) { if (tries > 0) main.postDelayed({ look(tries - 1) }, 200); return }
            Log.i(GuestStore.TAG, "guest desk: closed with $pkg, back again")
            windows[pkg]?.onClosed = null
            runCatching { startActivity(Intent(app, GuestDeskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { Log.w(GuestStore.TAG, "guest desk: back: $it") }
            Toast.makeText(app, app.qg(R.string.qg_closed, name), Toast.LENGTH_LONG).show()
        }
        look(5)
    }

    /** The system no longer counts this screen among ours, though nobody has told it to go. */
    private fun closedBySystem(): Boolean = runCatching {
        val mine = GuestDeskActivity::class.java.name
        getSystemService(ActivityManager::class.java).appTasks.none { it.taskInfo?.baseActivity?.className == mine }
    }.getOrDefault(false)

    override fun onDestroy() {
        windows.values.toList().forEach { it.onClosed = null; it.close() }
        windows.clear()
        GuestSlots.inView = emptySet()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            picking -> { picking = false; refresh() }
            shown.isNotEmpty() -> windows[shown.last()]?.back()
            else -> goQonecta()
        }
    }

    /** Once: what this is and what to be careful with. */
    private fun firstTime() {
        if (notice?.isShowing != true && windows.isEmpty()) notice = beforeFirst(this) {}
    }

    private var notice: android.app.AlertDialog? = null

    private fun takeWanted() {
        val pkg = wanted ?: return
        wanted = null
        if (wantedBeside && shown.size == 1 && shown[0] != pkg) picking = true
        open(pkg)
    }

    // ------------------------------------------------------------------ opening, closing, in view

    private fun open(pkg: String) {
        if (pkg in closing) return whenGone(listOf(pkg)) { open(pkg) }
        // The guest's window would cover the notice, and nobody could answer it.
        if (!told(this)) {
            notice?.dismiss()
            notice = beforeFirst(this) { open(pkg) }
            return
        }
        val guest = GuestStore.find(this, pkg) ?: return
        // Opened full screen: it is there, as it was left.
        if (pkg !in windows && GuestSlots.bringBack(this, pkg)) return
        if (alwaysFull(this) && !picking) {
            openFull(this, guest)?.let(::say)
            return
        }
        if (pkg in shown) {
            picking = false
            refresh()
            windows[pkg]?.front()
            return
        }
        val next = if (picking && shown.size == 1) shown + pkg else listOf(pkg)
        picking = false
        // All the places taken: the one used longest ago closes first, as it would with its ✕.
        val leaves = GuestSlots.leavesFor(this, pkg, next.toSet())
        if (leaves != null) {
            say(qg(R.string.qg_closes_for_room, label(leaves)))
            close(leaves)
            whenGone(next + leaves) { show(next) }
        } else show(next)
    }

    private fun show(next: List<String>) {
        val before = shown
        shown = next
        GuestSlots.inView = next.toSet()
        for (pkg in next) if (pkg !in windows) {
            val guest = GuestStore.find(this, pkg) ?: continue
            windows[pkg] = GuestWindowView(this).also { w ->
                w.onError = { say(it); drop(pkg) }
                w.onClosed = { gone(pkg) }
                w.onEnded = { ended(pkg) }
                w.onWheel = { state ->
                    when (state) {
                        GuestWheel.State.READY -> Unit
                        GuestWheel.State.NOT_PARKED -> say(qg(R.string.qg_wheel_park))
                        GuestWheel.State.NO_ANGLE -> { w.wheelSide = 0; say(qg(R.string.qg_wheel_none)); refresh() }
                    }
                }
                w.shared = next.size == 2
                stage.addView(w)
                w.open(guest)
            }
        }
        for ((pkg, w) in windows) {
            w.shared = next.size == 2
            w.visibility = if (pkg in next) View.VISIBLE else View.INVISIBLE
        }
        next.forEach { GuestSlots.used(this, it) }
        rememberPair()
        refresh()
        order(before)
    }

    private fun rememberPair() {
        if (shown.size == 2) GuestTaste.remember(this, GuestTaste.Together(shown[0], shown[1], share))
    }

    /** Two that were side by side, again and as they were. */
    private fun openTogether(pair: GuestTaste.Together) {
        val both = listOf(pair.first, pair.second)
        share = pair.share
        picking = false
        // One open full screen cannot be in a window too; and there is room for a third one only.
        val full = both.filter { it !in windows && GuestSlots.alive(this, it) != null }
        val extra = windows.keys.filter { it !in both }.let { others -> others.take((others.size + 2 - GuestSlots.COUNT).coerceAtLeast(0)) }
        full.forEach(::close)
        extra.forEach { say(qg(R.string.qg_closes_for_room, label(it))); close(it) }
        whenGone(both + extra) { show(both) }
    }

    /** The guest in [pkg] draws itself bigger or smaller, and will from now on. */
    private fun zoom(pkg: String, up: Boolean): Int {
        val next = GuestTaste.step(GuestTaste.zoom(this, pkg), up)
        GuestTaste.zoom(this, pkg, next)
        main.removeCallbacksAndMessages(ZOOM)
        // Once the driver stops pressing: many apps start their screen again to change size.
        main.postAtTime({ windows[pkg]?.zoomed() }, ZOOM, SystemClock.uptimeMillis() + 600)
        return next
    }

    /** Google's services for an app that asks for them, without leaving it; it starts again when they are here. */
    private fun bringGoogle(pkg: String, progress: (String) -> Unit) {
        if (bringingGoogle) return
        bringingGoogle = true
        say(qg(R.string.qg_google_dl))
        progress("Google…")
        val app = applicationContext
        thread(name = "guest-google") {
            val result = runCatching { GuestGoogle.add(app) { p -> runOnUiThread { progress("Google $p %") } } }
            bringingGoogle = false
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onFailure { Log.w(GuestStore.TAG, "google", it); say(qg(R.string.qg_google_fail, "${it.message}")); refresh() }
                if (result.isFailure) return@runOnUiThread
                val was = shown
                if (pkg !in was) { say(qg(R.string.qg_google_ready)); refresh(); return@runOnUiThread }
                say(qg(R.string.qg_google_reopen, label(pkg)))
                close(pkg)
                whenGone(was) { show(was) }
            }
        }
    }

    /** The screens of the task as the driver sees them: out of view, under this one; in view, on top of it. */
    private fun order(before: List<String>) {
        if (!started) { pending = pending ?: before; return }
        val covered = before.any { it !in shown && it in windows }
        if (covered) runCatching {
            startActivity(Intent(this, GuestDeskActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }.onFailure { Log.w(GuestStore.TAG, "guest desk: to the front: $it") }
        for (pkg in shown) if (covered || pkg !in before) windows[pkg]?.front()
    }

    /** The ✕: its screens close and its process ends, with whatever it had in memory. */
    private fun close(pkg: String) {
        if (!closing.add(pkg)) return
        val window = windows[pkg]
        window?.onClosed = null
        window?.close()
        if (window != null) drop(pkg)
        val app = applicationContext
        thread(name = "guest-close") {
            // It is given time to save; one that does not answer ends all the same.
            val limit = SystemClock.uptimeMillis() + if (window == null) 0 else 1800
            while (SystemClock.uptimeMillis() < limit && GuestSlots.alive(app, pkg) != null) SystemClock.sleep(80)
            GuestDiary.collectNow(app)
            GuestSlots.stop(app, pkg)
            runOnUiThread {
                closing.remove(pkg)
                if (!isDestroyed) refresh()
            }
        }
    }

    /** [act] once none of [pkgs] is on its way out: opened before that, it would go with the one that leaves. */
    private fun whenGone(pkgs: Collection<String>, act: () -> Unit) {
        if (isDestroyed) return
        if (pkgs.any { it in closing }) main.postDelayed({ whenGone(pkgs, act) }, 80) else act()
    }

    /** It closed by itself: its own "exit", back on its first screen, or a failure. */
    private fun gone(pkg: String) {
        say(qg(R.string.qg_closed, label(pkg)))
        close(pkg)
    }

    /** Out of this screen's accounts. */
    private fun drop(pkg: String) {
        windows.remove(pkg)?.let { it.onClosed = null; stage.removeView(it) }
        if (pkg in shown) {
            shown = shown - pkg
            GuestSlots.inView = shown.toSet()
            windows.values.forEach { it.shared = false }
            if (shown.isEmpty()) setBare(false)
        }
        refresh()
    }

    private fun showHome() {
        val before = shown
        picking = false
        shown = emptyList()
        GuestSlots.inView = emptySet()
        windows.values.forEach { it.visibility = View.INVISIBLE; it.shared = false }
        refresh()
        order(before)
    }

    private fun goQonecta() = goQonecta(this)

    /** From its window to the whole screen: it starts again there. */
    private fun toFull(pkg: String) {
        val guest = GuestStore.find(this, pkg) ?: return
        close(pkg)
        whenGone(listOf(pkg)) { openFull(this, guest)?.let(::say) }
    }

    private fun setBare(on: Boolean) {
        if (bare == on) return
        bare = on
        refresh()
    }

    // ------------------------------------------------------------------ what is drawn

    private fun refresh() {
        dock.visibility = if (bare) View.GONE else View.VISIBLE
        tab.visibility = if (bare) View.VISIBLE else View.GONE
        refreshDock()
        stage.headers.forEachIndexed { i, h -> h.bind(shown.getOrNull(i).takeIf { !bare }, shown.size == 2) }
        val listed = shown.isEmpty() || picking
        home.visibility = if (listed) View.VISIBLE else View.GONE
        if (listed) {
            homeTitle.text = if (picking) qg(R.string.qg_pick_beside) else qg(R.string.qg_apps)
            homeButtons.removeAllViews()
            if (picking) homeButtons.addView(button(qg(R.string.qg_cancel)) { picking = false; refresh() }) else {
                val open = GuestStore.list(this).filter { !GuestGoogle.isPiece(it.pkg) && GuestSlots.alive(this, it.pkg) != null }
                if (open.isNotEmpty()) homeButtons.addView(button("✕ " + qg(R.string.qg_close_all), CLOSE) { open.forEach { close(it.pkg) } })
                homeButtons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
                homeButtons.addView(button(if (alwaysFull(this)) qg(R.string.qg_opens_full) else qg(R.string.qg_opens_window)) {
                    prefs(this).edit().putBoolean(FULL, !alwaysFull(this)).apply()
                    refresh()
                })
                homeButtons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
                homeButtons.addView(button("📖") { com.headqlink.unit.update.MyAppsLaunch.show(this) }.apply { contentDescription = qg(R.string.qg_l_again) })
                homeButtons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
                homeButtons.addView(button("🛍 " + qg(R.string.qg_shop)) { startActivity(Intent(this, GuestShopActivity::class.java)) })
                homeButtons.addView(View(this), LinearLayout.LayoutParams(dp(12), 1))
                homeButtons.addView(button("＋ " + qg(R.string.qg_add_remove)) { startActivity(Intent(this, GuestLabActivity::class.java)) })
            }
            refreshPairs()
            grid.hidden = if (picking) shown.toSet() else emptySet()
            grid.refresh()
            noteMemory()
        }
        stage.requestLayout()
        stage.invalidate()
    }

    private fun refreshPairs() {
        pairs.removeAllViews()
        if (picking) return
        for (pair in GuestTaste.together(this)) {
            val names = arrayOf("", "")
            val name = TextView(this).apply {
                textSize = 15f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setTextColor(PanelFormat.TEXT)
                setPadding(0, dp(8), 0, 0)
            }
            val faces = LinearLayout(this).apply { gravity = Gravity.CENTER }
            listOf(pair.first, pair.second).forEachIndexed { i, pkg ->
                val icon = ImageView(this)
                if (i == 1) faces.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
                faces.addView(icon, LinearLayout.LayoutParams(dp(54), dp(54)))
                GuestStore.find(this, pkg)?.let { g -> GuestFaces.load(pairs, g) { icon.setImageDrawable(it.icon); names[i] = it.label; name.text = names.joinToString(" + ") } }
            }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(16), dp(14), dp(16), dp(10))
                background = GradientDrawable().apply { setColor(PanelFormat.SURFACE_TOP); cornerRadius = dp(20).toFloat() }
                addView(faces)
                addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                setOnClickListener { openTogether(pair) }
            }
            pairs.addView(FrameLayout(this).apply {
                setPadding(dp(6), dp(6), dp(6), dp(6))
                addView(tile, FrameLayout.LayoutParams(dp(230), ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(TextView(context).apply {
                    text = "−"
                    textSize = 20f
                    gravity = Gravity.CENTER
                    setTextColor(PanelFormat.DIM)
                    contentDescription = qg(R.string.qg_forget_pair)
                    setOnClickListener { GuestTaste.forget(this@GuestDeskActivity, pair); refreshPairs() }
                }, FrameLayout.LayoutParams(dp(46), dp(46), Gravity.END or Gravity.TOP))
            })
        }
    }

    private fun noteMemory() {
        homeNote.text = qg(R.string.qg_home_note)
        thread(name = "guest-memory") {
            val taken = GuestSlots.memoryMb(this)
            val car = ActivityManager.MemoryInfo().also { getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            runOnUiThread {
                if (isDestroyed || taken.isEmpty()) return@runOnUiThread
                homeNote.text = taken.entries.joinToString(" · ") { "${label(it.key)} ${it.value} MB" } +
                    qg(R.string.qg_car_free, "%.1f".format(car.availMem / 1e9))
            }
        }
    }

    private fun label(pkg: String): String = GuestStore.find(this, pkg)?.let { GuestFaces.known(it)?.label } ?: pkg

    private fun refreshDock() {
        dock.removeAllViews()
        dock.addView(dockItem(packageManager.getApplicationIcon(packageName), "Qonecta", false) { goQonecta() })
        dock.addView(dockItem(PanelIcons.forNav(PanelIcons.ID_APPS), qg(R.string.qg_apps), shown.isEmpty()) { showHome() })
        dock.addView(View(this).apply { setBackgroundColor(PanelFormat.RAIL_DIVIDER) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply { topMargin = dp(6); bottomMargin = dp(6) })
        for (pkg in windows.keys) {
            val guest = GuestStore.find(this, pkg) ?: continue
            val item = dockItem(null, "", pkg in shown) { open(pkg) }
            GuestFaces.load(dock, guest) { f ->
                (item.getChildAt(0) as ImageView).setImageDrawable(f.icon)
                (item.getChildAt(1) as TextView).text = f.label
            }
            dock.addView(item)
        }
        dock.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        if (shown.isEmpty()) return
        if (shown.size == 2) {
            dock.addView(dockItem(PanelIcons.forNav(PanelIcons.ID_SWAP), qg(R.string.qg_swap), false) { shown = shown.reversed(); share = 100 - share; rememberPair(); refresh() })
        } else dock.addView(dockItem(PanelIcons.forNav(PanelIcons.ID_SPLIT), qg(R.string.qg_split), picking) { picking = !picking; refresh() })
        dock.addView(dockItem(PanelIcons.forNav(PanelIcons.ID_COLLAPSE), qg(R.string.qg_hide), false) { setBare(true) })
    }

    private fun dockItem(icon: Drawable?, name: String, on: Boolean, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(9), dp(4), dp(9))
        if (on) background = GradientDrawable().apply { setColor(PanelFormat.SURFACE_TOP); cornerRadius = dp(16).toFloat() }
        addView(ImageView(context).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(dp(46), dp(46)))
        addView(TextView(context).apply {
            text = name
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(if (on) PanelFormat.TEXT else PanelFormat.DIM)
            setPadding(0, dp(4), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) }
    }

    private fun button(label: String, color: Int = PanelFormat.SURFACE_TOP, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(if (color == CLOSE) 0xFFFFFFFF.toInt() else PanelFormat.TEXT)
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat() }
        setPadding(dp(20), 0, dp(20), 0)
        minimumHeight = dp(54)
        minimumWidth = dp(60)
        setOnClickListener { onClick() }
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** The bar on top of a guest: its "back", its name and its ✕. */
    @SuppressLint("ViewConstructor")
    private inner class Header(context: Context) : LinearLayout(context) {
        private val icon = ImageView(context)
        private val name = TextView(context).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(PanelFormat.TEXT)
            setPadding(dp(12), 0, dp(12), 0)
        }
        private var pkg: String? = null
        private val alone = button("▭ " + qg(R.string.qg_only_this)) { pkg?.let { show(listOf(it)) } }.apply { contentDescription = qg(R.string.qg_only_this) }
        private val whole = button("⛶") { pkg?.let(::toFull) }.apply { contentDescription = qg(R.string.qg_full) }
        private var split = false
        private val size = TextView(context).apply { textSize = 17f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setTextColor(PanelFormat.TEXT) }
        private val sizes = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = GONE
            addView(button("A−") { sized(false) }.apply { contentDescription = qg(R.string.qg_smaller) })
            addView(size, LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(button("A+") { sized(true) }.apply { contentDescription = qg(R.string.qg_bigger) })
            addView(View(context), LayoutParams(dp(10), 1))
        }
        private val google = button("＋ Google", PanelFormat.ACCENT) { pkg?.let { p -> bringGoogle(p) { said(it) } } }.apply {
            setTextColor(PanelFormat.BG)
            visibility = GONE
        }

        /** For the games that can be driven: off, on, and on the other way round. */
        private val wheel = button("🏎 " + qg(R.string.qg_wheel)) {
            val w = pkg?.let { windows[it] } ?: return@button
            w.wheelSide = when (w.wheelSide) { 0 -> 1; 1 -> -1; else -> 0 }
            say(qg(when (w.wheelSide) { 1 -> R.string.qg_wheel_on; -1 -> R.string.qg_wheel_turned; else -> R.string.qg_wheel_off }))
            wheelLook()
        }

        private fun wheelLook() {
            val side = pkg?.let { windows[it]?.wheelSide } ?: 0
            wheel.visibility = if (pkg in GuestPad.GAMES) VISIBLE else GONE
            wheel.text = "🏎 " + qg(R.string.qg_wheel) + when (side) { 0 -> ""; 1 -> " ✓"; else -> " ⇄" }
        }

        init {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(PanelFormat.RAIL_BG)
            isClickable = true
            setPadding(dp(8), dp(5), dp(8), dp(5))
            addView(button("←") { pkg?.let { windows[it]?.back() } })
            addView(icon, LayoutParams(dp(36), dp(36)).apply { marginStart = dp(14) })
            addView(name, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(google)
            addView(View(context), LayoutParams(dp(10), 1))
            addView(wheel)
            addView(View(context), LayoutParams(dp(10), 1))
            addView(sizes)
            addView(button("Aa") {
                sizing(sizes.visibility != VISIBLE)
                pkg?.let { size.text = "${GuestTaste.zoom(context, it)} %" }
            }.apply { contentDescription = qg(R.string.qg_app_size) })
            addView(View(context), LayoutParams(dp(10), 1))
            addView(whole)
            addView(View(context), LayoutParams(dp(10), 1))
            addView(alone)
            addView(View(context), LayoutParams(dp(10), 1))
            addView(button("✕", CLOSE) { pkg?.let(::close) }.apply { contentDescription = qg(R.string.qg_close_app); minimumWidth = dp(76) })
        }

        /** The size buttons take the place of the others: in half a screen there is no room for all. */
        private fun sizing(on: Boolean) {
            sizes.visibility = if (on) VISIBLE else GONE
            for (v in listOf(icon, whole)) v.visibility = if (on) GONE else VISIBLE
            name.visibility = if (on) INVISIBLE else VISIBLE
            alone.visibility = if (split && !on) VISIBLE else GONE
        }

        /** In a narrow half only the sign is left of the long button. */
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val label = if (MeasureSpec.getSize(widthMeasureSpec) < dp(560)) "▭" else "▭ " + qg(R.string.qg_only_this)
            if (alone.text != label) alone.text = label
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        private fun sized(up: Boolean) { pkg?.let { size.text = "${zoom(it, up)} %" } }

        private fun said(text: String) { google.text = text }

        fun bind(pkg: String?, split: Boolean) {
            this.split = split
            if (this.pkg != pkg) google.visibility = GONE
            sizing(sizes.visibility == VISIBLE && this.pkg == pkg)
            this.pkg = pkg
            wheelLook()
            visibility = if (pkg == null) View.GONE else View.VISIBLE
            val guest = pkg?.let { GuestStore.find(context, it) } ?: return
            GuestFaces.load(this, guest) {
                if (this.pkg != guest.pkg) return@load
                icon.setImageDrawable(it.icon)
                name.text = it.label
                google.visibility = if (it.google && !GuestGoogle.ready(context)) VISIBLE else GONE
                if (!bringingGoogle) google.text = "＋ Google"
            }
        }
    }

    /** Under a guest's window: seen only while the window is not there yet, or if it never comes. */
    @SuppressLint("ViewConstructor")
    private inner class Waiting(context: Context) : LinearLayout(context) {
        private val text = TextView(context).apply { textSize = 20f; gravity = Gravity.CENTER; setTextColor(PanelFormat.DIM); setPadding(0, 0, 0, dp(18)) }
        private var pkg: String? = null
        private val whole = button("⛶ " + qg(R.string.qg_open_full)) { pkg?.let(::toFull) }
        private val google = button("＋ " + qg(R.string.qg_google_add), PanelFormat.ACCENT) { pkg?.let { p -> bringGoogle(p) { text.text = it } } }.apply { setTextColor(PanelFormat.BG) }
        private val late = Runnable {
            val lacks = pkg?.let { GuestStore.find(context, it) }?.let { GuestFaces.known(it)?.google } == true && !GuestGoogle.ready(context)
            text.text = if (lacks) qg(R.string.qg_needs_google) else qg(R.string.qg_not_showing)
            google.visibility = if (lacks) View.VISIBLE else View.GONE
            whole.visibility = if (lacks) View.GONE else View.VISIBLE
        }

        init {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(text)
            for (b in listOf(google, whole)) addView(b, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun bind(pkg: String?) {
            visibility = if (pkg == null) View.GONE else View.VISIBLE
            if (this.pkg == pkg) return
            this.pkg = pkg
            removeCallbacks(late)
            whole.visibility = View.INVISIBLE
            google.visibility = View.GONE
            if (pkg == null) return
            text.text = qg(R.string.qg_opening, label(pkg))
            postDelayed(late, 9000)
        }
    }

    /** The windows and what goes around them, placed by hand: a guest's window never leaves its parent (it would close). */
    private inner class Stage(context: Context) : ViewGroup(context) {
        val headers = listOf(Header(context), Header(context))
        private val waiting = listOf(Waiting(context), Waiting(context))
        private val divider = TextView(context).apply {
            text = "⋮"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(PanelFormat.DIM)
            setBackgroundColor(PanelFormat.RAIL_BG)
            contentDescription = qg(R.string.qg_share_screen)
        }

        init {
            waiting.forEach(::addView)
            headers.forEach(::addView)
            addView(divider)
            addView(home)
            drag()
        }

        /** Moved with the finger; the guests change size once, when it is let go. */
        @SuppressLint("ClickableViewAccessibility")
        private fun drag() {
            var from = 0f
            divider.setOnTouchListener { v, e ->
                val along = if (wide()) e.rawX else e.rawY
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { from = along; v.bringToFront() }
                    MotionEvent.ACTION_MOVE -> if (wide()) v.translationX = along - from else v.translationY = along - from
                    MotionEvent.ACTION_UP -> {
                        v.translationX = 0f
                        v.translationY = 0f
                        share = if (Math.abs(along - from) < dp(8)) nextShare(share) else shareAfter(share, along - from, if (wide()) width else height)
                        rememberPair()
                        requestLayout()
                    }
                    MotionEvent.ACTION_CANCEL -> { v.translationX = 0f; v.translationY = 0f }
                }
                true
            }
        }

        private fun wide() = width >= height

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))

        private fun put(v: View, l: Int, t: Int, r: Int, b: Int) {
            v.measure(MeasureSpec.makeMeasureSpec((r - l).coerceAtLeast(0), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((b - t).coerceAtLeast(0), MeasureSpec.EXACTLY))
            v.layout(l, t, r, b)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val w = r - l
            val h = b - t
            val two = shown.size == 2 || picking && shown.size == 1
            val gap = dp(22)
            val cut = ((if (wide()) w else h) - gap) * share / 100
            val halves = when {
                !two -> listOf(intArrayOf(0, 0, w, h))
                wide() -> listOf(intArrayOf(0, 0, cut, h), intArrayOf(cut + gap, 0, w, h))
                else -> listOf(intArrayOf(0, 0, w, cut), intArrayOf(0, cut + gap, w, h))
            }
            divider.visibility = if (two) View.VISIBLE else View.GONE
            if (two) { if (wide()) put(divider, cut, 0, cut + gap, h) else put(divider, 0, cut, w, cut + gap) }
            val top = if (bare) 0 else dp(64)
            shown.forEachIndexed { i, pkg ->
                val a = halves[i]
                if (!bare) put(headers[i], a[0], a[1], a[2], a[1] + top)
                windows[pkg]?.let { put(it, a[0], a[1] + top, a[2], a[3]) }
            }
            val a = halves.last()
            waiting.forEachIndexed { i, v ->
                v.bind(shown.getOrNull(i))
                if (i < shown.size) halves[i].let { put(v, it[0], it[1] + top, it[2], it[3]) }
            }
            if (home.visibility == View.VISIBLE) put(home, a[0], a[1], a[2], a[3])
        }
    }

    companion object {
        const val CLOSE = 0xFFB23A48.toInt()
        private var live: WeakReference<GuestDeskActivity>? = null
        private var wanted: String? = null
        private var wantedBeside = false

        /** Pure: the first one's share after dragging the divider [moved] of [length] pixels, in steps of 5 %. */
        fun shareAfter(share: Int, moved: Float, length: Int): Int =
            if (length <= 0) share else (Math.round((share + moved * 100f / length) / 5f) * 5).coerceIn(25, 75)

        /** Pure: a tap on the divider instead of dragging it: halves, the first one bigger, the second one bigger. */
        fun nextShare(share: Int): Int = when { share in 45..55 -> 65; share > 55 -> 35; else -> 50 }

        private val ZOOM = Any()
        @Volatile private var bringingGoogle = false
        private const val FULL = "always_full"
        private const val TOLD = "first_told"
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("guest_desk", Context.MODE_PRIVATE)

        fun told(ctx: Context): Boolean = prefs(ctx).getBoolean(TOLD, false)

        /** What to know before the first app, once; [then] when it has been read (at once if it was before). */
        fun beforeFirst(ctx: Context, then: () -> Unit): android.app.AlertDialog? {
            if (told(ctx)) { then(); return null }
            return android.app.AlertDialog.Builder(ctx).setTitle(ctx.qg(R.string.qg_first_title)).setMessage(ctx.qg(R.string.qg_first_msg)).setCancelable(false)
                .setPositiveButton(ctx.qg(R.string.qg_ok)) { _, _ -> prefs(ctx).edit().putBoolean(TOLD, true).apply(); then() }.show().apply {
                    findViewById<TextView>(android.R.id.message)?.textSize = 20f
                    getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.textSize = 20f
                }
        }

        /** The driver prefers them full screen (or a car where the windows do not come up). */
        fun alwaysFull(ctx: Context): Boolean = prefs(ctx).getBoolean(FULL, false)

        /** [guest] with the whole screen for itself and only a tab of Unit+'s on the edge ([GuestTab]); what went wrong, or null. */
        fun openFull(ctx: Context, guest: GuestStore.Guest): String? {
            // In a window: it leaves it first, and opens when it has.
            live?.get()?.takeIf { !it.isDestroyed && guest.pkg in it.windows }?.let { it.toFull(guest.pkg); return null }
            if (GuestSlots.bringBack(ctx, guest.pkg)) {
                GuestDiary.opened(ctx, guest.pkg)
                return null
            }
            val launch = GuestStore.launchIntent(ctx, guest) ?: return ctx.qg(R.string.qg_no_screen, guest.pkg)
            return runCatching { ctx.startActivity(launch) }.fold({ GuestDiary.opened(ctx, guest.pkg); null }, {
                Log.e(GuestStore.TAG, "could not open ${guest.pkg}", it)
                ctx.qg(R.string.qg_open_fail, "${it.message}")
            })
        }

        /** Back to Qonecta, wherever it was: Android Auto, the car's panel, the home screen. The apps stay as they are. */
        fun goQonecta(ctx: Context) {
            val back = ctx.getSystemService(ActivityManager::class.java).appTasks.firstOrNull { t ->
                runCatching {
                    val info = t.taskInfo
                    val base = info?.baseIntent?.component?.className.orEmpty()
                    (info?.numActivities ?: 0) > 0 && ".guest." !in base && ".cluster." !in base
                }.getOrDefault(false)
            }
            if (back != null) back.moveToFront()
            else ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }

        /** Something was opened or closed from outside this screen. */
        fun changed() {
            live?.get()?.let { d -> d.runOnUiThread { if (!d.isDestroyed) d.refresh() } }
        }

        /** Opens [pkg] (or only the list) here, [beside] the one in view if there is one. */
        fun open(ctx: Context, pkg: String? = null, beside: Boolean = false) {
            wanted = pkg
            wantedBeside = beside
            // The list or the shop may be on top of the desk: they give way to the app.
            ctx.startActivity(Intent(ctx, GuestDeskActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            live?.get()?.takeIf { !it.isDestroyed && it.started }?.takeWanted()
        }
    }
}
