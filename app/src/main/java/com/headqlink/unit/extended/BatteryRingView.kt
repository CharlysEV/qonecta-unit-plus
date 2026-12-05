package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Anillo de batería de 270° estilo Qonecta+ (`CarStatusTab`): dimensionado dinámicamente al área
 * completa de la tarjeta (sin tope artificial en pantallas 2.5K como el Leapmotor C10), con halo
 * sutil en el arco activo, porcentaje principal grande y autonomía/frescura nítidas.
 * Cero asignaciones en `onDraw()`.
 */
class BatteryRingView(context: Context) : View(context) {

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = PanelFormat.SURFACE_TOP
    }
    private val arcGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val big = textPaint(LIGHT, PanelFormat.TEXT)
    private val bigUnit = textPaint(MEDIUM, PanelFormat.DIM)
    private val km = textPaint(MEDIUM, PanelFormat.TEXT)
    private val kmUnit = textPaint(MEDIUM, PanelFormat.DIM)
    private val label = textPaint(MEDIUM, PanelFormat.DIM).apply { textAlign = Paint.Align.CENTER }
    private val age = textPaint(MEDIUM, PanelFormat.ACCENT).apply { textAlign = Paint.Align.CENTER }
    private val oval = RectF()

    private var fraction = 0f
    private var pctText = PanelFormat.NONE
    private var kmText = PanelFormat.NONE
    private var rangeLabel = ""
    private var ageText = ""

    var scale = 1f
        set(value) {
            if (value > 0f && value != field) {
                field = value
                invalidate()
            }
        }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun setData(soc: Double, rangeKm: Double, rangeLabel: String, ageText: String, ageColor: Int) {
        val f = PanelFormat.ringFraction(soc)
        val col = PanelFormat.levelColor(soc)
        val p = PanelFormat.number(soc)
        val k = PanelFormat.number(rangeKm)
        if (f == fraction && col == arc.color && p == pctText && k == kmText &&
            rangeLabel == this.rangeLabel && ageText == this.ageText && ageColor == age.color
        ) {
            return
        }
        fraction = f
        arc.color = col
        arcGlow.color = (col and 0x00FFFFFF) or 0x2A000000
        pctText = p
        kmText = k
        this.rangeLabel = rangeLabel
        this.ageText = ageText
        age.color = ageColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val dim = min(w, h)
        val stroke = (dim * 0.072f).coerceIn(18f, 44f)
        val belowReserve = dim * 0.14f
        val rad = min(w * 0.42f, (h - stroke - belowReserve) * 0.47f)
        if (rad <= stroke) return

        val blockH = stroke + 2f * rad + belowReserve * 0.85f
        val top = max(0f, (h - blockH) / 2f)
        val cx = w / 2f
        val cy = top + stroke * 0.6f + rad
        oval.set(cx - rad, cy - rad, cx + rad, cy + rad)

        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arcGlow.strokeWidth = stroke * 1.55f
        canvas.drawArc(oval, START, SWEEP, false, track)
        if (fraction > 0.002f) {
            canvas.drawArc(oval, START, SWEEP * fraction, false, arcGlow)
            canvas.drawArc(oval, START, SWEEP * fraction, false, arc)
        }

        drawNumber(canvas, pctText, "%", cx, cy + rad * 0.16f, rad * 0.68f, big, bigUnit)
        drawNumber(canvas, kmText, "km", cx, cy + rad * 0.56f, rad * 0.27f, km, kmUnit)

        label.textSize = (rad * 0.145f).coerceAtLeast(18f)
        canvas.drawText(rangeLabel, cx, cy + rad * 0.90f, label)

        age.textSize = (rad * 0.16f).coerceAtLeast(20f)
        canvas.drawText(ageText, cx, cy + rad * 1.13f, age)
    }

    private fun drawNumber(
        canvas: Canvas,
        value: String,
        unit: String,
        x: Float,
        y: Float,
        sizePx: Float,
        vp: Paint,
        up: Paint,
    ) {
        vp.textSize = sizePx
        up.textSize = (sizePx * 0.36f).coerceAtLeast(18f)
        val vw = vp.measureText(value)
        val gap = sizePx * 0.10f
        val uw = up.measureText(unit)
        val x0 = x - (vw + gap + uw) / 2f
        canvas.drawText(value, x0, y, vp)
        canvas.drawText(unit, x0 + vw + gap, y, up)
    }

    companion object {
        const val START = 135f
        const val SWEEP = 270f

        val LIGHT: Typeface = com.headqlink.unit.look.QFonts.create("sans-serif-light", Typeface.NORMAL)
        val MEDIUM: Typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)

        private fun textPaint(tf: Typeface, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf
            this.color = color
            textAlign = Paint.Align.LEFT
        }
    }
}
