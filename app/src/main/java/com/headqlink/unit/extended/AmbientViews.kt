package com.headqlink.unit.extended

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** «⌚ Reloj C10» ambient mode of v0.1.6: big clock in a seconds ring plus live car data. */
class AmbientClockView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val bgRect = RectF()
    private var attached = false
    private val tick = object : Runnable {
        override fun run() {
            if (!attached) return
            invalidate()
            postDelayed(this, 200L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        attached = false
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val accent = PanelFormat.ACCENT
        val accent2 = PanelLook.accent2

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(0xFF060B11.toInt(), PanelLook.withAlpha(PanelLook.accentBg, 220), 0xFF05080D.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        bgRect.set(0f, 0f, w, h)
        canvas.drawRoundRect(bgRect, 24f, 24f, paint)
        paint.shader = null

        val cx = w * 0.5f
        val cy = h * 0.44f
        val radius = min(w, h) * 0.34f
        val nowMs = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        val sec = cal.get(Calendar.SECOND) + (nowMs % 1000L) / 1000f
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = radius * 0.08f
        paint.color = 0x28FFFFFF
        canvas.drawOval(arcRect, paint)
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = accent
        canvas.drawArc(arcRect, -90f, (sec / 60f) * 360f, false, paint)

        val timeStr = String.format(Locale.getDefault(), "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-black", Typeface.BOLD)
        paint.color = Color.WHITE
        paint.textSize = radius * 0.62f
        canvas.drawText(timeStr, cx, cy + radius * 0.14f, paint)

        val dateStr = java.text.SimpleDateFormat("EEE d MMM · ss 's'", Locale.getDefault()).format(java.util.Date(nowMs)).uppercase(Locale.getDefault())
        paint.typeface = com.headqlink.unit.look.QFonts.create("sans-serif-medium", Typeface.BOLD)
        paint.color = accent2
        paint.textSize = radius * 0.18f
        canvas.drawText(dateStr, cx, cy + radius * 0.44f, paint)

        // Live car data pill (only what the car really reports).
        val snap = SafeLeapBatteryProbe.snapshot.value
        val parts = ArrayList<String>()
        if (!snap.socPct.isNaN()) {
            val rng = if (!snap.evRangeKm.isNaN()) " (${snap.evRangeKm.roundToInt()} km)" else ""
            parts.add("⚡ ${snap.socPct.roundToInt()}%$rng")
        }
        if (!snap.speedKmh.isNaN()) parts.add("🚀 ${snap.speedKmh.roundToInt()} km/h")
        val ext = snap.effectiveExteriorTempC
        if (!ext.isNaN()) parts.add(String.format(Locale.getDefault(), "🌡 %.0f °C", ext))
        if (parts.isEmpty()) return

        val barY = h * 0.86f
        val pillW = w * 0.88f
        val pillH = h * 0.14f
        val pRect = RectF(cx - pillW / 2f, barY - pillH / 2f, cx + pillW / 2f, barY + pillH / 2f)
        paint.style = Paint.Style.FILL
        paint.color = 0xAA0D1620.toInt()
        canvas.drawRoundRect(pRect, pillH / 2f, pillH / 2f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = accent
        canvas.drawRoundRect(pRect, pillH / 2f, pillH / 2f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textSize = min(w * 0.036f, pillH * 0.42f)
        canvas.drawText(parts.joinToString("   ·   "), cx, barY + paint.textSize * 0.36f, paint)
    }
}

/** «🌌 Nebulosa» ambient mode of v0.1.6: neon energy waves; touch or swipe to make light ripples. */
class AmbientNebulaView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePath = Path()
    private val bgRect = RectF()
    private var phase = 0f
    private var touchX = -1f
    private var touchY = -1f
    private var rippleRadius = 0f
    private var attached = false

    private val tick = object : Runnable {
        override fun run() {
            if (!attached) return
            phase += 0.065f
            if (rippleRadius > 0f) {
                rippleRadius += 14f
                if (rippleRadius > max(width, height)) rippleRadius = 0f
            }
            invalidate()
            postDelayed(this, 32L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        removeCallbacks(tick)
        post(tick)
    }

    override fun onDetachedFromWindow() {
        attached = false
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            touchX = event.x
            touchY = event.y
            rippleRadius = 18f
            invalidate()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val accent = PanelFormat.ACCENT
        val accent2 = PanelLook.accent2

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF04070B.toInt(), PanelLook.withAlpha(PanelLook.accentBg, 210), 0xFF030609.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        bgRect.set(0f, 0f, w, h)
        canvas.drawRoundRect(bgRect, 24f, 24f, paint)
        paint.shader = null

        for (layer in 0 until 5) {
            wavePath.rewind()
            val amp = h * (0.07f + layer * 0.025f)
            val freq = 1.6f + layer * 0.35f
            val yBase = h * (0.32f + layer * 0.10f)
            var x = 0f
            while (x <= w) {
                val angle = (x / w) * freq * Math.PI.toFloat() * 2f + phase * (1f + layer * 0.22f)
                val y = yBase + sin(angle) * amp
                if (x == 0f) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                x += 16f
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (5.5f - layer * 0.7f).coerceAtLeast(2f)
            val col = if (layer % 2 == 0) accent else accent2
            paint.color = PanelLook.withAlpha(col, 220 - layer * 32)
            canvas.drawPath(wavePath, paint)
        }

        if (rippleRadius > 0f && touchX >= 0f) {
            val alpha = (220f * (1f - (rippleRadius / max(w, h)).coerceIn(0f, 1f))).roundToInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = PanelLook.withAlpha(accent2, alpha)
            canvas.drawCircle(touchX, touchY, rippleRadius, paint)
            paint.color = PanelLook.withAlpha(accent, (alpha * 0.6f).roundToInt())
            canvas.drawCircle(touchX, touchY, rippleRadius * 0.6f, paint)
        }
    }
}
