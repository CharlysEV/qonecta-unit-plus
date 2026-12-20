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
    private val big = textPaint(Typeface.MONOSPACE, PanelFormat.TEXT)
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

    private val finish = DialFinish()
    private val motion = InstrumentMotion(this)
    private var entering = true

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            entering = true
            motion.finish()
        }
    }

    fun setData(parked: Boolean, soc: Double, rangeKm: Double, rangeLabel: String, ageText: String, ageColor: Int) {
        val f = PanelFormat.ringFraction(soc)
        val col = PanelFormat.levelColor(soc)
        val p = PanelFormat.number(soc)
        val k = PanelFormat.number(rangeKm)
        val enabled = motionEnabled()
        val before = motion.position
        motion.move(f, entering, parked, enabled)
        entering = !isShown
        if (before == motion.position && f == fraction && col == arc.color && p == pctText && k == kmText &&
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
        age.textSize = (dim * .056f).coerceIn(20f, 35f)
        age.fit(ageText, w * .95f)
        val outer = min(w * .47f, (h - age.textSize * 1.95f) * .49f)
        val rad = outer - stroke * .83f
        if (rad <= stroke) return
        val cx = w / 2f
        val cy = h - age.textSize * 1.95f - outer
        finish.base(canvas, cx, cy, outer)
        oval.set(cx - rad, cy - rad, cx + rad, cy + rad)

        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arcGlow.strokeWidth = stroke * 1.55f
        canvas.drawArc(oval, START, SWEEP, false, track)
        if (motion.position > 0.002f) {
            canvas.drawArc(oval, START, SWEEP * motion.position, false, arcGlow)
            canvas.drawArc(oval, START, SWEEP * motion.position, false, arc)
        }

        finish.reflect(canvas, cx, cy)
        drawNumber(canvas, pctText, "%", cx, cy + rad * 0.16f, rad * 0.57f, big, bigUnit)
        drawNumber(canvas, kmText, "km", cx, cy + rad * 0.56f, rad * 0.27f, km, kmUnit)

        label.textSize = (rad * 0.145f).coerceAtLeast(18f)
        label.fit(rangeLabel, rad * 1.23f)
        canvas.drawText(rangeLabel, cx, cy + rad * 0.90f, label)

        canvas.drawText(ageText, cx, h - age.textSize * .32f, age)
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
        vp.fit(value, sizePx * 2.25f)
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
