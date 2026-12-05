package com.headqlink.unit.extended.plus

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.headqlink.unit.extended.PanelFormat
import com.headqlink.unit.extended.PanelScale
import java.util.Locale
import kotlin.math.max

/**
 * Gráfica de barras 24 horas del precio de la luz **PVPC España** (€/kWh):
 * - Verde esmeralda para horas valle/baratas, ámbar para llano, coral para punta.
 * - Marca destacada en la hora actual y franja luminosa sobre la ventana más barata para cargar el C10.
 */
class PvpcChartView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private var prices: List<PvpcEngine.HourPrice> = emptyList()
    private var currentHour: Int = 12
    private var cheapStartHour: Int = -1
    private var cheapDurationHours: Int = 0

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * sf
        color = 0xFFFFFFFF.toInt()
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x2000E5C7
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PanelFormat.FAINT
        textSize = 11.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    fun setData(
        list: List<PvpcEngine.HourPrice>,
        nowHour: Int,
        bestStart: Int,
        bestHours: Int,
    ) {
        prices = list
        currentHour = nowHour
        cheapStartHour = bestStart
        cheapDurationHours = bestHours
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || prices.isEmpty()) return

        val padL = 8f * sf
        val padR = 8f * sf
        val padT = 18f * sf
        val padB = 22f * sf
        val cw = max(1f, w - padL - padR)
        val ch = max(1f, h - padT - padB)

        val n = prices.size
        val slotW = cw / n
        val barW = slotW * 0.68f
        val minP = prices.minOf { it.eurPerKwh }
        val maxP = max(minP + 0.05, prices.maxOf { it.eurPerKwh })
        val lowTh = minP + (maxP - minP) * 0.35
        val highTh = minP + (maxP - minP) * 0.72

        // Franja de fondo para la ventana óptima de carga
        if (cheapStartHour >= 0 && cheapDurationHours > 0) {
            val startIdx = prices.indexOfFirst { it.hour == cheapStartHour }
            if (startIdx >= 0) {
                val bx1 = padL + startIdx * slotW
                val bx2 = padL + (startIdx + cheapDurationHours).coerceAtMost(n) * slotW
                rect.set(bx1, padT - 6f * sf, bx2, padT + ch)
                canvas.drawRoundRect(rect, 8f * sf, 8f * sf, bandPaint)
            }
        }

        for (i in prices.indices) {
            val p = prices[i]
            val frac = (p.eurPerKwh / maxP).toFloat().coerceIn(0.08f, 1f)
            val bh = ch * frac
            val cx = padL + (i + 0.5f) * slotW
            val left = cx - barW * 0.5f
            val top = padT + ch - bh

            barPaint.color = when {
                p.eurPerKwh <= lowTh -> PanelFormat.TAB_ACTIVE_BG
                p.eurPerKwh >= highTh -> PanelFormat.RED
                else -> PanelFormat.AMBER
            }
            rect.set(left, top, left + barW, padT + ch)
            canvas.drawRoundRect(rect, 5f * sf, 5f * sf, barPaint)

            if (p.hour == currentHour) {
                strokePaint.color = PanelFormat.TEXT
                canvas.drawRoundRect(rect, 5f * sf, 5f * sf, strokePaint)
                labelPaint.color = PanelFormat.TEXT
                canvas.drawText(String.format(Locale.getDefault(), "%.2f€", p.eurPerKwh), cx, top - 5f * sf, labelPaint)
            }

            if (p.hour % 3 == 0 || p.hour == currentHour) {
                labelPaint.color = if (p.hour == currentHour) PanelFormat.TEXT else PanelFormat.FAINT
                canvas.drawText(String.format(Locale.ROOT, "%02d", p.hour), cx, h - 4f * sf, labelPaint)
            }
        }
    }
}
