package com.headqlink.unit.look

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.headqlink.unit.extended.PanelLook
import kotlin.math.roundToInt

/**
 * Paints the home screen's chosen look ([HomeLook]) over a view tree that was built for the
 * original look: the typeface, the corner style, the accent colour and the size. The Extended
 * panel has its own personalisation ([PanelLook]); from it this object only borrows the panel's
 * lettering in [applyFonts], so neither side ever changes the other.
 *
 * It only ever moves forward from what the layout and the screen code set, and remembers each
 * view's original typeface, size and corner in tags, so running it again after the screen
 * refreshes is safe and cheap. Switching back to the original look recreates the screen instead
 * of trying to undo every change.
 */
object LookApplier {

    /** The original Qonecta turquoise, as written in layouts and code. */
    const val ORIGINAL_ACCENT = 0xFF00E5C7.toInt()
    private const val ORIGINAL_ACCENT_BG = 0xFF0E2C30.toInt()
    private const val ORIGINAL_ACCENT_CONTAINER = 0xFF0E3B37.toInt()

    /** Accent of the home screen and the screens around it (settings, dialogs). */
    fun accent(context: Context): Int {
        HomeLook.ensureLoaded(context)
        return accentNow()
    }

    fun accentBg(context: Context): Int {
        HomeLook.ensureLoaded(context)
        return accentBgNow()
    }

    fun onAccent(context: Context): Int {
        HomeLook.ensureLoaded(context)
        return onAccentNow()
    }

    /** As [accent], for code without a Context (HomeLook is loaded at app start). */
    fun accentNow(): Int = if (!HomeLook.customAccentActive) ORIGINAL_ACCENT else HomeLook.preset.accentNight

    fun accentBgNow(): Int = if (!HomeLook.customAccentActive) ORIGINAL_ACCENT_BG else HomeLook.preset.accentBgNight

    fun onAccentNow(): Int {
        if (!HomeLook.customAccentActive) return 0xFF04150E.toInt()
        return if (PanelLook.isDark(accentNow())) 0xFFFFFFFF.toInt() else HomeLook.preset.onAccentNight
    }

    /** Whether anything differs from the original look (otherwise [apply] has nothing to do). */
    fun isOriginal(context: Context): Boolean {
        HomeLook.ensureLoaded(context)
        return !QFonts.isCustom(HomeLook.fontId) && !HomeLook.customAccentActive &&
            HomeLook.cornerStyle == PanelLook.CORNER_ROUNDED && HomeLook.uiScalePct == 100
    }

    /**
     * @param scaleText also apply the home size to text (false for screens with their own size).
     */
    fun apply(root: View, scaleText: Boolean) {
        val ctx = root.context
        if (isOriginal(ctx)) return
        val spec = Spec(
            fontId = HomeLook.fontId,
            customFont = QFonts.isCustom(HomeLook.fontId),
            recolor = HomeLook.customAccentActive,
            accent = accent(ctx),
            accentBg = accentBg(ctx),
            textScale = if (scaleText) HomeLook.uiScale else 1f,
        )
        walk(root, ctx, spec)
    }

    private data class Spec(
        val fontId: String,
        val customFont: Boolean,
        val recolor: Boolean,
        val accent: Int,
        val accentBg: Int,
        val textScale: Float,
        val fontsOnly: Boolean = false,
    )

    /**
     * Only the typeface, for the Extended panels: they build their own colours, corners and size
     * from PanelLook already, but some texts never set a typeface and would stay in the system one.
     * Uses the panel's own lettering, never the home screen's.
     */
    fun applyFonts(root: View) {
        val ctx = root.context
        val fontId = QFonts.panelFontId(ctx)
        if (!QFonts.isCustom(fontId)) return
        walk(root, ctx, Spec(fontId = fontId, customFont = true, recolor = false, accent = 0, accentBg = 0, textScale = 1f, fontsOnly = true))
    }

