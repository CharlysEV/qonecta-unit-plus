package com.headqlink.unit.companion

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Cabeceras de sección y selectores comunes de Companion. */
object LookViews {
    // Solo se retiran adornos de etiquetas. Los avisos y los botones de un solo símbolo se conservan.
    private val decoration = Regex("^(?:🚀|🌐|📖|📋|📊|💾|📥|⚙️|💶|💰|⚡|🔒|🟢|🔵|📷|🔗|📦|📱|🔄|🗺️|👻|💙|📤|🔑|🔢|🗑|💡|🔍|🛣️|📌|🧭|🎮|📝|👤|📍|🚗|📄|📂|🛠️|🧾|☁️|📏|➕|📲|📡|🌍|🔧|🏠|🗂️|🧪|📎|🚘|🚙|📶|📁|🔋|🔌|🧩|🗓️|💬|🔔|⏸|▶)[ \n]+(?=.+)")
    fun caption(label: String) = label.replaceFirst(decoration,"")

    fun panel(ctx: Context): GradientDrawable {
        val p = CompanionLook.c
        val density = ctx.resources.displayMetrics.density
        return GradientDrawable().apply {
            setColor(p.surface)
            cornerRadius = density * 24f
            if (p.light) setStroke(1,p.outline)
        }
    }

    class Hero(val view: LinearLayout, private val headlineView: TextView, private val subView: TextView) {
        fun set(headline: String, sub: String = "") {
            headlineView.text = headline
            subView.text = sub
            subView.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Indicador de sección. Los botones crecen con el texto de cada idioma. */
    fun sections(ctx: Context, names: List<String>, current: Int, select: (Int) -> Unit): LinearLayout {
        val p = CompanionLook.c
        fun dp(n: Int) = (n*ctx.resources.displayMetrics.density).toInt()
        return LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4),dp(4),dp(4),dp(4))
            background = GradientDrawable().apply { setColor(p.surface); cornerRadius = dp(18).toFloat() }
            layoutParams = LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(12) }
            names.forEachIndexed { index, name ->
                addView(TextView(ctx).apply {
                    text = name
                    textSize = 13f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    isSelected = index == current
                    setTextColor(if (isSelected) p.accent else p.dim)
                    setPadding(dp(4),dp(8),dp(4),dp(8))
                    background = GradientDrawable().apply {
                        setColor(if (index == current) p.accentSoft else Color.TRANSPARENT)
                        cornerRadius = dp(14).toFloat()
                    }
                    applyActionFeedback()
                    setOnClickListener { if (index != current) select(index) }
                }, LinearLayout.LayoutParams(0,-1,1f))
            }
        }
    }

    private fun panorama(ctx: Context, artwork: Int, label: String, headline: String, sub: String,
                         actionLabel: String?, onAction: (() -> Unit)?): Hero {
        fun dp(n: Int) = (n*ctx.resources.displayMetrics.density).toInt()
        fun line(size: Float, color: Int) = TextView(ctx).apply {
            setTextColor(color)
            textSize = size
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val box = object : LinearLayout(ctx) {
            // Una ilustración de alta resolución no debe fijar la altura de la cabecera.
            override fun getSuggestedMinimumHeight() = minimumHeight
            override fun getSuggestedMinimumWidth() = 0
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(166)
            setPadding(dp(19),dp(18),dp(15),dp(18))
            setBackgroundResource(artwork)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0,0,v.width,v.height,dp(24).toFloat())
                }
            }
            clipToOutline = true
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(ctx)
        row.addView(col,LinearLayout.LayoutParams(0,-2,.64f))
        row.addView(View(ctx),LinearLayout.LayoutParams(0,1,.36f))
        box.addView(row,LinearLayout.LayoutParams(-1,-2))
        col.addView(line(12f,0xFF8AEDD5.toInt()).apply {
            text = label
            letterSpacing = .035f
        })
        val title = line(25f,Color.WHITE).apply { letterSpacing = -.025f; setPadding(0,dp(7),0,dp(5)) }
        val detail = line(13f,0xFFE0EAF5.toInt()).apply { setLineSpacing(0f,1.08f) }
        col.addView(title)
        col.addView(detail)
        if (actionLabel != null && onAction != null) {
            col.addView(line(14f,0xFF092C27.toInt()).apply {
                text = actionLabel + "   ›"
                gravity = Gravity.CENTER
                setPadding(dp(16),dp(6),dp(16),dp(6))
                background = GradientDrawable().apply { setColor(0xFF8AEDD5.toInt()); cornerRadius=dp(14).toFloat() }
                applyActionFeedback()
                setOnClickListener { onAction() }
            },LinearLayout.LayoutParams(-2,-2).apply { topMargin=dp(11) })
        }
        return Hero(box,title,detail).also { it.set(headline,sub) }
    }

    fun hero(
        ctx: Context,
        label: String,
        artwork: Int,
        headline: String = "",
        sub: String = "",
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ): Hero {
        val p = CompanionLook.c
        val design = CompanionLook.home
        if (!CompanionLook.isBrisa && design == CompanionLook.HOME_CLASSIC) return panorama(ctx,artwork,label,headline,sub,actionLabel,onAction)
        val tiles = design == CompanionLook.HOME_TILES
        val remote = design == CompanionLook.HOME_REMOTE || (CompanionLook.isBrisa && design == CompanionLook.HOME_CLASSIC)
        val onBand = if (tiles) p.onAccent else p.text
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        fun rounded(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius * d
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }
        fun tv(s: String, sp: Float, color: Int, bold: Boolean) = TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            when {
                tiles -> {
                    background = rounded(p.accent, 26)
                    setPadding(dp(18), dp(16), dp(18), dp(18))
                }
                remote -> {
                    background = if (CompanionLook.isBrisa) BrisaHorizon(p, dp(22).toFloat()) else rounded(p.surface, 22, p.outline)
                    setPadding(dp(18), dp(16), dp(18), dp(18))
                }
                else -> setPadding(dp(2), dp(6), dp(2), dp(8))
            }
        }
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            tv(if (remote) label.uppercase() else label, if (remote) 12.5f else 14f, if (tiles) onBand else if (remote) p.accent else p.dim, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        if (actionLabel != null && onAction != null) {
            top.addView(tv(actionLabel, 13.5f, if (tiles) p.accent else p.onAccent, true).apply {
                background = rounded(if (tiles) p.onAccent else p.accent, 18)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                isClickable = true
                setOnClickListener { onAction() }
            })
        }
        box.addView(top)
        val headlineView = tv(headline, if (design == CompanionLook.HOME_LIST) 32f else 29f, onBand, true).apply {
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(0f, 1.05f)
        }
        val subView = tv(sub, 13.5f, if (tiles) onBand else p.dim, false).apply { setPadding(0, dp(6), 0, 0) }
        box.addView(headlineView)
        box.addView(subView)
        return Hero(box, headlineView, subView).also { it.set(headline, sub) }
    }
}
