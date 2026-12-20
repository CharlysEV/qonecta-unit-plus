package com.headqlink.unit.extended

import android.content.Context
import com.andrerinas.openheadunit.R
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Medidor de fuerzas G en tiempo real estilo motorsport / Qonecta+ `InstrumentsScreen`:
 * - Escala `0.8 G` con 4 anillos concéntricos (`0.2`, `0.4`, `0.6`, `0.8`) etiquetados limpiamente
 *   en diagonal 45° (sin solapamientos) y ejes `FRENO / ACEL / IZQ / DER`.
 * - 4 triángulos de pico direccional en ámbar (frenada, aceleración, curva izq/der).
 * - Estela cometa degradada + vector vivo desde el centro + 2 fichas inferiores (`AHORA` | `PICO`).
 */
class GForceMeterView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private val lblBrake = context.getString(R.string.qv_g_brake)
    private val lblAccel = context.getString(R.string.qv_g_accel)
    private val lblLeft = context.getString(R.string.qv_g_left)
    private val lblRight = context.getString(R.string.qv_g_right)
    private val lblNow = context.getString(R.string.qv_g_now)
    private val lblPeak = context.getString(R.string.qv_g_peak)
    private var gx = 0f // lateral (-MAX_G..+MAX_G)
    private var gy = 0f // longitudinal (- brake arriba / + accel abajo)
    private var peakG = 0f
    private var maxBrakeG = 0f
    private var maxAccelG = 0f
    private var maxLeftG = 0f
    private var maxRightG = 0f
    private val trail = ArrayDeque<Pair<Float, Float>>(28)

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.5f * sf).coerceAtLeast(1f)
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x26FFFFFF
        strokeWidth = (1.2f * sf).coerceAtLeast(1f)
    }
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PanelFormat.FAINT
        textSize = 11.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val scalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PanelFormat.MUTED
        textSize = 10f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val peakValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = PanelFormat.AMBER
        textSize = 11.5f * sf
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }
    private val finish = DialFinish()
    private val loc = Locale.getDefault()
    private val scales = Array(5) { String.format(loc, "%.1f", it * .2f) }
    private val peaks = Array(4) { "" }
    private var nowLabel = String.format(loc, "%.2f g", 0f)
    private var peakLabel = nowLabel

    private fun cacheLabels() {
        peaks[0] = String.format(loc, "%.2f", maxBrakeG)
        peaks[1] = String.format(loc, "%.2f", maxRightG)
        peaks[2] = String.format(loc, "%.2f", maxAccelG)
        peaks[3] = String.format(loc, "%.2f", maxLeftG)
        nowLabel = String.format(loc, "%.2f g", hypot(gx, gy))
        peakLabel = String.format(loc, "%.2f g", peakG)
    }

    private val triPath = Path()
    private val tmpRect = RectF()

    fun updateG(lateralG: Float, longitudinalG: Float) {
        if (trail.isNotEmpty() && gx == lateralG && gy == longitudinalG) return
        gx = lateralG.coerceIn(-1.2f, 1.2f)
        gy = longitudinalG.coerceIn(-1.2f, 1.2f)
        val mag = hypot(gx, gy)
        if (mag > peakG) peakG = mag
        if (-gy > maxBrakeG) maxBrakeG = -gy
        if (gy > maxAccelG) maxAccelG = gy
        if (-gx > maxLeftG) maxLeftG = -gx
        if (gx > maxRightG) maxRightG = gx
        if (trail.size >= 24) trail.removeFirst()
        trail.addLast(gx to gy)
        cacheLabels()
        invalidate()
    }

    fun resetPeak() {
        peakG = 0f
        maxBrakeG = 0f
        maxAccelG = 0f
        maxLeftG = 0f
        maxRightG = 0f
        trail.clear()
        cacheLabels()
        invalidate()
    }

    fun currentMagnitude(): Float = hypot(gx, gy)
    fun maxRecordedG(): Float = peakG

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val compact = w < 240f * sf || h < 240f * sf
        val chipH = if (compact) 44f * sf else 56f * sf
        val radarAvailH = (h - chipH - 12f * sf).coerceAtLeast(90f * sf)

        val cx = w * 0.5f
        val cy = radarAvailH * 0.50f
        val radius = min(w * 0.41f, radarAvailH * 0.39f).coerceAtLeast(36f * sf)
        val scale = radius / MAX_G

        // Fondo circular oscuro del radar
        finish.base(canvas, cx, cy, radius * 1.055f)

        // Anillos 0.2G, 0.4G, 0.6G, 0.8G + etiquetas en diagonal 45° (nunca solapan los ejes)
        for (i in 1..4) {
            val gVal = i * 0.2f
            val r = gVal * scale
            ringPaint.color = if (i == 4) PanelFormat.EDGE else 0x339EB0C2
            canvas.drawCircle(cx, cy, r, ringPaint)
            if (!compact && (i == 2 || i == 4)) {
                val diag = r * 0.7071f
                canvas.drawText(scales[i], cx + diag + 3f * sf, cy - diag - 2f * sf, scalePaint)
            }
        }
        canvas.drawLine(cx - radius, cy, cx + radius, cy, axisPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, axisPaint)

        // Etiquetas cardinales limpias
        labelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(lblBrake, cx, cy - radius - 7f * sf, labelPaint)
        canvas.drawText(lblAccel, cx, cy + radius + 14f * sf, labelPaint)
        if (!compact) {
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(lblLeft, cx - radius + 5f * sf, cy - 6f * sf, labelPaint)
            labelPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(lblRight, cx + radius - 5f * sf, cy - 6f * sf, labelPaint)
            labelPaint.textAlign = Paint.Align.CENTER
        }

        // Picos direccionales del viaje (estilo Qonecta+)
        drawPeakMarker(canvas, cx, cy - min(maxBrakeG, MAX_G) * scale, maxBrakeG, side = 0, compact = compact)
        drawPeakMarker(canvas, cx, cy + min(maxAccelG, MAX_G) * scale, maxAccelG, side = 2, compact = compact)
        drawPeakMarker(canvas, cx - min(maxLeftG, MAX_G) * scale, cy, maxLeftG, side = 3, compact = compact)
        drawPeakMarker(canvas, cx + min(maxRightG, MAX_G) * scale, cy, maxRightG, side = 1, compact = compact)

        // Estela cometa degradada (segmentos conectados)
        val n = trail.size
        if (n >= 2) {
            for (i in 1 until n) {
                val (ax, ay) = trail[i - 1]
                val (bx, by) = trail[i]
                val f = i.toFloat() / n.toFloat()
                val alpha = (24 + (f * f * 170f)).toInt().coerceIn(20, 200)
                trailPaint.strokeWidth = (2.0f + 4.0f * f) * sf
                trailPaint.color = (alpha shl 24) or (PanelFormat.ACCENT and 0x00FFFFFF)
                canvas.drawLine(
                    cx + ax.coerceIn(-MAX_G, MAX_G) * scale,
                    cy + ay.coerceIn(-MAX_G, MAX_G) * scale,
                    cx + bx.coerceIn(-MAX_G, MAX_G) * scale,
                    cy + by.coerceIn(-MAX_G, MAX_G) * scale,
                    trailPaint,
                )
            }
        }

        // Vector vivo + punto brillante
        val px = cx + gx.coerceIn(-MAX_G, MAX_G) * scale
        val py = cy + gy.coerceIn(-MAX_G, MAX_G) * scale
        val mag = hypot(gx, gy)
        val liveColor = when {
            mag > 0.55f -> PanelFormat.RED
            mag > 0.30f -> PanelFormat.AMBER
            else -> PanelFormat.ACCENT
        }
        if (mag > 0.02f) {
            trailPaint.strokeWidth = 2.2f * sf
            trailPaint.color = (0x88 shl 24) or (liveColor and 0x00FFFFFF)
            canvas.drawLine(cx, cy, px, py, trailPaint)
        }
        fillPaint.color = (0x3D shl 24) or (liveColor and 0x00FFFFFF)
        canvas.drawCircle(px, py, 16f * sf, fillPaint)
        fillPaint.color = liveColor
        canvas.drawCircle(px, py, 7.5f * sf, fillPaint)
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawCircle(px, py, 3.0f * sf, fillPaint)

        // 2 fichas inferiores estilo Qonecta+: AHORA | PICO
        finish.reflect(canvas, cx, cy)
        val chipTop = h - chipH
        val gap = 10f * sf
        val chipW = (w - gap) * 0.5f
        drawChip(canvas, 0f, chipTop, chipW, chipH, lblNow, nowLabel, PanelFormat.ACCENT)
        drawChip(canvas, chipW + gap, chipTop, chipW, chipH, lblPeak, peakLabel, PanelFormat.AMBER)
    }

    private fun drawPeakMarker(
        canvas: Canvas,
        x: Float,
        y: Float,
        g: Float,
        side: Int,
        compact: Boolean,
    ) {
        if (g < 0.04f) return
        val a = 5.5f * sf
        triPath.rewind()
        when (side) {
            0 -> {
                triPath.moveTo(x - a, y)
                triPath.lineTo(x + a, y)
                triPath.lineTo(x, y - a)
            }
            2 -> {
                triPath.moveTo(x - a, y)
                triPath.lineTo(x + a, y)
                triPath.lineTo(x, y + a)
            }
            1 -> {
                triPath.moveTo(x, y - a)
                triPath.lineTo(x, y + a)
                triPath.lineTo(x + a, y)
            }
            else -> {
                triPath.moveTo(x, y - a)
                triPath.lineTo(x, y + a)
                triPath.lineTo(x - a, y)
            }
        }
        triPath.close()
        fillPaint.color = PanelFormat.AMBER
        canvas.drawPath(triPath, fillPaint)
        if (!compact && abs(g) >= 0.32f) {
            val txt = peaks[side]
            when (side) {
                0 -> {
                    peakValPaint.textAlign = Paint.Align.LEFT
                    canvas.drawText(txt, x + 8f * sf, y + 3f * sf, peakValPaint)
                }
                2 -> {
                    peakValPaint.textAlign = Paint.Align.LEFT
                    canvas.drawText(txt, x + 8f * sf, y + 6f * sf, peakValPaint)
                }
                1 -> {
                    peakValPaint.textAlign = Paint.Align.CENTER
                    canvas.drawText(txt, x, y + 18f * sf, peakValPaint)
                }
                else -> {
                    peakValPaint.textAlign = Paint.Align.CENTER
                    canvas.drawText(txt, x, y + 18f * sf, peakValPaint)
                }
            }
        }
    }

    private fun drawChip(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        label: String,
        value: String,
        valColor: Int,
    ) {
        tmpRect.set(x, y, x + w, y + h)
        fillPaint.color = PanelFormat.SURFACE_HI
        canvas.drawRoundRect(tmpRect, 12f * sf, 12f * sf, fillPaint)
        strokePaint.color = PanelFormat.OUTLINE
        strokePaint.strokeWidth = (1f * sf).coerceAtLeast(1f)
        canvas.drawRoundRect(tmpRect, 12f * sf, 12f * sf, strokePaint)

        chipTextPaint.textAlign = Paint.Align.LEFT
        chipTextPaint.textSize = 10.5f * sf
        chipTextPaint.color = PanelFormat.FAINT
        canvas.drawText(label, x + 12f * sf, y + 17f * sf, chipTextPaint)

        chipTextPaint.textSize = 18.5f * sf
        chipTextPaint.color = valColor
        canvas.drawText(value, x + 12f * sf, y + h - 10f * sf, chipTextPaint)
    }

    companion object {
        private const val MAX_G = 0.8f
    }
}
