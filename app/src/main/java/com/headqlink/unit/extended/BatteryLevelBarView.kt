package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.roundToInt

/**
 * Indicador gráfico horizontal tipo **"pila" de batería** para tarjetas compactas y Pantalla Dividida 50/50.
 *
 * Muestra:
 * - Cuerpo horizontal redondeado con borne positivo derecho y barra interior proporcional al SoC (0..100%).
 * - Porcentaje centrado de alto contraste dentro de la pila (`49%`).
 * - Leyenda inferior separada (`40,5 kWh · al llegar`) sin riesgo de solapamiento.
 */
class BatteryLevelBarView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private var socPct: Double = 0.0
    private var caption: String = ""
    private var accentColor: Int = PanelFormat.ACCENT

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (2f * sf).coerceAtLeast(2f)
    }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x26FFFFFF
    }
    private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val pctFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        setShadowLayer(2f * sf, 0f, 1f * sf, 0x80000000.toInt())
    }
    private val capTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val bodyRect = RectF()
    private val innerRect = RectF()
    private val fillRect = RectF()
    private val glossRect = RectF()
    private val capRect = RectF()

    fun setData(
        soc: Double,
        caption: String,
        accentColor: Int = PanelFormat.levelColor(soc),
    ) {
        val clamped = soc.coerceIn(0.0, 100.0)
        if (this.socPct == clamped && this.caption == caption && this.accentColor == accentColor) return
        this.socPct = clamped
        this.caption = caption
        this.accentColor = accentColor
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredW = (148f * sf).roundToInt()
        val desiredH = (82f * sf).roundToInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 10f || h <= 10f) return

        val padX = 4f * sf
        val padY = 4f * sf
        val nubW = (6.5f * sf).coerceIn(4f, 10f)
        val nubGap = 2.5f * sf

        val hasCaption = caption.isNotBlank()
        val captionFontSize = (11.5f * sf).coerceInSafe(10f, h * 0.19f)
        capTextPaint.textSize = captionFontSize
        capTextPaint.color = PanelFormat.DIM
        val capFm = capTextPaint.fontMetrics
        val captionReserve = if (hasCaption) (capFm.descent - capFm.ascent) + 6f * sf else 0f

        val maxBarH = (50f * sf).coerceAtLeast(30f * sf)
        val availBarH = (h - padY * 2f - captionReserve).coerceAtLeast(24f * sf)
        val barH = minOf(maxBarH, availBarH)
        val totalContentH = barH + captionReserve
        val startY = ((h - totalContentH) * 0.5f).coerceAtLeast(padY)

        val bodyLeft = padX
        val bodyRight = (w - padX - nubW - nubGap).coerceAtLeast(bodyLeft + 36f * sf)
        bodyRect.set(bodyLeft, startY, bodyRight, startY + barH)

        val bodyRadius = (10f * sf).coerceAtMost(barH * 0.34f)
        trackPaint.color = PanelFormat.SURFACE_HI
        borderPaint.color = PanelFormat.OUTLINE
        canvas.drawRoundRect(bodyRect, bodyRadius, bodyRadius, trackPaint)
        canvas.drawRoundRect(bodyRect, bodyRadius, bodyRadius, borderPaint)

        // Borne positivo a la derecha de la pila
        val nubH = (barH * 0.42f).coerceAtLeast(10f * sf)
        val nubTop = startY + (barH - nubH) * 0.5f
        capRect.set(bodyRight + nubGap, nubTop, bodyRight + nubGap + nubW, nubTop + nubH)
        capPaint.color = PanelFormat.EDGE
        canvas.drawRoundRect(capRect, 3f * sf, 3f * sf, capPaint)

        // Barra de relleno interior
        val inset = 3.5f * sf
        innerRect.set(
            bodyRect.left + inset,
            bodyRect.top + inset,
            bodyRect.right - inset,
            bodyRect.bottom - inset,
        )
        val fraction = fillFraction(socPct)
        val fillW = innerRect.width() * fraction
        val innerRadius = (bodyRadius - inset * 0.7f).coerceAtLeast(4f * sf)

        if (fillW > 1f) {
            fillRect.set(innerRect.left, innerRect.top, innerRect.left + fillW, innerRect.bottom)
            fillPaint.color = accentColor
            canvas.save()
            canvas.clipRect(innerRect.left, innerRect.top, innerRect.left + fillW, innerRect.bottom)
            canvas.drawRoundRect(innerRect, innerRadius, innerRadius, fillPaint)
            glossRect.set(innerRect.left, innerRect.top, innerRect.right, innerRect.top + innerRect.height() * 0.34f)
            canvas.drawRoundRect(glossRect, innerRadius, innerRadius, glossPaint)
            canvas.restore()
        }

        // Porcentaje centrado dentro de la pila (doble recorte para contraste óptimo día/noche)
        val pctLabel = "${socPct.roundToInt()}%"
        val pctSize = (barH * 0.44f).coerceIn(13f * sf, 22f * sf)
        pctPaint.textSize = pctSize
        pctPaint.color = PanelFormat.TEXT
        pctFillPaint.textSize = pctSize

        val fm = pctPaint.fontMetrics
        val textCenterX = bodyRect.centerX()
        val textBaselineY = bodyRect.centerY() - (fm.ascent + fm.descent) * 0.5f
        val fillBoundaryX = innerRect.left + fillW

        if (fillW > 1f) {
            canvas.save()
            canvas.clipRect(bodyRect.left, bodyRect.top, fillBoundaryX, bodyRect.bottom)
            canvas.drawText(pctLabel, textCenterX, textBaselineY, pctFillPaint)
            canvas.restore()
        }
        if (fillBoundaryX < bodyRect.right) {
            canvas.save()
            canvas.clipRect(fillBoundaryX, bodyRect.top, bodyRect.right, bodyRect.bottom)
            canvas.drawText(pctLabel, textCenterX, textBaselineY, pctPaint)
            canvas.restore()
        }

        // Leyenda debajo de la pila (completamente separada del gráfico)
        if (hasCaption) {
            val ellipsized = TextUtils.ellipsize(caption, capTextPaint, (w - padX * 2f).coerceAtLeast(24f), TextUtils.TruncateAt.END).toString()
            val capBaselineY = bodyRect.bottom + 5f * sf - capFm.ascent
            canvas.drawText(ellipsized, w * 0.5f, capBaselineY.coerceAtMost(h - 2f), capTextPaint)
        }
    }

    companion object {
        @JvmStatic
        fun fillFraction(socPct: Double): Float = (socPct.coerceIn(0.0, 100.0) / 100.0).toFloat()
    }
}
