package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max

/**
 * Gráfica de barras de los últimos 14 días (pestaña «Viajes»):
 * primeros 7 días en pizarra y últimos 7 días en turquesa `#00E5C7`, con rejilla sutil y
 * etiquetas grandes legibles en pantallas 2.5K como el Leapmotor C10. Cero asignaciones en `onDraw()`.
 */
class TripsDaysChartView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)

    private val prevBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFF3E556D.toInt()
    }
    private val currBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = PanelFormat.ACCENT
    }
    private val todayBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = PanelFormat.TAB_ACTIVE_BG
    }
    private val emptyBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = PanelFormat.SURFACE_TOP
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.2f * sf).coerceAtLeast(1.5f)
        color = 0x22EAF2F7
    }
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.6f * sf).coerceAtLeast(2f)
        color = PanelFormat.OUTLINE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        color = PanelFormat.DIM
        textAlign = Paint.Align.CENTER
    }
    private val reveal = InstrumentMotion(this)
    private var pendingEntry = true

    internal fun updateEntry(parked: Boolean) {
        val allowed = CockpitPolicy.effects(parked, motionEnabled(), isShown)
        if (pendingEntry || !allowed) {
            val old = reveal.position
            reveal.move(1f, pendingEntry, parked, allowed)
            pendingEntry = !isShown
            if (old != reveal.position) invalidate()
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) {
            pendingEntry = true
            reveal.finish()
        }
    }
    private var maxLabel = "10 km"
    private val cap = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55ffffff }
    private val barRect = RectF()
    private var daily = FloatArray(14)

    fun setDailyKm(values: FloatArray) {
        if (values.size == daily.size && values.indices.all { daily[it] == values[it] }) return
        daily = values.copyOf()
        maxLabel = "${maxOf(10f, daily.maxOrNull() ?: 0f).toInt()} km"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val n = daily.size.coerceAtLeast(1)
        val lblSize = (h * 0.11f).coerceInSafe(12f * sf, 26f)
        labelPaint.textSize = lblSize

        val padH = 6f * sf
        val padT = lblSize + 8f * sf
        val padB = lblSize + 10f * sf
        val gw = (w - padH * 2f).coerceAtLeast(10f)
        val gh = (h - padT - padB).coerceAtLeast(10f)
        val baseY = padT + gh

        var maxKm = 10f
        for (v in daily) if (v > maxKm) maxKm = v

        canvas.drawLine(padH, padT, padH + gw, padT, gridPaint)
        canvas.drawLine(padH, padT + gh * 0.5f, padH + gw, padT + gh * 0.5f, gridPaint)
        canvas.drawLine(padH, baseY, padH + gw, baseY, basePaint)

        val slotW = gw / n
        val barW = (slotW * 0.62f).coerceAtLeast(8f)
        val cr = barW * 0.35f

        for (i in 0 until n) {
            val cx = padH + (i + 0.5f) * slotW
            val v = daily[i].coerceAtLeast(0f)
            val bh = if (v > 0.1f) max(8f * sf, (v / maxKm) * (gh - 4f)) else 5f * sf
            barRect.set(cx - barW * 0.5f, baseY - bh * reveal.position, cx + barW * 0.5f, baseY)
            val p = when {
                v <= 0.1f -> emptyBarPaint
                i == n - 1 -> todayBarPaint
                i >= n - 7 -> currBarPaint
                else -> prevBarPaint
            }
            canvas.drawRoundRect(barRect, cr, cr, p)
            if (barRect.height() > 4f * sf && v > .1f) {
                barRect.bottom = barRect.top + 2.5f * sf
                canvas.drawRoundRect(barRect, cr, cr, cap)
            }
        }

        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("-14d", padH, h - 4f, labelPaint)
        labelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText("-7d", padH + gw * 0.5f, h - 4f, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(maxLabel, padH + gw, lblSize, labelPaint)
    }
}
