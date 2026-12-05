package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View

/**
 * Rainbow bar to pick a free hue (accent or panel colour). The marker follows the finger and
 * [onPicked] fires when the finger is lifted, so the panels rebuild only once.
 */
class HueBarView(
    context: Context,
    initialHue: Float,
    private val saturation: Float = 0.85f,
    private val value: Float = 0.95f,
    private val onPicked: (Float) -> Unit,
) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var hue = initialHue
    private var shader: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val colors = IntArray(13) { i -> Color.HSVToColor(floatArrayOf(i * 30f % 360f, saturation, value)) }
        shader = LinearGradient(0f, 0f, w.toFloat(), 0f, colors, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = h * 0.18f
        rect.set(0f, pad, w, h - pad)
        paint.style = Paint.Style.FILL
        paint.shader = shader
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, paint)
        paint.shader = null
        if (hue >= 0f) {
            val x = (hue / 360f) * w
            paint.color = Color.HSVToColor(floatArrayOf(hue, saturation, value))
            canvas.drawCircle(x, h / 2f, h * 0.42f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = h * 0.08f
            paint.color = Color.WHITE
            canvas.drawCircle(x, h / 2f, h * 0.42f, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat().coerceAtLeast(1f)
        hue = ((event.x / w).coerceIn(0f, 0.999f)) * 360f
        invalidate()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onPicked(hue)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}
