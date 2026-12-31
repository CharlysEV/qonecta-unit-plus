package com.headqlink.unit.look

import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The lettering of the home screen that has no card behind it: the name, BT · Wi-Fi · USB and the
 * version, straight on the driver's picture. Its colours were made for the dark blue of the themes,
 * so on a light picture it was lost. It is white or black, as the driver says, or as the picture asks.
 *
 * Only over a background: without one the theme's own colours are right and nothing here is touched.
 */
object HomeInk {

    const val AUTO = "auto"
    const val WHITE = "white"
    const val BLACK = "black"
    val MODES = listOf(AUTO, WHITE, BLACK)

    enum class Ink { THEME, WHITE, BLACK }

    /** Up to here the background is as dark as the themes' own, and their colours read well. */
    private const val THEME_MAX = 0.02f

    /** White keeps a contrast of 3 to 1 up to here (1.05 / 0.35); past it black reads better. */
    private const val WHITE_MAX = 0.30f

    /** @param light relative luminance behind the text, 0..1, or null when it is not known yet. */
    fun choose(mode: String, light: Float?): Ink = when {
        mode == WHITE -> Ink.WHITE
        mode == BLACK -> Ink.BLACK
        light == null || light <= THEME_MAX -> Ink.THEME
        light <= WHITE_MAX -> Ink.WHITE
        else -> Ink.BLACK
    }

