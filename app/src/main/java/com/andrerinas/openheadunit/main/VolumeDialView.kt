package com.andrerinas.openheadunit.main

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A big rotary dial for a percentage (Qonecta look): a 270° ring with ticks, the filled arc in the
 * accent colour, a notch at the reference value (100 % = the original volume), a knob to drag and
 * the value in the centre. Dragging follows the finger around the ring in [stepPct] steps; it never
 * jumps across the gap at the bottom. Double-tap the centre to go back to the reference.
 *
 * Made for a car screen: the old vertical seek bars were too thin to hit while parked in the C10.
 */
class VolumeDialView(context: Context) : View(context) {

    var minPct = 0
    var maxPct = 200
    var stepPct = 5
    var refPct = 100

    /** Above this the sound may start to clip: the arc turns amber as a hint. */
    var warnAbovePct = 150

    var label: String = ""
        set(value) {
            field = value
            updateDescription()
        }

    var valuePct: Int = 100
        private set

    var onChange: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val accent = ContextCompat.getColor(context, R.color.hql_accent)
    private val warn = ContextCompat.getColor(context, R.color.hql_warn)
    private val trackColor = ContextCompat.getColor(context, R.color.hql_outline_strong)
    private val tickColor = ContextCompat.getColor(context, R.color.hql_text_faint)
    private val textColor = ContextCompat.getColor(context, R.color.hql_text)
    private val dimColor = ContextCompat.getColor(context, R.color.hql_text_dim)
    private val faceColor = ContextCompat.getColor(context, R.color.hql_surface_hi)
    private val faceEdge = ContextCompat.getColor(context, R.color.hql_outline)

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = trackColor }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = tickColor }
    private val refPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = dimColor }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = faceColor }
    private val faceEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = faceEdge }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = textColor }
    private val knobEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = dimColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val arcRect = RectF()

    private var dragging = false

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (inCentre(e.x, e.y)) {
                setValue(refPct, fromUser = true)
                return true
            }
            return false
        }
    })

    init {
        isClickable = true
        isFocusable = true
        updateDescription()
    }

    fun setValue(pct: Int, fromUser: Boolean) {
        val v = pct.coerceIn(minPct, maxPct)
        if (v == valuePct) return
        valuePct = v
        updateDescription()
        if (fromUser) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onChange?.invoke(v)
        }
        invalidate()
    }

    private fun updateDescription() {
        contentDescription = "$label $valuePct %"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wanted = dp(240f).roundToInt()
        val w = resolveSize(wanted, widthMeasureSpec)
        val h = resolveSize(wanted, heightMeasureSpec)
        val side = min(w, h)
        setMeasuredDimension(side, side)
    }

    private fun angleOf(pct: Int): Float = START + SWEEP * (pct - minPct) / (maxPct - minPct).toFloat()

    private fun radius(): Float = min(width, height) / 2f - dp(4f)

    private fun inCentre(x: Float, y: Float): Boolean =
        hypot(x - width / 2f, y - height / 2f) < radius() * 0.55f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = radius()
        val ring = r * 0.74f
        val stroke = r * 0.11f

        // Face.
        facePaint.color = faceColor
        canvas.drawCircle(cx, cy, r * 0.58f, facePaint)
        faceEdgePaint.strokeWidth = dp(1.5f)
        canvas.drawCircle(cx, cy, r * 0.58f, faceEdgePaint)

        // Ticks every 10 %, longer every 50 %; lit up to the value, amber when it may clip.
        val hot = valuePct > warnAbovePct
        val lit = if (hot) warn else accent
        val span = maxPct - minPct
        var p = minPct
        while (p <= maxPct) {
            val major = (p - minPct) % 50 == 0
            val a = Math.toRadians(angleOf(p).toDouble())
            val outer = r * 0.99f
            val inner = if (major) r * 0.87f else r * 0.92f
            tickPaint.strokeWidth = if (major) dp(2.6f) else dp(1.4f)
            tickPaint.color = if (p <= valuePct) lit else tickColor
            tickPaint.alpha = if (p <= valuePct) 220 else 150
            canvas.drawLine(
                cx + (cos(a) * inner).toFloat(), cy + (sin(a) * inner).toFloat(),
                cx + (cos(a) * outer).toFloat(), cy + (sin(a) * outer).toFloat(),
                tickPaint,
            )
            p += if (span >= 100) 10 else 5
        }

        // Track and value arc.
        arcRect.set(cx - ring, cy - ring, cx + ring, cy + ring)
        trackPaint.strokeWidth = stroke
        canvas.drawArc(arcRect, START, SWEEP, false, trackPaint)
        arcPaint.strokeWidth = stroke
        arcPaint.color = if (hot) warn else accent
        val sweepNow = angleOf(valuePct) - START
        if (sweepNow > 0.5f) canvas.drawArc(arcRect, START, sweepNow, false, arcPaint)

        // Reference notch (100 % = original volume) across the ring.
        val ra = Math.toRadians(angleOf(refPct).toDouble())
        refPaint.strokeWidth = dp(2.4f)
        canvas.drawLine(
            cx + (cos(ra) * (ring - stroke * 0.85f)).toFloat(), cy + (sin(ra) * (ring - stroke * 0.85f)).toFloat(),
            cx + (cos(ra) * (ring + stroke * 0.85f)).toFloat(), cy + (sin(ra) * (ring + stroke * 0.85f)).toFloat(),
            refPaint,
        )

        // Knob.
        val ka = Math.toRadians(angleOf(valuePct).toDouble())
        val kx = cx + (cos(ka) * ring).toFloat()
        val ky = cy + (sin(ka) * ring).toFloat()
        val kr = stroke * (if (dragging) 0.95f else 0.78f)
        canvas.drawCircle(kx, ky, kr, knobPaint)
        knobEdgePaint.strokeWidth = dp(3f)
        knobEdgePaint.color = if (hot) warn else accent
        canvas.drawCircle(kx, ky, kr, knobEdgePaint)

        // Value.
        valuePaint.textSize = r * 0.34f
        unitPaint.textSize = r * 0.13f
        val baseline = cy + valuePaint.textSize * 0.30f
        canvas.drawText("$valuePct", cx, baseline, valuePaint)
        canvas.drawText("%", cx, baseline + unitPaint.textSize * 1.35f, unitPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        gestures.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (inCentre(event.x, event.y)) return true
                parent?.requestDisallowInterceptTouchEvent(true)
                dragging = true
                trackTo(event.x, event.y, allowJump = true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) trackTo(event.x, event.y, allowJump = false)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun trackTo(x: Float, y: Float, allowJump: Boolean) {
        val deg = Math.toDegrees(atan2((y - height / 2f).toDouble(), (x - width / 2f).toDouble())).toFloat()
        var rel = ((deg - START) % 360f + 360f) % 360f
        if (rel > SWEEP) {
            // In the gap at the bottom: stick to the nearer end instead of wrapping around.
            rel = if (rel - SWEEP < (360f - SWEEP) / 2f) SWEEP else 0f
        }
        val raw = minPct + rel / SWEEP * (maxPct - minPct)
        val snapped = ((raw / stepPct).roundToInt() * stepPct).coerceIn(minPct, maxPct)
        if (!allowJump && abs(snapped - valuePct) > (maxPct - minPct) / 2) return
        setValue(snapped, fromUser = true)
    }

    private companion object {
        /** 0 % sits at the bottom-left (135°) and the ring turns clockwise 270° to the bottom-right. */
        const val START = 135f
        const val SWEEP = 270f
    }
}
