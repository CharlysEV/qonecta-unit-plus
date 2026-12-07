package com.headqlink.unit.extended

import com.andrerinas.openheadunit.R
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cuadro deportivo EV estilo motorsport para **Qonecta Unit+ › Coche › Instrumentos**:
 * - Velocímetro circular de 270° con 45 segmentos luminosos (0–180 km/h), escala numérica
 *   interna, triángulo rojo de velocidad máxima alcanzada y aguja luminosa en el borde.
 * - Arco interior bipolar de Potencia / Regeneración (−65 kW verde ← 0 → +220 kW cian/ámbar/rojo).
 * - Velocidad digital central de alto contraste, potencia instantánea y selector de marcha `P · R · N · D`.
 * - Barra viva de ángulo de dirección (`tx 44`) y 3 fichas inferiores estilo Qonecta+ (Viaje, Media, Máxima).
 */
class SportCockpitDialView(context: Context) : View(context) {

    private val sf = PanelScale.factor(context)
    private val lblPace = context.getString(R.string.qv_dial_pace)
    private val lblSpeed = context.getString(R.string.qv_dial_speed)
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Pace mode (#119): the centre shows minutes per km/mi instead of speed. A tap switches; it is remembered. */
    private var paceMode = prefs.getBoolean(KEY_PACE, false)

    init {
        isClickable = true
        setOnClickListener {
            paceMode = !paceMode
            prefs.edit().putBoolean(KEY_PACE, paceMode).apply()
            invalidate()
        }
    }
    private val lblTrip = context.getString(R.string.qv_dial_trip)
    private val lblAvg = context.getString(R.string.qv_dial_avg)
    private val lblSteer = context.getString(R.string.qv_dial_steer)

    private var speedKmh = 0.0
    private var maxSpeedKmh = 0.0
    private var avgSpeedKmh = 0.0
    private var tripKm = 0.0
    private var powerKw = 0.0
    private var maxPowerKw = 220f
    private var powerLabel = "0,0 kW"
    private var powerIsRegen = false
    private var gearCode = "P"
    private var steeringDeg = Double.NaN
    private var speedUnit = "km/h"
    private var useMph = false

    private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val outerOval = RectF()
    private val innerOval = RectF()
    private val tmpRect = RectF()
    private val triPath = Path()

    fun setData(
        speedKmh: Double,
        maxSpeedKmh: Double,
        avgSpeedKmh: Double,
        tripKm: Double,
        powerKw: Double,
        powerLabel: String,
        gearCode: String,
        steeringDeg: Double,
        useMph: Boolean,
        maxPowerKw: Float = 220f,
    ) {
        this.speedKmh = if (speedKmh.isNaN()) 0.0 else speedKmh.coerceAtLeast(0.0)
        this.maxSpeedKmh = if (maxSpeedKmh.isNaN()) 0.0 else maxSpeedKmh.coerceAtLeast(0.0)
        this.avgSpeedKmh = if (avgSpeedKmh.isNaN()) 0.0 else avgSpeedKmh.coerceAtLeast(0.0)
        this.tripKm = if (tripKm.isNaN()) 0.0 else tripKm.coerceAtLeast(0.0)
        this.powerKw = if (powerKw.isNaN()) 0.0 else powerKw
        this.maxPowerKw = maxPowerKw.coerceAtLeast(80f)
        this.powerLabel = powerLabel
        this.powerIsRegen = this.powerKw < -0.5
        this.gearCode = gearCode
        this.steeringDeg = steeringDeg
        this.useMph = useMph
        this.speedUnit = if (useMph) "mph" else "km/h"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val loc = Locale.getDefault()
        val compact = w < 280f * sf || h < 280f * sf
        val chipH = if (compact) 46f * sf else 58f * sf
        val steerH = if (compact) 16f * sf else 22f * sf
        val bottomReserved = chipH + steerH + 14f * sf
        val dialAvailH = (h - bottomReserved).coerceAtLeast(100f * sf)

        val outerStroke = if (compact) 11f * sf else 16f * sf
        val rad = min(w * 0.44f - outerStroke, dialAvailH * 0.50f - outerStroke).coerceAtLeast(48f * sf)
        val cx = w * 0.5f
        val cy = (dialAvailH * 0.52f).coerceAtLeast(rad + outerStroke + 8f * sf)

        // Fondo sutil radial del dial
        fillPaint.color = 0x55080D14
        canvas.drawCircle(cx, cy, rad + outerStroke * 0.55f, fillPaint)
        strokePaint.color = 0x22FFFFFF
        strokePaint.strokeWidth = (1.2f * sf).coerceAtLeast(1f)
        canvas.drawCircle(cx, cy, rad + outerStroke * 0.55f, strokePaint)

        // 1. Arco exterior segmentado de velocidad (270°, 45 segmentos)
        val maxScale = if (useMph) 120f else 180f
        val dispSpd = (if (useMph) speedKmh * 0.621371 else speedKmh).toFloat()
        val dispMax = (if (useMph) maxSpeedKmh * 0.621371 else maxSpeedKmh).toFloat()
        val frac = (dispSpd / maxScale).coerceIn(0f, 1f)
        val segCount = 45
        val segSweep = 270f / segCount
        val lit = frac * segCount

        outerOval.set(cx - rad, cy - rad, cx + rad, cy + rad)
        segPaint.strokeWidth = outerStroke
        for (i in 0 until segCount) {
            val t = i / (segCount - 1).toFloat()
            val segColor = when {
                i < lit -> {
                    when {
                        t >= 0.78f -> PanelFormat.RED
                        t >= 0.58f -> PanelFormat.AMBER
                        t >= 0.28f -> PanelFormat.ACCENT
                        else -> PanelFormat.TAB_ACTIVE_BG
                    }
                }
                else -> PanelFormat.SURFACE_TOP
            }
            segPaint.color = segColor
            canvas.drawArc(outerOval, 135f + i * segSweep + 0.7f, segSweep - 1.4f, false, segPaint)
        }

        // 2. Escala numérica dentro del arco (0, 30, 60, 90, 120, 150, 180)
        val step = if (useMph) 20 else 30
        val labelR = rad - outerStroke * 0.95f - (if (compact) 11f else 15f) * sf
        textPaint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textPaint.textSize = (if (compact) 10.5f else 12.5f) * sf
        textPaint.color = PanelFormat.FAINT
        var v = 0
        while (v <= maxScale.toInt()) {
            val ang = Math.toRadians(135.0 + 270.0 * (v / maxScale.toDouble()))
            val lx = cx + (cos(ang) * labelR).toFloat()
            val ly = cy + (sin(ang) * labelR).toFloat() + textPaint.textSize * 0.35f
            canvas.drawText(v.toString(), lx, ly, textPaint)
            v += step
        }

        // 3. Triángulo rojo de velocidad máxima fuera del arco
        if (dispMax > 2f) {
            val ang = Math.toRadians(135.0 + 270.0 * (dispMax / maxScale).coerceIn(0f, 1f))
            val rIn = rad + outerStroke * 0.55f + 2f * sf
            val rOut = rIn + 10f * sf
            val perp = ang + Math.PI / 2.0
            triPath.rewind()
            triPath.moveTo(cx + (cos(ang) * rIn).toFloat(), cy + (sin(ang) * rIn).toFloat())
            triPath.lineTo(cx + (cos(ang) * rOut + cos(perp) * 5.5f * sf).toFloat(), cy + (sin(ang) * rOut + sin(perp) * 5.5f * sf).toFloat())
            triPath.lineTo(cx + (cos(ang) * rOut - cos(perp) * 5.5f * sf).toFloat(), cy + (sin(ang) * rOut - sin(perp) * 5.5f * sf).toFloat())
            triPath.close()
            fillPaint.color = PanelFormat.RED
            canvas.drawPath(triPath, fillPaint)
        }

        // 4. Arco interior bipolar de potencia / regeneración (arriba = 0 kW, izq = regen verde, der = potencia)
        val innerR = rad - outerStroke * 0.72f - (if (compact) 21f else 28f) * sf
        if (innerR > 26f * sf) {
            innerOval.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
            innerPaint.strokeWidth = (if (compact) 4.5f else 6f) * sf
            innerPaint.color = 0x26FFFFFF
            canvas.drawArc(innerOval, 165f, 210f, false, innerPaint)
            if (powerKw < -0.3) {
                val rFrac = (abs(powerKw).toFloat() / 65f).coerceIn(0.03f, 1f)
                innerPaint.color = PanelFormat.TAB_ACTIVE_BG
                canvas.drawArc(innerOval, 270f, -105f * rFrac, false, innerPaint)
            } else if (powerKw > 0.3) {
                val pFrac = (powerKw.toFloat() / maxPowerKw).coerceIn(0.03f, 1f)
                innerPaint.color = when {
                    pFrac > 0.78f -> PanelFormat.RED
                    else -> 0xFFFF8A1F.toInt()
                }
                canvas.drawArc(innerOval, 270f, 105f * pFrac, false, innerPaint)
            }
        }

        // 5. Velocidad (o ritmo, #119) digital central + unidad + potencia
        val bigSize = (rad * 0.56f).coerceIn(34f * sf, 68f * sf)
        val distUnit = if (useMph) "mi" else "km"

        // Qué muestra y a qué cambia un toque, encima del número.
        textPaint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textPaint.textSize = (if (compact) 9.5f else 11f) * sf
        textPaint.color = PanelFormat.FAINT
        canvas.drawText("⇄ " + (if (paceMode) lblSpeed else lblPace), cx, cy - bigSize * 0.78f, textPaint)

        textPaint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-light", Typeface.BOLD)
        textPaint.textSize = bigSize
        textPaint.color = PanelFormat.TEXT
        val bigText = if (paceMode) PaceMath.format(PaceMath.secondsPerUnit(dispSpd.toDouble())) else dispSpd.roundToInt().toString()
        canvas.drawText(bigText, cx, cy + bigSize * 0.22f, textPaint)

        textPaint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textPaint.textSize = (if (compact) 12f else 14.5f) * sf
        textPaint.color = PanelFormat.DIM
        canvas.drawText(if (paceMode) "min/$distUnit" else speedUnit, cx, cy + bigSize * 0.22f + 18f * sf, textPaint)
        if (paceMode) {
            // Lo que enseña un ritmómetro: cuánto se gana yendo 10 más rápido (cada vez menos).
            val gain = PaceMath.gainSecondsPerUnit(dispSpd.toDouble(), 10.0)
            // Solo con sitio: en diales pequeños pisaría la potencia, que va en cy + rad * 0.62.
            if (gain != null && !compact && rad >= 110f * sf) {
                textPaint.textSize = (if (compact) 10f else 11.5f) * sf
                textPaint.color = PanelFormat.FAINT
                canvas.drawText(String.format(loc, "+10 %s → −%.0f s/%s", speedUnit, gain, distUnit),
                    cx, cy + bigSize * 0.22f + 34f * sf, textPaint)
            }
        }

        textPaint.textSize = (if (compact) 13.5f else 16.5f) * sf
        val labelFrac = (powerKw.toFloat() / maxPowerKw).coerceIn(0f, 1f)
        textPaint.color = when {
            powerIsRegen -> PanelFormat.TAB_ACTIVE_BG
            labelFrac > 0.78f -> PanelFormat.RED
            powerKw > 0.5 -> 0xFFFF8A1F.toInt()
            else -> PanelFormat.ACCENT
        }
        canvas.drawText(powerLabel, cx, cy + rad * 0.62f, textPaint)

        // 6. Selector horizontal P · R · N · D en el hueco inferior del arco
        val gears = arrayOf("P", "R", "N", "D")
        val gearY = cy + rad * 0.87f
        val pillW = (if (compact) 26f else 34f) * sf
        val pillH = (if (compact) 22f else 26f) * sf
        val pillGap = 7f * sf
        val totalGearsW = gears.size * pillW + (gears.size - 1) * pillGap
        var gx = cx - totalGearsW * 0.5f
        textPaint.textSize = (if (compact) 13f else 15f) * sf
        for (g in gears) {
            val active = g == gearCode
            tmpRect.set(gx, gearY - pillH * 0.5f, gx + pillW, gearY + pillH * 0.5f)
            if (active) {
                fillPaint.color = PanelFormat.TAB_ACTIVE_BG
                canvas.drawRoundRect(tmpRect, pillH * 0.4f, pillH * 0.4f, fillPaint)
                textPaint.color = PanelFormat.TAB_ACTIVE_TEXT
            } else {
                fillPaint.color = PanelFormat.SURFACE_HI
                canvas.drawRoundRect(tmpRect, pillH * 0.4f, pillH * 0.4f, fillPaint)
                textPaint.color = PanelFormat.FAINT
            }
            canvas.drawText(g, tmpRect.centerX(), gearY + textPaint.textSize * 0.36f, textPaint)
            gx += pillW + pillGap
        }

        // 7. Barra viva de ángulo de volante (AutoSDK tx 44)
        val steerY = h - chipH - steerH * 0.5f - 6f * sf
        val trackW = (w * 0.72f).coerceAtLeast(100f * sf)
        val trackL = cx - trackW * 0.5f
        val trackR = cx + trackW * 0.5f
        tmpRect.set(trackL, steerY - 2.5f * sf, trackR, steerY + 2.5f * sf)
        fillPaint.color = PanelFormat.SURFACE_TOP
        canvas.drawRoundRect(tmpRect, 2.5f * sf, 2.5f * sf, fillPaint)
        // Marca central 0°
        fillPaint.color = PanelFormat.FAINT
        canvas.drawRect(cx - 1f * sf, steerY - 5.5f * sf, cx + 1f * sf, steerY + 5.5f * sf, fillPaint)
        if (!steeringDeg.isNaN()) {
            val sFrac = (steeringDeg.toFloat() / 450f).coerceIn(-1f, 1f)
            val dotX = cx + sFrac * (trackW * 0.48f)
            fillPaint.color = PanelFormat.ACCENT
            canvas.drawCircle(dotX, steerY, 5.5f * sf, fillPaint)
            textPaint.textSize = 10.5f * sf
            textPaint.color = PanelFormat.FAINT
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(lblSteer, trackL - 6f * sf, steerY + 3.5f * sf, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
            canvas.drawText("${steeringDeg.roundToInt()}°", trackR + 6f * sf, steerY + 3.5f * sf, textPaint)
            textPaint.textAlign = Paint.Align.CENTER
        }

        // 8. 3 fichas inferiores estilo Qonecta+: VIAJE | MEDIA | MÁXIMA
        val chipTop = h - chipH
        val chipGap = 8f * sf
        val chipW = (w - 2f * chipGap) / 3f
        val dispAvg = (if (useMph) avgSpeedKmh * 0.621371 else avgSpeedKmh)
        val dispTrip = if (useMph) tripKm * 0.621371 else tripKm
        drawChip(canvas, 0f, chipTop, chipW, chipH, lblTrip, String.format(loc, "%.1f %s", dispTrip, if (useMph) "mi" else "km"), PanelFormat.TEXT)
        drawChip(canvas, chipW + chipGap, chipTop, chipW, chipH, lblAvg, if (dispAvg > 0.5) "${dispAvg.roundToInt()} $speedUnit" else PanelFormat.NONE, PanelFormat.ACCENT)
        drawChip(canvas, 2f * (chipW + chipGap), chipTop, chipW, chipH, context.getString(R.string.qz_dial_max), "${dispMax.roundToInt()} $speedUnit", PanelFormat.AMBER)
    }

    private companion object {
        const val PREFS = "sport_dial"
        const val KEY_PACE = "pace_mode"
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

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        textPaint.textSize = 10.5f * sf
        textPaint.color = PanelFormat.FAINT
        canvas.drawText(label, x + 10f * sf, y + 17f * sf, textPaint)

        textPaint.textSize = 15.5f * sf
        textPaint.color = valColor
        canvas.drawText(value, x + 10f * sf, y + h - 10f * sf, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }
}