    /** Relative luminance of a colour (WCAG), 0 black .. 1 white. */
    fun luminance(color: Int): Float {
        fun linear(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return (0.2126 * linear((color shr 16) and 0xFF) + 0.7152 * linear((color shr 8) and 0xFF) + 0.0722 * linear(color and 0xFF)).toFloat()
    }

    // ------------------------------------------------------------------ painting

    private const val INK_WHITE = 0xFFFFFFFF.toInt()
    private const val INK_BLACK = 0xFF0B1118.toInt()

    /** What a text had before the ink, to give it back, and what the ink put on it. */
    private class Worn(val colors: ColorStateList, val painted: ColorStateList, val background: Drawable?, val pill: Drawable?)

    /** @param background null when the lettering must keep the theme's colours. */
    fun apply(root: View, background: HomeBackgroundDrawable?, mode: String) {
        val header = listOfNotNull(
            root.findViewById<TextView>(R.id.home_app_name),
            root.findViewById(R.id.hw_dot_bt), root.findViewById(R.id.hw_dot_wifi), root.findViewById(R.id.hw_dot_usb),
            root.findViewById(R.id.home_version_badge),
        )
        paint(root, header, background, mode)
        // The "Interface" theme leaves the list of phones without a card: its title is on the picture too.
        val title = root.findViewById<TextView>(R.id.paired_section_header) ?: return
        val bare = root.findViewById<View>(R.id.home_paired_dock)?.background == null
        paint(root, listOf(title), background.takeIf { bare }, mode)
    }

    private fun paint(root: View, texts: List<TextView>, background: HomeBackgroundDrawable?, mode: String) {
        if (texts.isEmpty()) return
        val light = if (background == null) null else {
            if (root.width > 0 && root.height > 0) background.setBounds(0, 0, root.width, root.height)
            areaOf(root, texts)?.let { background.lightAt(it) }
        }
        val ink = if (background == null) Ink.THEME else choose(mode, light)
        for (t in texts) wear(t, ink)
        val said = "$ink ($mode${light?.let { ", light=" + "%.2f".format(java.util.Locale.ROOT, it) } ?: ""})"
        if (background != null && light != null && texts[0].getTag(R.id.ql_tag_ink_said) != said) {
            texts[0].setTag(R.id.ql_tag_ink_said, said)
            AppLog.i("HomeLook: lettering on the background: $said")
        }
    }

    /** Where [texts] are over the background, which does not move when the home scrolls. */
    private fun areaOf(root: View, texts: List<TextView>): Rect? {
        val origin = IntArray(2).also { root.getLocationInWindow(it) }
        var area: Rect? = null
        for (t in texts) {
            if (!t.isShown || t.width == 0 || t.height == 0) continue
            val at = IntArray(2).also { t.getLocationInWindow(it) }
            val r = Rect(at[0] - origin[0], at[1] - origin[1], at[0] - origin[0] + t.width, at[1] - origin[1] + t.height)
            area = area?.apply { union(r) } ?: r
        }
        return area
    }

    private fun wear(t: TextView, ink: Ink) {
        val worn = t.getTag(R.id.ql_tag_ink) as? Worn
        // The home sets its own colours on every refresh: those are the ones to give back.
        val colors = if (worn != null && t.textColors === worn.painted) worn.colors else t.textColors
        val badge = t.id == R.id.home_version_badge
        val pillBefore = if (worn?.pill != null && t.background === worn.pill) worn.background else t.background
        if (ink == Ink.THEME) {
            if (worn == null) return
            if (t.textColors === worn.painted) t.setTextColor(worn.colors)
            if (worn.pill != null && t.background === worn.pill) t.background = worn.background
            t.setShadowLayer(0f, 0f, 0f, 0)
            if (t.text is Spanned) t.text = t.text.toString()
            t.setTag(R.id.ql_tag_ink, null)
            return
        }
        val color = if (ink == Ink.WHITE) INK_WHITE else INK_BLACK
        val dot = t.id == R.id.hw_dot_bt || t.id == R.id.hw_dot_wifi || t.id == R.id.hw_dot_usb
        val on = !dot || !isFaint(t, colors.defaultColor)
        val painted = ColorStateList.valueOf(if (on) color else withAlpha(color, 0xB0))
        if (t.textColors !== painted) t.setTextColor(painted)
        if (dot) dotColor(t, if (!on) null else if (ink == Ink.WHITE) 0xFF7CF5C8.toInt() else 0xFF006942.toInt())
        val density = t.resources.displayMetrics.density
        // A picture is rarely even: a soft edge of the opposite colour keeps the letters apart from it.
        t.setShadowLayer(3f * density, 0f, 0f, if (ink == Ink.WHITE) 0xA0000000.toInt() else 0xA0FFFFFF.toInt())
        var pill: Drawable? = null
        if (badge) {
            pill = GradientDrawable().apply {
                cornerRadius = 24f * density
                setColor(withAlpha(if (ink == Ink.WHITE) INK_BLACK else INK_WHITE, 0x40))
                setStroke((1.5f * density).roundToInt(), withAlpha(color, 0x90))
            }
            t.background = pill
        }
        t.setTag(R.id.ql_tag_ink, Worn(colors, painted, pillBefore, pill))
    }

    /** The mark before BT, Wi-Fi or USB: green when it is ready, as the text when it is not. */
    private fun dotColor(t: TextView, color: Int?) {
        val s = t.text?.toString().orEmpty()
        if (!s.startsWith("●")) return
        val now = (t.text as? Spanned)?.getSpans(0, 1, ForegroundColorSpan::class.java)?.firstOrNull()?.foregroundColor
        if (now == color) return
        t.text = if (color == null) s else SpannableString(s).apply { setSpan(ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Whether the home painted it as "not ready" (its faint colour, or the grey of it with the sober theme). */
    private fun isFaint(t: TextView, color: Int): Boolean {
        val faint = intArrayOf(TEXT_FAINT, ContextCompat.getColor(t.context, R.color.hql_text_faint))
        return faint.any { color == it || color == LookApplier.grey(it) }
    }

    /** As HomeFragment paints them. */
    private const val TEXT_FAINT = 0xFF70859B.toInt()

    private fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    /** Mean relative luminance of [pixels]. */
    fun light(pixels: IntArray): Float = if (pixels.isEmpty()) 0f else (pixels.sumOf { luminance(it).toDouble() } / pixels.size).toFloat()
}
