package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import kotlin.math.max

/**
 * Minigráfica vectorial de perfil de velocidad para las tarjetas de viaje (pestaña «Viajes»),
 * con trazo grueso y relleno degradado nítido en pantallas 2.5K.
 */
class MiniSparklineView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (2.8f * sf).coerceIn(3f, 6.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = PanelFormat.ACCENT
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val linePath = Path()
    private val areaPath = Path()
    private var pts = FloatArray(0)
    private var accent = PanelFormat.ACCENT
    private var shaderH = -1f
    private var shaderColor = 0

    fun setPoints(values: List<Float>, accentColor: Int = PanelFormat.ACCENT) {
        accent = accentColor
        linePaint.color = accentColor
        pts = FloatArray(values.size) { values[it] }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || pts.size < 2) return

        if (shaderH != h || shaderColor != accent) {
            shaderH = h
            shaderColor = accent
            fillPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                (accent and 0x00FFFFFF) or 0x55000000,
                (accent and 0x00FFFFFF) or 0x05000000,
                Shader.TileMode.CLAMP,
            )
        }

        var maxV = 30f
        for (v in pts) if (v > maxV) maxV = v

        val pad = 4f * sf
        val gw = (w - pad * 2f).coerceAtLeast(4f)
        val gh = (h - pad * 2f).coerceAtLeast(4f)
        val step = gw / max(1, pts.size - 1)

        linePath.rewind()
        areaPath.rewind()
        areaPath.moveTo(pad, pad + gh)
        for (i in pts.indices) {
            val x = pad + i * step
            val y = pad + gh - ((pts[i].coerceAtLeast(0f) / maxV) * gh)
            if (i == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)
            areaPath.lineTo(x, y)
        }
        areaPath.lineTo(pad + (pts.size - 1) * step, pad + gh)
        areaPath.close()

        canvas.drawPath(areaPath, fillPaint)
        canvas.drawPath(linePath, linePaint)
    }
}
