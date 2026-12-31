package com.headqlink.unit.extended.plus

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelLook
import com.headqlink.unit.extended.PanelScale
import com.headqlink.unit.extended.PanelScale.setScaledTextSize
import com.headqlink.unit.look.QFonts
import kotlin.math.roundToInt

/**
 * All the folders of a TV list at once, in a grid with its own search: a big list has hundreds and sliding the row of
 * buttons took forever. The ones with a star go first, here and in the row.
 */
object TvFolders {
    /** With fewer, the row of buttons is enough. */
    const val MIN_FOLDERS = 8

    private const val PREFS = "qu_tv_folders"
    private const val K_STARRED = "starred"
    private const val STAR = 0xFFFFC53D.toInt()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun starred(ctx: Context): Set<String> = prefs(ctx).getStringSet(K_STARRED, emptySet()).orEmpty().toSet()

    private fun toggle(ctx: Context, name: String) {
        val now = starred(ctx)
        prefs(ctx).edit().putStringSet(K_STARRED, if (name in now) now - name else now + name).apply()
    }

    /** The starred ones first, each group in the list's own order. */
    fun ordered(names: List<String>, starred: Set<String>): List<String> =
        names.partition { it in starred }.let { (a, b) -> a + b }

    private fun fold(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    /** Folders whose name holds every word of [query], ignoring case and accents. */
    fun matching(names: List<String>, query: String): List<String> {
        val words = fold(query).split(' ').filter { it.isNotBlank() }
        return if (words.isEmpty()) names else names.filter { n -> fold(n).let { f -> words.all { it in f } } }
    }

    fun show(ctx: Context, names: List<String>, counts: Map<String, Int>, current: String, onStars: () -> Unit, onPick: (String) -> Unit) {
        val sf = PanelScale.factor(ctx)
        fun u(v: Int): Int = (v * sf).roundToInt()
        fun box(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
            cornerRadius = PanelLook.corner(u(radius).toFloat())
            setColor(color)
            setStroke(u(1).coerceAtLeast(1), stroke)
        }
        fun label(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
            text = s
            setTextColor(color)
            setScaledTextSize(sf, size)
            if (bold) typeface = QFonts.create("sans-serif-medium", Typeface.BOLD)
        }
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        val dialog = Dialog(ctx)
        val metrics = ctx.resources.displayMetrics
        val columns = (metrics.widthPixels * 0.86f / u(300)).toInt().coerceIn(2, 5)
        var stars = starred(ctx)
        var shown = ordered(names, stars)

        class Tile(val root: LinearLayout, val name: TextView, val count: TextView, val star: TextView) : RecyclerView.ViewHolder(root)
        val adapter = object : RecyclerView.Adapter<Tile>() {
            override fun getItemCount() = shown.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Tile {
                val name = label("", 16f, PanelFormat.TEXT, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
                val count = label("", 13f, PanelFormat.DIM)
                val star = label("☆", 24f, PanelFormat.DIM).apply { gravity = Gravity.CENTER; minWidth = u(54); minHeight = u(54) }
                val root = LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = u(74)
                    setPadding(u(16), u(8), u(6), u(8))
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(name)
                        addView(count)
                    }, LinearLayout.LayoutParams(0, wrap, 1f))
                    addView(star)
                    layoutParams = RecyclerView.LayoutParams(match, wrap).apply { setMargins(u(5), u(5), u(5), u(5)) }
                }
                return Tile(root, name, count, star)
            }

            override fun onBindViewHolder(h: Tile, position: Int) {
                val folder = shown[position]
                val on = folder == current
                h.name.text = folder
                h.count.text = counts[folder]?.toString().orEmpty()
                h.count.visibility = if (counts[folder] == null) android.view.View.GONE else android.view.View.VISIBLE
                h.star.text = if (folder in stars) "★" else "☆"
                h.star.setTextColor(if (folder in stars) STAR else PanelFormat.DIM)
                h.root.background = box(PanelFormat.SURFACE_HI, if (on) PanelFormat.ACCENT else PanelFormat.OUTLINE, 14)
                h.root.setOnClickListener { dialog.dismiss(); onPick(folder) }
                h.star.setOnClickListener {
                    toggle(ctx, folder)
                    stars = starred(ctx)
                    // It stays where it is under the finger; it goes first the next time.
                    val at = h.bindingAdapterPosition
                    if (at >= 0) notifyItemChanged(at)
                    onStars()
                }
            }
        }

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(22), u(18), u(22), u(18))
            background = box(PanelFormat.SURFACE, PanelFormat.OUTLINE, 20)
            isFocusableInTouchMode = true
        }
        val input = EditText(ctx).apply {
            hint = ctx.getString(R.string.qz_tv_folders_find)
            setTextColor(PanelFormat.TEXT)
            setHintTextColor(PanelFormat.FAINT)
            setScaledTextSize(sf, 16f)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(u(16), u(12), u(16), u(12))
            background = box(PanelFormat.BG, PanelFormat.ACCENT, 12)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    shown = matching(ordered(names, stars), s?.toString().orEmpty())
                    adapter.notifyDataSetChanged()
                }
            })
        }
        col.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(ctx.getString(R.string.qz_tv_folders), 20f, PanelFormat.TEXT, true))
            addView(input, LinearLayout.LayoutParams(0, wrap, 1f).apply { marginStart = u(18); marginEnd = u(12) })
            addView(label("✕", 20f, PanelFormat.TEXT, true).apply {
                gravity = Gravity.CENTER
                minWidth = u(54)
                minHeight = u(54)
                background = box(PanelFormat.SURFACE_HI, PanelFormat.OUTLINE, 14)
                setOnClickListener { dialog.dismiss() }
            })
        }, LinearLayout.LayoutParams(match, wrap).apply { bottomMargin = u(10) })
        col.addView(RecyclerView(ctx).apply {
            layoutManager = GridLayoutManager(ctx, columns)
            this.adapter = adapter
        }, LinearLayout.LayoutParams(match, 0, 1f))

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(col)
        dialog.window?.setBackgroundDrawable(ColorDrawable(0))
        dialog.window?.setLayout((metrics.widthPixels * 0.9f).toInt(), (metrics.heightPixels * 0.86f).toInt())
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        dialog.show()
    }
}
