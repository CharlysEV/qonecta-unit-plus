package com.headqlink.unit.look

import android.content.Context
import android.text.TextPaint
import android.util.AttributeSet
import android.util.TypedValue
import com.google.android.material.textview.MaterialTextView
import kotlin.math.abs

/**
 * The cover's big title. In some languages, or with a long phone name ("Conectado a S25 Ultra de
 * Carlos"), it does not fit on its line: it is then drawn smaller, just enough to fit, down to
 * [TitleFit.MIN] of its size.
 *
 * It decides that while it is measured, from the width it is given, so a layout pass always ends
 * with the final size. (It used to be shrunk after the layout, a frame late, while the theme and
 * the resizing of the cover wrote their own size back: the three took turns and the screen shook.)
 *
 * For everyone else its size is the one that was asked for: [getTextSize] answers that, not the
 * shrunk one, so the theme and [HomeZoom] never mistake the shrinking for a change of someone's.
 */
class FitTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle,
) : MaterialTextView(context, attrs, defStyleAttr) {

    /** The size asked for, in pixels; 0 until someone asks (the one of the layout file holds then). */
    private var asked = 0f
    private var fitting = false
    private val probe = TextPaint()

    override fun getTextSize(): Float = if (asked > 0f) asked else super.getTextSize()

    override fun setTextSize(unit: Int, size: Float) {
        asked = TypedValue.applyDimension(unit, size, resources.displayMetrics)
        super.setTextSize(unit, size)
    }

    // The size set while measuring is part of that same measure: it must not ask for another one.
    override fun requestLayout() {
        if (!fitting) super.requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (asked <= 0f) asked = super.getTextSize()
        val room = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) 0
        else MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        probe.set(paint)
        probe.textSize = asked
        val want = TitleFit.size(asked, probe.measureText(text?.toString().orEmpty()), room.toFloat())
        if (abs(paint.textSize - want) > 0.5f) {
            fitting = true
            try { super.setTextSize(TypedValue.COMPLEX_UNIT_PX, want) } finally { fitting = false }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** The arithmetic of [FitTextView], apart from any view so it can be tested. */
internal object TitleFit {

    /** Below this the title would look like small print: it is left there and cut or wrapped. */
    const val MIN = 0.62f

    /** The size for a text [width] wide at its [asked] size, in a line with [room] for it. */
    fun size(asked: Float, width: Float, room: Float): Float = when {
        room <= 0f || width <= room -> asked
        else -> maxOf(asked * MIN, asked * room / width * 0.98f)
    }
}