    private fun walk(v: View, ctx: Context, spec: Spec) {
        if (v.getTag(R.id.ql_tag_skip) == true) return
        if (v is TextView) themeText(v, ctx, spec)
        if (spec.fontsOnly) {
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), ctx, spec)
            return
        }
        if (v is MaterialButton) themeButton(v, spec)
        if (v is MaterialCardView) {
            val base = (v.getTag(R.id.ql_tag_base_corner) as? Float) ?: v.radius.also { v.setTag(R.id.ql_tag_base_corner, it) }
            v.radius = HomeLook.corner(base)
        }
        themeBackground(v, spec)
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i), ctx, spec)
        }
    }

    private fun themeText(t: TextView, ctx: Context, spec: Spec) {
        if (spec.customFont) {
            val base = t.getTag(R.id.ql_tag_base_typeface) as? Typeface
                ?: (t.typeface ?: Typeface.DEFAULT).also { t.setTag(R.id.ql_tag_base_typeface, it) }
            // The screen code may have set a new system typeface since: follow its weight.
            val cur = t.typeface
            val bold = QFonts.typeface(ctx, spec.fontId, true)
            val regular = QFonts.typeface(ctx, spec.fontId, false)
            val ref = if (cur != null && cur !== bold && cur !== regular) cur else base
            val themed = if (QFonts.isBoldish(ref)) bold else regular
            if (themed != null && t.typeface !== themed) t.typeface = themed
        }
        if (spec.textScale != 1f) {
            val basePx = (t.getTag(R.id.ql_tag_base_text_px) as? Float) ?: t.textSize.also { t.setTag(R.id.ql_tag_base_text_px, it) }
            val want = basePx * spec.textScale
            if (kotlin.math.abs(t.textSize - want) > 0.5f) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, want)
            val lp = t.layoutParams
            if (lp != null && lp.height > 0) {
                val baseH = (t.getTag(R.id.ql_tag_base_height) as? Int) ?: lp.height.also { t.setTag(R.id.ql_tag_base_height, it) }
                val wantH = (baseH * spec.textScale).roundToInt()
                if (lp.height != wantH) { lp.height = wantH; t.layoutParams = lp }
            }
        }
        if (spec.recolor) {
            val tc = t.textColors
            if (tc != null && tc.defaultColor == ORIGINAL_ACCENT) t.setTextColor(spec.accent)
        }
    }

    private fun themeButton(b: MaterialButton, spec: Spec) {
        val base = (b.getTag(R.id.ql_tag_base_corner) as? Int) ?: b.cornerRadius.also { b.setTag(R.id.ql_tag_base_corner, it) }
        val want = HomeLook.corner(base.toFloat()).roundToInt()
        if (b.cornerRadius != want) b.cornerRadius = want
        if (spec.recolor) {
            recolorList(b.backgroundTintList, spec)?.let { b.backgroundTintList = it }
            recolorList(b.strokeColor, spec)?.let { b.strokeColor = it }
            recolorList(b.iconTint, spec)?.let { b.iconTint = it }
        }
    }

    private fun recolorList(list: ColorStateList?, spec: Spec): ColorStateList? {
        val c = list?.defaultColor ?: return null
        return when (c) {
            ORIGINAL_ACCENT -> ColorStateList.valueOf(spec.accent)
            ORIGINAL_ACCENT_BG, ORIGINAL_ACCENT_CONTAINER -> ColorStateList.valueOf(spec.accentBg)
            else -> null
        }
    }

    private fun themeBackground(v: View, spec: Spec) {
        val bg = v.background as? GradientDrawable ?: return
        // Layout backgrounds share their state with every view using the same resource: own it first.
        val g = bg.mutate() as? GradientDrawable ?: return
        // The tag remembers which drawable its base corner belongs to: screens rebuild backgrounds.
        @Suppress("UNCHECKED_CAST")
        val saved = v.getTag(R.id.ql_tag_bg_corner) as? Pair<GradientDrawable, Float>
        val base = if (saved != null && saved.first === g) saved.second else {
            val r = runCatching { g.cornerRadius }.getOrDefault(0f)
            v.setTag(R.id.ql_tag_bg_corner, g to r)
            r
        }
        if (base > 0f) {
            val want = HomeLook.corner(base)
            if (runCatching { g.cornerRadius }.getOrDefault(base) != want) g.cornerRadius = want
        }
        if (spec.recolor) {
            val c = runCatching { g.color?.defaultColor }.getOrNull()
            when (c) {
                ORIGINAL_ACCENT -> g.setColor(spec.accent)
                ORIGINAL_ACCENT_BG, ORIGINAL_ACCENT_CONTAINER -> g.setColor(spec.accentBg)
            }
        }
    }

    /** Makes [apply] leave a subtree alone (e.g. the home editor's own toolbar). */
    fun skip(v: View) = v.setTag(R.id.ql_tag_skip, true)
}
