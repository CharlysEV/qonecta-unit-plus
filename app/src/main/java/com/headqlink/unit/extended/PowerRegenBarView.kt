package com.headqlink.unit.extended

import android.content.Context
import com.andrerinas.openheadunit.R
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.abs
import kotlin.math.pow

/**
 * Barra horizontal bipolar de **Regeneración (verde) ↔ Potencia / Aceleración (naranja/rojo)**
 * estilo cuadro digital del Leapmotor C10 para la parte superior de **Coche › Instrumentos**.
 */
class PowerRegenBarView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private val labelRegen = context.getString(R.string.qv_bar_regen)
    private val labelPower = context.getString(R.string.qv_bar_power)
    private var powerKw: Double = 0.0
    private var maxPowerKw: Float = 220f
    private var powerLabel: String = "0,0 kW"

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val trackRect = RectF()

    private val medium = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    private val motion = InstrumentMotion(this)

    fun setPower(powerKw: Double, powerLabel: String, maxPowerKw: Float = 220f) {
        if (this.powerKw == powerKw && this.powerLabel == powerLabel && this.maxPowerKw == maxPowerKw) return
        this.powerKw = if (powerKw.isNaN()) 0.0 else powerKw
        this.powerLabel = powerLabel
        this.maxPowerKw = maxPowerKw.coerceAtLeast(80f)
        motion.move(computeVisualFraction(this.powerKw, this.maxPowerKw), false, false, motionEnabled())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Tarjeta base coherente con Instrumentos
        rect.set(0f, 0f, w, h)
        bgPaint.color = PanelFormat.SURFACE
        canvas.drawRoundRect(rect, 16f * sf, 16f * sf, bgPaint)
        strokePaint.color = PanelFormat.OUTLINE
        strokePaint.strokeWidth = (1f * sf).coerceAtLeast(1f)
        canvas.drawRoundRect(rect, 16f * sf, 16f * sf, strokePaint)

        val padX = 16f * sf
        textPaint.typeface = medium
        textPaint.textSize = 11.5f * sf
        val narrow = w < sf * 430f
        val sideW = if (narrow) 0f else  maxOf(textPaint.measureText(labelRegen), textPaint.measureText(labelPower)) + 12f * sf

        val trackL = padX + sideW
        val trackR = (w - padX - sideW).coerceAtLeast(trackL + 40f * sf)
        val trackW = trackR - trackL
        val midX = (trackL + trackR) * 0.5f
        val trackH = 14f * sf
        val trackTop = (h - trackH) * 0.5f + if (narrow) 8f * sf else 0f
        val trackBot = trackTop + trackH

        // Etiquetas laterales izquierda (Regen verde) y derecha (Potencia naranja)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = if (powerKw < -0.3) PanelFormat.TAB_ACTIVE_BG else PanelFormat.DIM
        canvas.drawText(labelRegen, padX, if (narrow) 14f * sf else h * 0.5f + 4f * sf, textPaint)

        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = if (powerKw > 0.3) PanelFormat.AMBER else PanelFormat.DIM
        canvas.drawText(labelPower, w - padX, if (narrow) 14f * sf else h * 0.5f + 4f * sf, textPaint)

        // Medimos primero la píldora central para que ambos carriles nazcan fuera de ella y no queden tapados
        textPaint.textSize = 12f * sf
        val badgeW = (textPaint.measureText(powerLabel) + 18f * sf)
            .coerceAtLeast(68f * sf)
            .coerceAtMost(trackW * 0.44f)
        val badgeH = 22f * sf
        val badgeGap = 6f * sf
        val leftTrackR = (midX - badgeW * 0.5f - badgeGap).coerceAtLeast(trackL + 16f * sf)
        val rightTrackL = (midX + badgeW * 0.5f + badgeGap).coerceAtMost(trackR - 16f * sf)
        val leftHalfW = (leftTrackR - trackL).coerceAtLeast(10f * sf)
        val rightHalfW = (trackR - rightTrackL).coerceAtLeast(10f * sf)

        // Carriles fondo
        trackRect.set(trackL, trackTop, leftTrackR, trackBot)
        fillPaint.color = PanelFormat.SURFACE_HI
        canvas.drawRoundRect(trackRect, 7f * sf, 7f * sf, fillPaint)

        trackRect.set(rightTrackL, trackTop, trackR, trackBot)
        canvas.drawRoundRect(trackRect, 7f * sf, 7f * sf, fillPaint)

        // Barra activa progresiva fuera de la píldora: izquierda verde (-65 kW), derecha naranja/rojo (+maxPowerKw)
        val signedFrac = motion.position
        if (signedFrac < 0f) {
            val fillL = leftTrackR - leftHalfW * abs(signedFrac)
            trackRect.set(fillL, trackTop, leftTrackR, trackBot)
            fillPaint.color = PanelFormat.TAB_ACTIVE_BG
            canvas.drawRoundRect(trackRect, 7f * sf, 7f * sf, fillPaint)
        } else if (signedFrac > 0f) {
            val fillR = rightTrackL + rightHalfW * signedFrac
            trackRect.set(rightTrackL, trackTop, fillR, trackBot)
            fillPaint.color = if (powerKw > maxPowerKw * 0.78f) PanelFormat.RED else PanelFormat.AMBER
            canvas.drawRoundRect(trackRect, 7f * sf, 7f * sf, fillPaint)
        }

        // Marcas sutiles del carril
        strokePaint.color = if (PanelFormat.isNight) 0x28000000 else 0x22FFFFFF
        strokePaint.strokeWidth = (1.2f * sf).coerceAtLeast(1f)
        for (i in 1..4) {
            val dxL = (leftHalfW * i) / 5f
            val dxR = (rightHalfW * i) / 5f
            canvas.drawLine(leftTrackR - dxL, trackTop + 2f * sf, leftTrackR - dxL, trackBot - 2f * sf, strokePaint)
            canvas.drawLine(rightTrackL + dxR, trackTop + 2f * sf, rightTrackL + dxR, trackBot - 2f * sf, strokePaint)
        }

        // Píldora central con la potencia exacta
        trackRect.set(midX - badgeW * 0.5f, trackTop + (trackH - badgeH) * .5f, midX + badgeW * 0.5f, trackTop + (trackH + badgeH) * .5f)
        fillPaint.color = PanelFormat.SURFACE_TOP
        canvas.drawRoundRect(trackRect, 11f * sf, 11f * sf, fillPaint)
        val badgeBorder = when {
            powerKw < -0.3 -> PanelFormat.TAB_ACTIVE_BG
            powerKw > maxPowerKw * 0.78 -> PanelFormat.RED
            powerKw > 0.3 -> PanelFormat.AMBER
            else -> PanelFormat.EDGE
        }
        strokePaint.color = badgeBorder
        strokePaint.strokeWidth = (1.4f * sf).coerceAtLeast(1f)
        canvas.drawRoundRect(trackRect, 11f * sf, 11f * sf, strokePaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = when {
            powerKw < -0.3 -> PanelFormat.TAB_ACTIVE_BG
            powerKw > maxPowerKw * 0.78 -> PanelFormat.RED
            powerKw > 0.3 -> PanelFormat.AMBER
            else -> PanelFormat.TEXT
        }
        textPaint.fit(powerLabel, badgeW - 8f * sf)
        canvas.drawText(powerLabel, midX, trackRect.bottom - 6.5f * sf, textPaint)
    }

    companion object {
        /**
         * Fracción visual firmada en `[-1f, 1f]` con curva progresiva (`^0.65`) para que potencias
         * cotidianas (`5–30 kW`) y regeneración suave se aprecien claramente en la barra.
         */
        fun computeVisualFraction(
            powerKw: Double,
            maxPowerKw: Float = 220f,
            maxRegenKw: Float = 65f,
        ): Float {
            if (powerKw.isNaN() || abs(powerKw) <= 0.3) return 0f
            return if (powerKw < -0.3) {
                val norm = (abs(powerKw).toFloat() / maxRegenKw.coerceAtLeast(20f)).coerceIn(0f, 1f)
                -(norm.toDouble().pow(0.65).toFloat().coerceIn(0.08f, 1f))
            } else {
                val norm = (powerKw.toFloat() / maxPowerKw.coerceAtLeast(80f)).coerceIn(0f, 1f)
                norm.toDouble().pow(0.65).toFloat().coerceIn(0.08f, 1f)
            }
        }
    }
}
