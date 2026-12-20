package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * Contador circular animado e indicador visual de conexión para la pantalla de inicio de Qonecta Unit.
 * Inspirado en el diseño con aura radial, pasos de enlace y cronómetro en vivo ("1 s, 2 s, 3 s...")
 * durante la negociación de Android Auto / Apple CarPlay / USB.
 */
class ConnectionRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class State { IDLE, CONNECTING, CONNECTED }

    var state: State = State.IDLE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var elapsedLabel = "0 s"
    var elapsedSeconds: Int = 0
        set(value) {
            if (field != value) {
                field = value
                elapsedLabel = "$value s"
                invalidate()
            }
        }

    var protocolTitle: String = "Android Auto"
        set(value) {
            field = value
            invalidate()
        }

    var subtitleText: String = runCatching {
        context.getString(com.andrerinas.openheadunit.R.string.core_ring_waiting_phone)
    }.getOrDefault("Waiting for phone")
        set(value) {
            field = value
            invalidate()
        }

    var readyLabel: String = runCatching {
        context.getString(com.andrerinas.openheadunit.R.string.core_ring_ready)
    }.getOrDefault("READY")
        set(value) {
            field = value
            invalidate()
        }

    var activeLabel: String = runCatching {
        context.getString(com.andrerinas.openheadunit.R.string.core_ring_active)
    }.getOrDefault("ACTIVE")
        set(value) {
            field = value
            invalidate()
        }

    var tapToOpenLabel: String = runCatching {
        context.getString(com.andrerinas.openheadunit.R.string.core_ring_tap_open)
    }.getOrDefault("Tap to open")
        set(value) {
            field = value
            invalidate()
        }

    var activeStep: Int = 1 // 1..3
        set(value) {
            field = value.coerceIn(1, 3)
            invalidate()
        }

    var accentColor: Int = ACCENT_COLOR
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val trackRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val stepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        color = Color.WHITE
    }
    private val protoTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = com.headqlink.unit.look.QFonts.create("sans-serif", Typeface.NORMAL)
    }

    /** Home "Sober" theme: a neutral grey disc instead of the tinted navy one. */
    var neutral: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    /** The lettering of the screen this ring sits on (the home screen sets its own, not the panel's). */
    fun setTypefaces(bold: Typeface, regular: Typeface) {
        if (mainTextPaint.typeface === bold && subTextPaint.typeface === regular) return
        mainTextPaint.typeface = bold
        protoTextPaint.typeface = bold
        subTextPaint.typeface = regular
        invalidate()
    }

    private val arcRect = RectF()
    private val outerRect = RectF()
    private val stepRect = RectF()
    private var lastShaderW = 0f
    private var lastShaderH = 0f
    private var lastShaderState: State? = null
    private var lastShaderAccent: Int = ACCENT_COLOR

    /**
     * The size the ring was drawn for, in dp. When set, lines and lettering grow and shrink with
     * the view (the home screen lets the driver resize it); 0 keeps them fixed, as in the panel.
     */
    var designSizeDp: Float = 0f
        set(value) { field = value; invalidate() }

    private fun dp(v: Float): Float {
        val density = resources.displayMetrics.density
        val side = minOf(width, height)
        if (designSizeDp <= 0f || side <= 0) return v * density
        return v * density * (side / (designSizeDp * density)).coerceIn(0.4f, 3f)
    }

    var lightCaption = false
    var garage = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val car by lazy { requireNotNull(context.getDrawable(com.andrerinas.openheadunit.R.drawable.qc_c10_studio)) }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 1f, 0xD0000509.toInt(), 0x00000509, Shader.TileMode.CLAMP)
    }
    private val captionBox = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD908131D.toInt() }

    // El coche conserva el mismo punto de entrada que el anillo. Durante el enlace se ve el cronómetro.
    private fun drawCar(canvas: Canvas, w: Float, h: Float) {
        val carWidth = min(w, h * 1.48f)
        val carHeight = carWidth * car.intrinsicHeight / car.intrinsicWidth.coerceAtLeast(1)
        val left = (w - carWidth) / 2f
        val top = (h * .96f - carHeight) / 2f
        val saved = canvas.save()
        canvas.translate(w * .47f, top + carHeight * .78f)
        canvas.rotate(-9f)
        canvas.scale(carWidth * .49f, carHeight * .21f)
        canvas.drawCircle(0f, 0f, 1f, shadow)
        canvas.restoreToCount(saved)
        car.setBounds(left.toInt(), top.toInt(), (left + carWidth).toInt(), (top + carHeight).toInt())
        car.draw(canvas)
        val label = listOf(protocolTitle, subtitleText).filter { it.isNotBlank() }.joinToString("  ·  ")
        subTextPaint.textSize = h * .062f
        captionBox.color = if (lightCaption) 0xEFFFFFFF.toInt() else 0xD908131D.toInt()
        subTextPaint.color = if (lightCaption) 0xFF101828.toInt() else Color.WHITE
        val padding = dp(15f)
        val measured = subTextPaint.measureText(label)
        if (measured + 2 * padding > w) {
            subTextPaint.textSize *= (w - 2 * padding).coerceAtLeast(1f) / measured.coerceAtLeast(1f)
        }
        val half = subTextPaint.measureText(label) / 2 + padding
        val y = h * .90f
        val radius = h * .09f
        canvas.drawRoundRect(w / 2 - half, y - radius, w / 2 + half, y + radius, radius, radius, captionBox)
        canvas.drawText(label, w / 2, y - (subTextPaint.ascent() + subTextPaint.descent()) / 2, subTextPaint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (garage && state == State.IDLE) {
            drawCar(canvas, w, h)
            return
        }
        val accent = accentColor
        val r = Color.red(accent)
        val g = Color.green(accent)
        val b = Color.blue(accent)

        val cx = w * 0.5f
        val cy = h * 0.54f
        val maxR = min(w, h) * 0.40f

        // Cache shaders to avoid per-frame allocations during connection animation.
        val auraRadius = maxR * 1.38f
        if (w != lastShaderW || h != lastShaderH || state != lastShaderState || accent != lastShaderAccent) {
            lastShaderW = w
            lastShaderH = h
            lastShaderState = state
            lastShaderAccent = accent
            bezel.shader = LinearGradient(cx, cy - maxR, cx, cy + maxR,
                intArrayOf(0x99ffffff.toInt(), 0x19000000, 0x44ffffff), null, Shader.TileMode.CLAMP)
            glowPaint.shader = RadialGradient(
                cx,
                cy,
                auraRadius,
                intArrayOf(
                    Color.argb(if (state == State.CONNECTING) 76 else 44, r, g, b),
                    Color.argb(if (state == State.CONNECTING) 28 else 14, r, g, b),
                    Color.argb(0, r, g, b),
                ),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
            arcPaint.shader = LinearGradient(
                cx - maxR,
                cy - maxR,
                cx + maxR,
                cy + maxR,
                accent,
                Color.WHITE,
                Shader.TileMode.CLAMP,
            )
        }

        // 1. Aura radial suave de fondo
        canvas.drawCircle(cx, cy, auraRadius, glowPaint)

        // 2. Indicadores superiores de pasos (•  •  ━━)
        val stepY = cy - maxR - dp(16f)
        val dotR = dp(3.5f)
        val barW = dp(20f)
        val gap = dp(8f)
        val totalStepW = dotR * 2 + gap + dotR * 2 + gap + barW
        var curX = cx - totalStepW / 2f

        for (i in 1..3) {
            val isActive = when (state) {
                State.IDLE -> i == 1
                State.CONNECTING -> i <= activeStep
                State.CONNECTED -> true
            }
            stepPaint.color = if (isActive) accent else Color.argb(70, 234, 242, 247)
            if (i < 3) {
                canvas.drawCircle(curX + dotR, stepY, dotR, stepPaint)
                curX += dotR * 2 + gap
            } else {
                stepRect.set(curX, stepY - dotR, curX + barW, stepY + dotR)
                canvas.drawRoundRect(stepRect, dotR, dotR, stepPaint)
            }
        }

        // 3. Anillo exterior fino decorativo
        outerRingPaint.strokeWidth = dp(1.5f)
        outerRingPaint.color = Color.argb(48, r, g, b)
        val outerR = maxR * 1.12f
        outerRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        canvas.drawOval(outerRect, outerRingPaint)

        // 4. Círculo interior oscuro translúcido
        innerFillPaint.color = if (neutral) Color.argb(190, 17, 17, 19) else Color.argb(190, 9, 20, 28)
        canvas.drawCircle(cx, cy, maxR, innerFillPaint)

        // 5. Pista del anillo principal
        trackRingPaint.strokeWidth = dp(5.5f)
        trackRingPaint.color = Color.argb(55, r, g, b)
        arcRect.set(cx - maxR, cy - maxR, cx + maxR, cy + maxR)
        bezel.strokeWidth = dp(10f)
        canvas.drawOval(arcRect, bezel)
        canvas.drawOval(arcRect, trackRingPaint)

        // 6. Arco activo y segundos de conexión
        arcPaint.strokeWidth = dp(6f)
        when (state) {
            State.IDLE -> {
                canvas.drawArc(arcRect, -90f, 110f, false, arcPaint)
            }
            State.CONNECTING -> {
                canvas.drawArc(arcRect, -90f, (elapsedSeconds * 6f).coerceIn(6f, 360f), false, arcPaint)
            }
            State.CONNECTED -> {
                canvas.drawArc(arcRect, 0f, 360f, false, arcPaint)
            }
        }

        // 7. Textos centrales (Contador de segundos / Estado)
        when (state) {
            State.CONNECTING -> {
                mainTextPaint.textSize = dp(36f)
                mainTextPaint.color = Color.WHITE
                canvas.drawText(elapsedLabel, cx, cy - dp(4f), mainTextPaint)

                protoTextPaint.textSize = dp(16f)
                protoTextPaint.color = accent
                canvas.drawText(protocolTitle, cx, cy + dp(20f), protoTextPaint)

                subTextPaint.textSize = dp(13.5f)
                subTextPaint.color = Color.argb(195, 210, 228, 238)
                canvas.drawText(subtitleText, cx, cy + dp(39f), subTextPaint)
            }
            State.CONNECTED -> {
                mainTextPaint.textSize = dp(30f)
                mainTextPaint.color = accent
                canvas.drawText(activeLabel, cx, cy - dp(4f), mainTextPaint)

                protoTextPaint.textSize = dp(16f)
                protoTextPaint.color = Color.WHITE
                canvas.drawText(protocolTitle, cx, cy + dp(20f), protoTextPaint)

                subTextPaint.textSize = dp(13.5f)
                subTextPaint.color = Color.argb(195, 210, 228, 238)
                canvas.drawText(tapToOpenLabel, cx, cy + dp(39f), subTextPaint)
            }
            State.IDLE -> {
                mainTextPaint.textSize = dp(28f)
                mainTextPaint.color = Color.WHITE
                canvas.drawText(readyLabel, cx, cy - dp(4f), mainTextPaint)

                protoTextPaint.textSize = dp(15.5f)
                protoTextPaint.color = accent
                canvas.drawText(protocolTitle, cx, cy + dp(20f), protoTextPaint)

                subTextPaint.textSize = dp(13.5f)
                subTextPaint.color = Color.argb(185, 175, 200, 215)
                canvas.drawText(subtitleText, cx, cy + dp(39f), subTextPaint)
            }
        }
    }

    companion object {
        private const val ACCENT_COLOR = 0xFF00E5C7.toInt()
    }
}
