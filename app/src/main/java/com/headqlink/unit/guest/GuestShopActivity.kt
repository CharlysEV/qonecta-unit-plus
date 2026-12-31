package com.headqlink.unit.guest

import com.andrerinas.openheadunit.R
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.guest.GuestShop.State
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** «Tienda»: shelves, a search box and a card per app with one button (see [GuestShop]). */
class GuestShopActivity : Activity() {
    private lateinit var shelves: LinearLayout
    private lateinit var column: LinearLayout
    private lateinit var scroller: ScrollView
    private var shelf: String? = null
    private var words = ""

    override fun attachBaseContext(base: Context) = super.attachBaseContext(com.andrerinas.openheadunit.utils.LocaleHelper.wrapContext(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GuestShop.speak(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PanelFormat.BG)
            isClickable = true
            isFocusableInTouchMode = true // the keyboard stays down until the box is touched
            setPadding(dp(28), dp(20), dp(28), 0)
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(button("←", PanelFormat.SURFACE_TOP) { finish() })
        bar.addView(TextView(this).apply {
            text = qg(R.string.qg_shop)
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(PanelFormat.TEXT)
            setPadding(dp(20), 0, dp(24), 0)
        })
        bar.addView(EditText(this).apply {
            hint = qg(R.string.qg_search)
            textSize = 19f
            isSingleLine = true
            setTextColor(PanelFormat.TEXT)
            setHintTextColor(PanelFormat.DIM)
            background = shape(PanelFormat.SURFACE, 14)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) { words = s?.toString().orEmpty(); render() }
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(bar)
        shelves = LinearLayout(this).apply { setPadding(0, dp(16), 0, dp(8)) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(shelves) })
        column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(24)) }
        scroller = ScrollView(this).apply { addView(column) }
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        root.requestFocus()
        val app = applicationContext
        thread(name = "guest-shop-list") {
            val fresh = runCatching { GuestShop.refresh(app) }.onFailure { Log.i(GuestStore.TAG, "shop: list as it was ($it)") }.getOrDefault(false)
            val icons = runCatching { GuestShop.fetchIcons(app) }.getOrDefault(false)
            if (fresh || icons) onMain { showing?.render() }
        }
    }

    override fun onResume() { super.onResume(); showing = this; render() }
    override fun onPause() { if (showing === this) showing = null; super.onPause() }

    private fun render() {
        shelves.removeAllViews()
        (listOf<Pair<String?, String>>(null to qg(R.string.qg_all)) + GuestShop.SHELVES.map { it.key to qg(it.value) }).forEach { (key, name) ->
            shelves.addView(button(name, if (shelf == key) PanelFormat.ACCENT else PanelFormat.SURFACE_TOP, if (shelf == key) PanelFormat.BG else PanelFormat.TEXT) {
                shelf = key; render(); scroller.scrollTo(0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(10) })
        }
        column.removeAllViews()
        val found = GuestShop.find(GuestShop.items(this), shelf, words)
        if (found.isEmpty()) column.addView(note(qg(R.string.qg_none_found)))
        val (free, others) = found.partition { it.free }
        if (free.isNotEmpty()) { column.addView(heading(qg(R.string.qg_free_title), qg(R.string.qg_free_sub))); rows(free) }
        if (others.isNotEmpty()) {
            column.addView(heading(qg(R.string.qg_others_title), qg(R.string.qg_others_sub)))
            rows(others)
        }
    }

    private fun rows(list: List<GuestShop.Item>) {
        val perRow = (resources.displayMetrics.widthPixels / dp(420)).coerceIn(1, 4)
        list.chunked(perRow).forEach { chunk ->
            val row = LinearLayout(this)
            chunk.forEach { row.addView(card(it), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }) }
            repeat(perRow - chunk.size) { row.addView(View(this), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(5), 0, dp(5), 0) }) }
            column.addView(row)
        }
    }

    private fun card(item: GuestShop.Item): View {
        val state = GuestShop.state(item, GuestShop.have(this, item.pkg))
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = shape(PanelFormat.SURFACE, 18)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val icon = GuestShop.icon(this, item)
        if (icon != null) row.addView(ImageView(this).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(dp(56), dp(56)))
        else row.addView(TextView(this).apply {
            text = item.name.take(1)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(PanelFormat.TEXT)
            background = shape(PanelFormat.SURFACE_TOP, 14)
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(10), 0) }
        words.addView(line(item.name, 18f, PanelFormat.TEXT, 1).apply { typeface = Typeface.DEFAULT_BOLD })
        if (item.about.isNotEmpty()) words.addView(line(item.about, 15f, PanelFormat.DIM, 2))
        if (item.free) words.addView(line("${size(item.size)} · ${item.version}", 13f, PanelFormat.DIM, 1))
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val at = busy[item.pkg]
        row.addView(when {
            at != null -> button(if (at < 0) qg(R.string.qg_queued) else if (at >= 100) qg(R.string.qg_saving) else "$at %", PanelFormat.SURFACE_TOP) {}.also { marks[item.pkg] = it }
            state == State.OPEN -> button(qg(R.string.qg_open), PanelFormat.SURFACE_TOP) { GuestDeskActivity.open(this, item.pkg); finish() }
            state == State.UPDATE -> button(qg(R.string.qg_update), PanelFormat.ACCENT, PanelFormat.BG) { get(item) }
            state == State.GET -> button(qg(R.string.qg_download), PanelFormat.ACCENT, PanelFormat.BG) { get(item) }
            else -> button(qg(R.string.qg_bring), PanelFormat.SURFACE_TOP) { bring(item) }
        })
        return row
    }

    private fun get(item: GuestShop.Item) {
        if (busy.containsKey(item.pkg)) return
        busy[item.pkg] = -1
        render()
        val app = applicationContext
        // One after the other, and it goes on when the driver leaves this screen.
        worker.execute {
            val result = runCatching { GuestShop.get(app, item) { p -> onMain { busy[item.pkg] = p; marks[item.pkg]?.text = if (p >= 100) qg(R.string.qg_saving) else "$p %" } } }
            onMain {
                busy.remove(item.pkg)
                marks.remove(item.pkg)
                result.onFailure { Log.w(GuestStore.TAG, "shop: ${item.pkg}", it) }
                Toast.makeText(app, result.fold({ qg(R.string.qg_added_named, item.name) }, { qg(R.string.qg_dl_fail, item.name, it.message ?: qg(R.string.qg_no_net)) }), Toast.LENGTH_LONG).show()
                showing?.render()
                GuestDeskActivity.changed()
            }
        }
    }

    private fun bring(item: GuestShop.Item) {
        val aurora = GuestStore.find(this, GuestShop.AURORA) != null
        AlertDialog.Builder(this).setTitle(item.name)
            .setMessage(qg(R.string.qg_bring_msg))
            .setPositiveButton(qg(R.string.qg_from_usb)) { _, _ -> startActivity(Intent(this, GuestLabActivity::class.java)) }
            .setNeutralButton(if (aurora) qg(R.string.qg_aurora_open) else qg(R.string.qg_aurora_get)) { _, _ ->
                if (aurora) { GuestDeskActivity.open(this, GuestShop.AURORA); finish() }
                else GuestShop.items(this).firstOrNull { it.pkg == GuestShop.AURORA }?.let(::get)
            }
            .setNegativeButton(qg(R.string.qg_cancel), null).show().apply {
                findViewById<TextView>(android.R.id.message)?.textSize = 20f
                listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE).forEach { getButton(it)?.textSize = 20f }
            }
    }

    // ------------------------------------------------------------------ pieces

    private fun heading(title: String, sub: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(14), dp(6), dp(8))
        addView(line(title, 21f, PanelFormat.TEXT, 1).apply { typeface = Typeface.DEFAULT_BOLD })
        addView(line(sub, 15f, PanelFormat.DIM, 2))
    }

    private fun note(what: String) = line(what, 18f, PanelFormat.DIM, 3).apply { setPadding(dp(8), dp(24), dp(8), dp(24)) }

    private fun line(what: String, sp: Float, color: Int, lines: Int) = TextView(this).apply {
        text = what; textSize = sp; maxLines = lines; ellipsize = TextUtils.TruncateAt.END; setTextColor(color)
    }

    private fun button(label: String, color: Int, ink: Int = PanelFormat.TEXT, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 17f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 1
        setTextColor(ink)
        background = shape(color, 14)
        setPadding(dp(18), 0, dp(18), 0)
        minimumHeight = dp(52)
        setOnClickListener { onClick() }
    }

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun size(bytes: Long) = "${(bytes / 1_000_000).coerceAtLeast(1)} MB"
    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private val worker = Executors.newSingleThreadExecutor { Thread(it, "guest-shop") }
        private val main = android.os.Handler(android.os.Looper.getMainLooper())
        /** Package → percent, -1 while it waits its turn. Main thread only, as the two below. */
        private val busy = HashMap<String, Int>()
        private val marks = HashMap<String, TextView>()
        private var showing: GuestShopActivity? = null
        private fun onMain(act: () -> Unit) { main.post(act) }
    }
}
