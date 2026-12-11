package com.headqlink.unit.look

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.andrerinas.openheadunit.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Makes parts of the home screen bigger or smaller: their text, their fixed sizes, their margins
 * and padding, all by the same factor, so a block grows as a whole.
 *
 * The home code and the theme keep writing sizes of their own on every refresh. So each view
 * remembers what it had and what was written over it: a value that is no longer the one written
 * here was set by someone else, and becomes the new starting point.
 */
internal object HomeZoom {

    private class Kept(val base: IntArray, val applied: IntArray, var textBase: Float, var textApplied: Float)

    /** [factors]: the size of each resized view; what is inside one takes it too. */
    fun apply(root: View, factors: Map<View, Float>) = walk(root, 1f, factors)

    private fun walk(v: View, inherited: Float, factors: Map<View, Float>) {
        val f = inherited * (factors[v] ?: 1f)
        scale(v, f)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f, factors)
    }

    /** A fixed size or a distance at [f]; "as big as its content" and "as big as its parent" stay as they are. */
    fun scaled(base: Int, f: Float, size: Boolean): Int = when {
        size && base <= 0 -> base
        base == 0 -> 0
        else -> (base * f).roundToInt().let { if (size) it.coerceAtLeast(1) else it }
    }

    private fun read(v: View): IntArray {
        val lp = v.layoutParams
        val m = lp as? ViewGroup.MarginLayoutParams
        return intArrayOf(
            lp?.width ?: 0, lp?.height ?: 0,
            m?.leftMargin ?: 0, m?.topMargin ?: 0, m?.rightMargin ?: 0, m?.bottomMargin ?: 0,
            v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom,
        )
    }

    private fun scale(v: View, f: Float) {
        var kept = v.getTag(R.id.ql_tag_zoom) as? Kept
        if (kept == null && f == 1f) return
        val now = read(v)
        val text = (v as? TextView)?.textSize ?: 0f
        if (kept == null) {
            kept = Kept(now.copyOf(), now.copyOf(), text, text)
            v.setTag(R.id.ql_tag_zoom, kept)
        } else {
            for (i in now.indices) if (now[i] != kept.applied[i]) kept.base[i] = now[i]
            if (abs(text - kept.textApplied) > 0.5f) kept.textBase = text
        }
        val want = IntArray(now.size) { scaled(kept.base[it], f, size = it < 2) }
        val lp = v.layoutParams
        if (lp != null && (want[0] != now[0] || want[1] != now[1] || (2..5).any { want[it] != now[it] })) {
            lp.width = want[0]
            lp.height = want[1]
            (lp as? ViewGroup.MarginLayoutParams)?.setMargins(want[2], want[3], want[4], want[5])
            v.layoutParams = lp
        }
        if ((6..9).any { want[it] != now[it] }) v.setPadding(want[6], want[7], want[8], want[9])
        want.copyInto(kept.applied)
        if (v is TextView) {
            val px = kept.textBase * f
            if (abs(px - text) > 0.5f) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
            kept.textApplied = v.textSize
        }
        if (f == 1f) v.setTag(R.id.ql_tag_zoom, null)
    }
}
