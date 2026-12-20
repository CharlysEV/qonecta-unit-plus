package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.max

/**
 * Gráfica en vivo de potencia y regeneración de los últimos 2 minutos (pestaña «Eficiencia»):
 * - Rejilla sutil, línea discontinua en 0 kW y etiquetas legibles en 2.5K (`+50`, `0`, `-30`).
 * - Relleno vertical degradado y trazo grueso con halo + punto luminoso en el extremo en vivo.
 * Cero asignaciones de Path/Paint en `onDraw()` (shaders solo se regeneran si cambia la geometría).
 */
class PowerGraphView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.2f * sf).coerceAtLeast(1.5f)
        color = PanelFormat.OUTLINE
    }
    private val zeroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (1.6f * sf).coerceAtLeast(2f)
        color = PanelFormat.EDGE
        pathEffect = DashPathEffect(floatArrayOf(10f * sf, 7f * sf), 0f)
    }
    private val posFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val negFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val posGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (6.5f * sf).coerceIn(7f, 14f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = (PanelFormat.ACCENT and 0xffffff) or 0x38000000
    }
    private val posLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (3.2f * sf).coerceIn(3.5f, 7f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = PanelFormat.ACCENT
    }
    private val negGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (6.5f * sf).coerceIn(7f, 14f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = (PanelFormat.TAB_ACTIVE_BG and 0xffffff) or 0x38000000
    }
    private val negLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (3.2f * sf).coerceIn(3.5f, 7f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = PanelFormat.TAB_ACTIVE_BG
    }
    private val dotGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x4400E5C7
    }
    private val dotCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        color = PanelFormat.DIM
        textAlign = Paint.Align.RIGHT
    }

    private val posAreaPath = Path()
    private val negAreaPath = Path()
    private val fullLinePath = Path()

    private var samples: FloatArray = FloatArray(0)
    private var emptyCaption = ""
    private var shaderTop = -1f
    private var shaderZero = -1f
    private var shaderBottom = -1f

    fun setSamples(history: List<Float>, emptyText: String) {
        val same = history.size == samples.size &&
            history.indices.all { samples[it] == history[it] } &&
            emptyCaption == emptyText
        if (same) return
        samples = FloatArray(history.size) { history[it] }
        emptyCaption = emptyText
        invalidate()
    }

    private fun ensureShaders(topY: Float, zeroY: Float, bottomY: Float) {
        if (shaderTop == topY && shaderZero == zeroY && shaderBottom == bottomY) return
        shaderTop = topY
        shaderZero = zeroY
        shaderBottom = bottomY
        posFill.shader = LinearGradient(
            0f, topY, 0f, zeroY,
            (PanelFormat.ACCENT and 0xffffff) or 0x66000000, (PanelFormat.ACCENT and 0xffffff) or 0x08000000,
            Shader.TileMode.CLAMP,
        )
        negFill.shader = LinearGradient(
            0f, zeroY, 0f, bottomY,
            (PanelFormat.TAB_ACTIVE_BG and 0xffffff) or 0x0A000000, (PanelFormat.TAB_ACTIVE_BG and 0xffffff) or 0x70000000,
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val axisSize = (h * 0.085f).coerceInSafe(13f * sf, 28f)
        axisPaint.textSize = axisSize
        val padL = 6f * sf
        val padR = axisPaint.measureText("+150") + 10f * sf
        val padT = 10f * sf
        val padB = 12f * sf
        val gw = (w - padL - padR).coerceAtLeast(10f)
        val gh = (h - padT - padB).coerceAtLeast(10f)

        var maxPos = 40f
        var maxNeg = 20f
        for (v in samples) {
            if (v > maxPos) maxPos = v
            if (-v > maxNeg) maxNeg = -v
        }
        maxPos = ((maxPos / 10f).toInt() + 1) * 10f
        maxNeg = ((maxNeg / 10f).toInt() + 1) * 10f
        val span = maxPos + maxNeg
        val zeroY = padT + (maxPos / span) * gh
        val bottomY = padT + gh

        ensureShaders(padT, zeroY, bottomY)

        // Rejilla sutil horizontal y eje 0 kW
        val midPosY = padT + (zeroY - padT) * 0.5f
        canvas.drawLine(padL, padT, padL + gw, padT, gridPaint)
        canvas.drawLine(padL, midPosY, padL + gw, midPosY, gridPaint)
        canvas.drawLine(padL, bottomY, padL + gw, bottomY, gridPaint)
        canvas.drawLine(padL, zeroY, padL + gw, zeroY, zeroPaint)

        canvas.drawText("+${maxPos.toInt()}", w - 4f, padT + axisSize * 0.85f, axisPaint)
        canvas.drawText("0", w - 4f, zeroY + axisSize * 0.35f, axisPaint)
        canvas.drawText("-${maxNeg.toInt()}", w - 4f, bottomY, axisPaint)

        if (samples.size < 2) {
            axisPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(emptyCaption, padL + gw * 0.5f, zeroY - 12f * sf, axisPaint)
            axisPaint.textAlign = Paint.Align.RIGHT
            return
        }

        posAreaPath.rewind()
        negAreaPath.rewind()
        fullLinePath.rewind()

        val n = samples.size
        val stepX = gw / max(1, n - 1)
        posAreaPath.moveTo(padL, zeroY)
        negAreaPath.moveTo(padL, zeroY)

        var lastX = padL
        var lastY = zeroY
        var lastV = 0f
        for (i in 0 until n) {
            val x = padL + i * stepX
            val v = samples[i]
            val y = padT + ((maxPos - v) / span) * gh
            if (i == 0) fullLinePath.moveTo(x, y) else fullLinePath.lineTo(x, y)
            posAreaPath.lineTo(x, if (v > 0f) y else zeroY)
            negAreaPath.lineTo(x, if (v < 0f) y else zeroY)
            lastX = x
            lastY = y
            lastV = v
        }
        posAreaPath.lineTo(lastX, zeroY)
        posAreaPath.close()
        negAreaPath.lineTo(lastX, zeroY)
        negAreaPath.close()

        canvas.drawPath(posAreaPath, posFill)
        canvas.drawPath(negAreaPath, negFill)

        canvas.save()
        canvas.clipRect(padL, padT - 6f * sf, padL + gw + 6f * sf, zeroY)
        canvas.drawPath(fullLinePath, posGlow)
        canvas.drawPath(fullLinePath, posLine)
        canvas.restore()

        canvas.save()
        canvas.clipRect(padL, zeroY, padL + gw + 6f * sf, bottomY + 6f * sf)
        canvas.drawPath(fullLinePath, negGlow)
        canvas.drawPath(fullLinePath, negLine)
        canvas.restore()

        // Punto luminoso en la muestra actual
        val tipColor = if (lastV < -0.3f) PanelFormat.TAB_ACTIVE_BG else PanelFormat.ACCENT
        dotGlow.color = (tipColor and 0x00FFFFFF) or 0x55000000
        canvas.drawCircle(lastX, lastY, 7f * sf, dotGlow)
        canvas.drawCircle(lastX, lastY, 3.5f * sf, dotCore)
    }
}
