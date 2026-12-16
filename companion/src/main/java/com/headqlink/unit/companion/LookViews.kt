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

/**
 * The top of a tab in the designs other than the classic one: what the tab is about said in one large line,
 * in the manner of the chosen design (colour band, card or plain text).
 */
object LookViews {
    class Hero(val view: LinearLayout, private val headlineView: TextView, private val subView: TextView) {
        fun set(headline: String, sub: String = "") {
            headlineView.text = headline
            subView.text = sub
            subView.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        }
    }

    /** Null in the classic design: the caller keeps its plain title. */
    fun hero(
        ctx: Context,
        label: String,
        headline: String = "",
        sub: String = "",
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ): Hero? {
        val p = CompanionLook.c
        val design = CompanionLook.home
        if (design == CompanionLook.HOME_CLASSIC) return null
        val tiles = design == CompanionLook.HOME_TILES
        val remote = design == CompanionLook.HOME_REMOTE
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
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            when {
                tiles -> {
                    background = rounded(p.accent, 26)
                    setPadding(dp(18), dp(16), dp(18), dp(18))
                }
                remote -> {
                    background = rounded(p.surface, 22, p.outline)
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
