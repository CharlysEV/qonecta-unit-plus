package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.util.Locale
import kotlin.math.min

/**
 * Silueta vectorial cenital del Leapmotor C10 dibujada en `Canvas` nativo (100% ligera, sin motor 3D web
 * y CERO asignaciones en `onDraw()`), con presión TPMS junto a cada rueda cuando Companion Cloud aporta datos.
 */
class CarTopSilhouetteView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tyreValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }
    private val tyreSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val bodyRect = RectF()
    private val innerRect = RectF()
    private val roofRect = RectF()
    private val windshieldRect = RectF()
    private val rearGlassRect = RectF()
    private val lightRect = RectF()
    private val wheelRect = RectF()
    private val mirrorRect = RectF()
    private val badgeRect = RectF()

    private var bodyShader: Shader? = null
    private var lastW = 0
    private var lastH = 0

    private val pressureText = Array(4) { "" }
    private val temperatureText = Array(4) { "" }
    private val tyresBar = DoubleArray(4) { Double.NaN }
    private val tyresTempC = DoubleArray(4) { Double.NaN }
    private val tyresWarn = BooleanArray(4) { false }
    private var hasTyres = false

    var accentGlow: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var charging: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    fun setTyres(bars: DoubleArray?, warns: BooleanArray?, tempsC: DoubleArray?) {
        var changed = false
        var any = false
        for (i in 0 until 4) {
            val b = bars?.getOrNull(i) ?: Double.NaN
            val t = tempsC?.getOrNull(i) ?: Double.NaN
            val w = (warns?.getOrNull(i) == true) || (!b.isNaN() && (b < 2.2 || b > 3.1))
            if (!b.isNaN()) any = true
            if (tyresBar[i].toBits() != b.toBits() || tyresTempC[i].toBits() != t.toBits() || tyresWarn[i] != w) {
                pressureText[i] = if (b.isNaN()) "" else String.format(Locale.getDefault(), "%.2f", b)
                temperatureText[i] = if (t.isNaN()) "bar" else "bar · ${t.toInt()}°C"
                tyresBar[i] = b
                tyresTempC[i] = t
                tyresWarn[i] = w
                changed = true
            }
        }
        if (hasTyres != any) {
            bodyShader = null
            hasTyres = any
            changed = true
        }
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Proporción SUV cenital C10 (~1 : 2.15), dejando margen lateral limpio si hay etiquetas TPMS
        val maxCarW = if (hasTyres) min(w * .44f, (w - 144f * sf).coerceAtLeast(w * .26f)) else w * 0.66f
        val carH = min(h * 0.88f, maxCarW / 0.45f)
        val carW = carH * 0.45f
        val cx = w * 0.5f
        val cy = h * 0.5f
        val left = cx - carW * 0.5f
        val top = cy - carH * 0.5f
        val right = cx + carW * 0.5f
        val bottom = cy + carH * 0.5f

        if (width != lastW || height != lastH || bodyShader == null) {
            lastW = width
            lastH = height
            bodyShader = LinearGradient(
                left, top, right, bottom,
                intArrayOf(0xFFF1F5F9.toInt(), 0xFFDCE4EE.toInt(), 0xFFC8D3E0.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        // 1. Cuatro ruedas discretas con borde luminoso (ámbar si hay aviso TPMS)
        val wheelW = carW * 0.145f
        val wheelH = carH * 0.17f
        val wheelCr = wheelW * 0.42f
        val wheelOut = carW * 0.055f
        val frontWheelY = top + carH * 0.145f
        val rearWheelY = bottom - carH * 0.145f - wheelH
        val normalStroke = if (charging) PanelFormat.ACCENT else 0xFF34D399.toInt()
        drawWheel(canvas, left - wheelOut, frontWheelY, wheelW, wheelH, wheelCr, if (tyresWarn[0]) PanelFormat.AMBER else normalStroke)
        drawWheel(canvas, right + wheelOut - wheelW, frontWheelY, wheelW, wheelH, wheelCr, if (tyresWarn[1]) PanelFormat.AMBER else normalStroke)
        drawWheel(canvas, left - wheelOut, rearWheelY, wheelW, wheelH, wheelCr, if (tyresWarn[2]) PanelFormat.AMBER else normalStroke)
        drawWheel(canvas, right + wheelOut - wheelW, rearWheelY, wheelW, wheelH, wheelCr, if (tyresWarn[3]) PanelFormat.AMBER else normalStroke)

        // 2. Retrovisores laterales
        val mirW = carW * 0.11f
        val mirH = carH * 0.036f
        val mirY = top + carH * 0.345f
        fillPaint.shader = null
        fillPaint.alpha = 255
        fillPaint.color = 0xFFDCE4EE.toInt()
        mirrorRect.set(left - mirW * 0.85f, mirY, left + mirW * 0.25f, mirY + mirH)
        canvas.drawRoundRect(mirrorRect, mirH * 0.45f, mirH * 0.45f, fillPaint)
        mirrorRect.set(right - mirW * 0.25f, mirY, right + mirW * 0.85f, mirY + mirH)
        canvas.drawRoundRect(mirrorRect, mirH * 0.45f, mirH * 0.45f, fillPaint)

        // 3. Sombra bajo la carrocería
        fillPaint.color = 0x55000000
        bodyRect.set(left - 2f, top + 6f, right + 2f, bottom + 8f)
        canvas.drawRoundRect(bodyRect, carW * 0.27f, carW * 0.27f, fillPaint)

        // 4. Carrocería principal C10 blanco perla / plata
        bodyRect.set(left, top, right, bottom)
        fillPaint.color = 0xFFFFFFFF.toInt()
        fillPaint.alpha = 255
        fillPaint.shader = bodyShader
        canvas.drawRoundRect(bodyRect, carW * 0.26f, carW * 0.26f, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = maxOf(1.5f, carW * 0.014f)
        strokePaint.color = if (accentGlow || charging) 0x9900E5C7.toInt() else 0x55FFFFFF
        canvas.drawRoundRect(bodyRect, carW * 0.26f, carW * 0.26f, strokePaint)

        // 5. Línea de capó / brillo frontal suave
        innerRect.set(left + carW * 0.14f, top + carH * 0.025f, right - carW * 0.14f, top + carH * 0.065f)
        fillPaint.color = if (charging) 0xFF00E5C7.toInt() else 0x99FFFFFF.toInt()
        canvas.drawRoundRect(innerRect, carW * 0.04f, carW * 0.04f, fillPaint)

        // 6. Parabrisas delantero + techo panorámico + luneta trasera
        val glassLeft = left + carW * 0.14f
        val glassRight = right - carW * 0.14f
        val glassCr = carW * 0.14f

        windshieldRect.set(glassLeft, top + carH * 0.24f, glassRight, top + carH * 0.41f)
        fillPaint.color = 0xFF334155.toInt()
        canvas.drawRoundRect(windshieldRect, glassCr, glassCr, fillPaint)

        roofRect.set(glassLeft + carW * 0.02f, top + carH * 0.37f, glassRight - carW * 0.02f, top + carH * 0.72f)
        fillPaint.color = 0xFF1E2633.toInt()
        canvas.drawRoundRect(roofRect, carW * 0.09f, carW * 0.09f, fillPaint)

        rearGlassRect.set(glassLeft + carW * 0.04f, top + carH * 0.735f, glassRight - carW * 0.04f, top + carH * 0.855f)
        fillPaint.color = 0xFF334155.toInt()
        canvas.drawRoundRect(rearGlassRect, carW * 0.11f, carW * 0.11f, fillPaint)

        // 7. Firma luminosa trasera continua roja del Leapmotor C10
        lightRect.set(left + carW * 0.13f, bottom - carH * 0.036f, right - carW * 0.13f, bottom - carH * 0.010f)
        fillPaint.color = 0xFFFF5A6E.toInt()
        canvas.drawRoundRect(lightRect, carH * 0.012f, carH * 0.012f, fillPaint)

        // 8. Insignias TPMS junto a cada rueda cuando Companion Cloud aporta presiones
        if (hasTyres) {
            val frontCy = frontWheelY + wheelH * 0.5f
            val rearCy = rearWheelY + wheelH * 0.5f
            drawTyreBadge(canvas, 0, left - wheelOut, frontCy, isLeft = true, w = w)
            drawTyreBadge(canvas, 1, right + wheelOut, frontCy, isLeft = false, w = w)
            drawTyreBadge(canvas, 2, left - wheelOut, rearCy, isLeft = true, w = w)
            drawTyreBadge(canvas, 3, right + wheelOut, rearCy, isLeft = false, w = w)
        }
    }

    private fun drawTyreBadge(
        canvas: Canvas,
        index: Int,
        wheelEdgeX: Float,
        cy: Float,
        isLeft: Boolean,
        w: Float,
    ) {
        val bar = tyresBar[index]
        if (bar.isNaN()) return
        val warn = tyresWarn[index]
        val valStr = pressureText[index]
        val subStr = temperatureText[index]

        val sideAvail = if (isLeft) wheelEdgeX - 8f * sf else (w - wheelEdgeX) - 8f * sf
        if (sideAvail < 48f * sf) return

        val badgeW = min(sideAvail - 10f * sf, 104f * sf)
        val badgeH = 44f * sf
        val bx0 = if (isLeft) (wheelEdgeX - 12f * sf - badgeW).coerceAtLeast(4f * sf) else (wheelEdgeX + 12f * sf)
        val bx1 = (bx0 + badgeW).coerceAtMost(w - 4f * sf)
        val by0 = cy - badgeH * 0.5f
        val by1 = cy + badgeH * 0.5f

        // Línea guía hasta la rueda
        strokePaint.strokeWidth = (1.5f * sf).coerceAtLeast(1.5f)
        strokePaint.color = if (warn) PanelFormat.AMBER else PanelFormat.ACCENT
        val lineStart = if (isLeft) bx1 else bx0
        canvas.drawLine(lineStart, cy, wheelEdgeX, cy, strokePaint)

        // Presión y temperatura sobre una pieza elevada
        badgeRect.set(bx0, by0, bx1, by1)
        fillPaint.shader = null
        fillPaint.color = 0x30000000
        badgeRect.offset(0f, sf * 2f)
        canvas.drawRoundRect(badgeRect, 11f * sf, 11f * sf, fillPaint)
        badgeRect.offset(0f, -sf * 2f)
        fillPaint.color = PanelFormat.SURFACE_HI
        canvas.drawRoundRect(badgeRect, 11f * sf, 11f * sf, fillPaint)
        strokePaint.color = if (warn) PanelFormat.AMBER else PanelFormat.EDGE
        canvas.drawRoundRect(badgeRect, 11f * sf, 11f * sf, strokePaint)

        tyreValPaint.color = if (warn) PanelFormat.AMBER else PanelFormat.TEXT
        tyreValPaint.textSize = (17.5f * sf).coerceAtMost(badgeW * 0.24f)
        tyreValPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(valStr, badgeRect.centerX(), by0 + badgeH * 0.50f, tyreValPaint)

        tyreSubPaint.color = if (warn) PanelFormat.AMBER else PanelFormat.DIM
        tyreSubPaint.textSize = (10.5f * sf).coerceAtMost(badgeW * 0.14f)
        tyreSubPaint.textAlign = Paint.Align.CENTER
        tyreSubPaint.fit(subStr, badgeW - 5f * sf)
        canvas.drawText(subStr, badgeRect.centerX(), by0 + badgeH * 0.84f, tyreSubPaint)
    }

    private fun drawWheel(
        canvas: Canvas,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        cr: Float,
        strokeColor: Int,
    ) {
        wheelRect.set(x, y, x + w, y + h)
        fillPaint.shader = null
        fillPaint.color = 0xFF161E29.toInt()
        canvas.drawRoundRect(wheelRect, cr, cr, fillPaint)
        strokePaint.strokeWidth = maxOf(2f, w * 0.15f)
        strokePaint.color = strokeColor
        canvas.drawRoundRect(wheelRect, cr, cr, strokePaint)
    }
}
