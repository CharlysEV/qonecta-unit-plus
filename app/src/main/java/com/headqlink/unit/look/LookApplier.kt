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
        return !QFonts.isCustom(HomeLook.fontId) && !HomeLook.customAccentActive && !HomeLook.neutral &&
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
            neutral = HomeLook.neutral,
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
        val neutral: Boolean = false,
    )

    // ------------------------------------------------------------------ neutral surfaces ("Sober")

    /** Takes the colour out of a surface: the same lightness, in grey. Keeps the alpha. */
    fun grey(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val y = ((r * 299 + g * 587 + b * 114) / 1000f).roundToInt().coerceIn(0, 255)
        return (color and 0xFF000000.toInt()) or (y shl 16) or (y shl 8) or y
    }

    /** How coloured [color] is, 0..1 (HSV saturation). */
    fun saturation(color: Int): Float {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        return if (mx == 0) 0f else (mx - mn) / mx.toFloat()
    }

    /**
     * Text and icons: tinted greys (slate, blue-grey) become plain grey; a colour that says
     * something — connected, charging, a warning — is left as it is.
     */
    fun neutralText(color: Int): Int = if (saturation(color) < STATE_SATURATION) grey(color) else color

    /** A fixed surface, edge or text colour as the home's theme wants it: itself, or its grey. */
    fun tone(color: Int, neutral: Boolean = HomeLook.neutral): Int = if (neutral) grey(color) else color

    /**
     * A dialog of the home, dressed like it: the window loses its tint with the "Sober" theme.
     * The Material dialog paints its sheet with its own tint filter, so a colour filter does
     * nothing there: the fill colour itself is swapped, and the original kept to go back.
     */
    fun toneWindow(window: android.view.Window?) {
        val decor = window?.decorView ?: return
        var bg: android.graphics.drawable.Drawable? = decor.background
        if (bg is android.graphics.drawable.InsetDrawable) bg = bg.drawable
        val sheet = bg as? com.google.android.material.shape.MaterialShapeDrawable ?: return
        val original = decor.getTag(R.id.ql_tag_neutral_bg) as? ColorStateList
            ?: sheet.fillColor?.also { decor.setTag(R.id.ql_tag_neutral_bg, it) }
            ?: return
        sheet.fillColor = if (HomeLook.neutral) ColorStateList.valueOf(grey(original.defaultColor)) else original
    }

    /** From here up a text colour is taken as a state, not as a tint. */
    const val STATE_SATURATION = 0.55f

    /**
     * How many leading characters of [s] are a picture emoji and the space after it (0 if none).
     * Dots and stars used as state marks (●, ★) are not pictures and stay.
     */
    fun leadingEmoji(s: CharSequence?): Int {
        if (s.isNullOrEmpty()) return 0
        var i = 0
        var seen = false
        while (i < s.length) {
            val cp = Character.codePointAt(s, i)
            val picture = cp in 0x1F000..0x1FAFF
            val glue = cp == 0xFE0F || cp == 0x200D
            if (picture) seen = true
            if (!picture && !(seen && glue)) break
            i += Character.charCount(cp)
        }
        if (!seen) return 0
        while (i < s.length && s[i] == ' ') i++
        return i
    }

    private val GREY_FILTER by lazy {
        android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) })
    }

    private fun neutralList(list: ColorStateList?, text: Boolean): ColorStateList? {
        list ?: return null
        fun map(c: Int) = if (text) neutralText(c) else grey(c)
        if (!list.isStateful) {
            val c = list.defaultColor
            val n = map(c)
            return if (n == c) null else ColorStateList.valueOf(n)
        }
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(android.R.attr.state_selected),
            intArrayOf(android.R.attr.state_pressed),
            intArrayOf(),
        )
        val colors = IntArray(states.size) { map(list.getColorForState(states[it], list.defaultColor)) }
        return ColorStateList(states, colors)
    }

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
            if (spec.neutral) {
                neutralList(v.cardBackgroundColor, text = false)?.let { v.setCardBackgroundColor(it) }
                neutralList(v.strokeColorStateList, text = false)?.let { v.setStrokeColor(it) }
            }
        }
        if (spec.neutral && v is android.widget.ImageView) {
            neutralList(v.imageTintList, text = true)?.let { v.imageTintList = it }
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
        if (spec.neutral) {
            if (t !is android.widget.EditText) {
                val txt = t.text
                val cut = leadingEmoji(txt)
                if (cut > 0 && cut < txt.length) t.text = txt.subSequence(cut, txt.length)
            }
            neutralList(t.textColors, text = true)?.let { t.setTextColor(it) }
            if (t !is MaterialButton) {
                androidx.core.widget.TextViewCompat.getCompoundDrawableTintList(t)?.let { l ->
                    neutralList(l, text = true)?.let { androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(t, it) }
                }
            }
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
        if (spec.neutral) {
            neutralList(b.backgroundTintList, text = false)?.let { b.backgroundTintList = it }
            neutralList(b.strokeColor, text = false)?.let { b.strokeColor = it }
            neutralList(b.iconTint, text = true)?.let { b.iconTint = it }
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
        if (spec.neutral && v !is MaterialButton && v !is MaterialCardView) {
            // Fill and border at once, whatever the drawable is. The home background draws itself
            // (its picture must keep its colours) and ignores filters.
            val any = v.background
            if (any != null && any !is HomeBackgroundDrawable && v.getTag(R.id.ql_tag_neutral_bg) !== any) {
                val own = any.mutate()
                own.colorFilter = GREY_FILTER
                v.setTag(R.id.ql_tag_neutral_bg, own)
            }
        }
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
