package com.headqlink.unit.extended

import android.content.Context
import com.andrerinas.openheadunit.R
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gráfica de **Curva de Carga (kW vs % SoC)** para **Qonecta Unit+ › Coche › Cargas**:
 * - Adapta automáticamente la curva de referencia CC y la escala Y a la variante del C10:
 *   **ProMax / ProMax AWD 800V 81,9 kWh (pico 180 kW, escala 200 kW)**,
 *   **Pro 400V 69,9 kWh (pico 84 kW, escala 100 kW)** o **EV Híbrido REEV 28,4 kWh (pico 64 kW, escala 80 kW)**.
 * - Dibuja la curva real de la sesión en curso o seleccionada (trazo luminoso + relleno degradado).
 */
class ChargeCurveChartView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private var sessionCurve: List<ChargeLogEngine.CurvePoint> = emptyList()
    private var showRefDcCurve: Boolean = true
    private var profile: ChargeLogEngine.VehicleChargeProfile = ChargeLogEngine.PROFILE_C10_PROMAX

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = (1f * sf).coerceAtLeast(1f)
    }
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * sf
        pathEffect = DashPathEffect(floatArrayOf(9f * sf, 6f * sf), 0f)
    }
    private val refFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 3.6f * sf
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val path = Path()
    private val fillPath = Path()
    private val pillRect = RectF()

    fun setCurve(
        points: List<ChargeLogEngine.CurvePoint>,
        isDc: Boolean,
        vehicleProfile: ChargeLogEngine.VehicleChargeProfile = profile,
    ) {
        sessionCurve = points.sortedBy { it.socPct }
        showRefDcCurve = isDc || points.isEmpty()
        profile = vehicleProfile
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        gridPaint.color = if (PanelFormat.isNight) 0x22FFFFFF else 0x22000000
        refPaint.color = PanelFormat.ACCENT
        linePaint.color = PanelFormat.ACCENT
        dotPaint.color = PanelFormat.TAB_ACTIVE_BG
        labelPaint.color = PanelFormat.FAINT

        val padL = 70f * sf
        val padR = 16f * sf
        val padT = 22f * sf
        val padB = 26f * sf
        val cw = max(1f, w - padL - padR)
        val ch = max(1f, h - padT - padB)

        val maxKw = if (showRefDcCurve) {
            max(profile.yAxisMaxKw, (sessionCurve.maxOfOrNull { it.powerKw } ?: 0.0) * 1.15)
        } else {
            max(11.0, (sessionCurve.maxOfOrNull { it.powerKw } ?: 7.4) * 1.35)
        }

        fun xForSoc(soc: Int): Float = padL + (soc.coerceIn(0, 100) / 100f) * cw
        fun yForKw(kw: Double): Float = padT + ch - ((kw / maxKw).toFloat().coerceIn(0f, 1f) * ch)

        // Rejilla limpia en 4 escalones (p.ej. 0 / 50 / 100 / 150 / 200 kW para C10 800V)
        val steps = 4
        labelPaint.textAlign = Paint.Align.RIGHT
        for (i in 0..steps) {
            val frac = i / steps.toFloat()
            val y = padT + ch * (1f - frac)
            canvas.drawLine(padL, y, padL + cw, y, gridPaint)
            val kwVal = (maxKw * frac).roundToInt()
            canvas.drawText("$kwVal kW", padL - 8f * sf, y + 4f * sf, labelPaint)
        }

        // Etiquetas eje X (% SoC)
        labelPaint.textAlign = Paint.Align.CENTER
        for (soc in listOf(0, 20, 40, 60, 80, 100)) {
            canvas.drawText("$soc%", xForSoc(soc), h - 5f * sf, labelPaint)
        }

        // Curva de referencia CC de la variante real del C10
        if (showRefDcCurve && profile.refCurve.size >= 2) {
            path.rewind()
            fillPath.rewind()
            profile.refCurve.forEachIndexed { idx, pt ->
                val x = xForSoc(pt.socPct)
                val y = yForKw(pt.powerKw)
                if (idx == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, padT + ch)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(xForSoc(profile.refCurve.last().socPct), padT + ch)
            fillPath.close()
            refFillPaint.shader = LinearGradient(
                0f, padT, 0f, padT + ch,
                if (sessionCurve.isEmpty()) 0x2600E5C7 else 0x1000E5C7,
                0x0200E5C7,
                Shader.TileMode.CLAMP,
            )
            canvas.drawPath(fillPath, refFillPaint)
            refPaint.alpha = if (sessionCurve.isEmpty()) 210 else 130
            canvas.drawPath(path, refPaint)

            // Píldora discreta con el pico de la variante sobre la meseta de carga
            val apex = profile.refCurve.maxByOrNull { it.powerKw }
            if (apex != null) {
                val ax = xForSoc(apex.socPct)
                val ay = yForKw(apex.powerKw)
                val txt = context.getString(R.string.qw_peak_ref, profile.peakKw.roundToInt(), profile.voltageV, profile.charge30to80Min)
                val tw = peakPaint.measureText(txt) + 18f * sf
                val th = 22f * sf
                val cx = if (cw < tw + 8f) padL + cw * 0.5f else ax.coerceIn(padL + tw * 0.5f + 4f, padL + cw - tw * 0.5f - 4f)
                val py = (ay - th - 6f * sf).coerceAtLeast(2f * sf)
                pillRect.set(cx - tw * 0.5f, py, cx + tw * 0.5f, py + th)
                pillPaint.color = 0xDD11202B.toInt()
                canvas.drawRoundRect(pillRect, th * 0.45f, th * 0.45f, pillPaint)
                peakPaint.color = PanelFormat.ACCENT
                canvas.drawText(txt, cx, py + th * 0.72f, peakPaint)
            }
        }

        // Curva real de la sesión
        if (sessionCurve.size >= 2) {
            path.rewind()
            fillPath.rewind()
            sessionCurve.forEachIndexed { idx, pt ->
                val x = xForSoc(pt.socPct)
                val y = yForKw(pt.powerKw)
                if (idx == 0) {
                    path.moveTo(x, y)
                    fillPath.moveTo(x, padT + ch)
                    fillPath.lineTo(x, y)
                } else {
                    path.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(xForSoc(sessionCurve.last().socPct), padT + ch)
            fillPath.close()
            val topAlpha = if (PanelFormat.isNight) 0x5500E5C7 else 0x4400897B
            fillPaint.shader = LinearGradient(0f, padT, 0f, padT + ch, topAlpha, 0x0400E5C7, Shader.TileMode.CLAMP)
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(path, linePaint)
            for (pt in sessionCurve) {
                canvas.drawCircle(xForSoc(pt.socPct), yForKw(pt.powerKw), 4f * sf, dotPaint)
            }
        } else if (sessionCurve.size == 1) {
            val pt = sessionCurve[0]
            canvas.drawCircle(xForSoc(pt.socPct), yForKw(pt.powerKw), 6f * sf, dotPaint)
        }
    }
}
