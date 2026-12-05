package com.headqlink.unit.extended.plus

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.max

/**
 * A row of chips or colour dots that continues on the next line when the next one does not fit,
 * so nothing is cut off at the right edge when the car uses a large text or panel size.
 * Children are laid out in order, [hGap] apart, with [vGap] between lines; child margins are ignored.
 */
class WrapRowLayout(context: Context, private val hGap: Int, private val vGap: Int) : ViewGroup(context) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val limit = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val childWidthSpec = if (mode == MeasureSpec.UNSPECIFIED) MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        else MeasureSpec.makeMeasureSpec(limit.coerceAtLeast(0), MeasureSpec.AT_MOST)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        var lineWidth = 0
        var lineHeight = 0
        var widest = 0
        var height = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val lp = child.layoutParams
            child.measure(
                if (lp != null && lp.width >= 0) MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY) else childWidthSpec,
                if (lp != null && lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY) else childHeightSpec,
            )
            val w = child.measuredWidth
            if (lineWidth > 0 && lineWidth + hGap + w > limit) {
                widest = max(widest, lineWidth)
                height += lineHeight + vGap
                lineWidth = 0
                lineHeight = 0
            }
            lineWidth += (if (lineWidth > 0) hGap else 0) + w
            lineHeight = max(lineHeight, child.measuredHeight)
        }
        widest = max(widest, lineWidth)
        height += lineHeight
        setMeasuredDimension(
            resolveSize(widest + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val limit = r - l - paddingLeft - paddingRight
        val line = ArrayList<View>()
        var lineWidth = 0
        var lineHeight = 0
        var y = paddingTop

        // Places one finished line, each child centred vertically in it.
        fun flush() {
            var x = paddingLeft
            for (child in line) {
                val top = y + (lineHeight - child.measuredHeight) / 2
                child.layout(x, top, x + child.measuredWidth, top + child.measuredHeight)
                x += child.measuredWidth + hGap
            }
            y += lineHeight + vGap
            line.clear()
            lineWidth = 0
            lineHeight = 0
        }

        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            val w = child.measuredWidth
            if (line.isNotEmpty() && lineWidth + hGap + w > limit) flush()
            lineWidth += (if (line.isNotEmpty()) hGap else 0) + w
            lineHeight = max(lineHeight, child.measuredHeight)
            line.add(child)
        }
        if (line.isNotEmpty()) flush()
    }
}
