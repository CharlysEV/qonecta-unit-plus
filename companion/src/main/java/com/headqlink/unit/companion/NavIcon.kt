package com.headqlink.unit.companion

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Line icons of the bottom bar and of the control tiles, drawn here (no emoji: they look different on every phone). 24×24 grid. */
class NavIcon(private val kind: Kind, color: Int, private val sizePx: Int) : Drawable() {
    enum class Kind { CAR, ENERGY, TRIPS, HOME, LOCK, UNLOCK, SNOW, DEFROST, WINDOW, TRUNK, PLUG, CLOCK, SETTINGS, REFRESH, HEART, PIN, POWER, LANDSCAPE, PAD }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val u = minOf(b.width(), b.height()) / 24f
        paint.strokeWidth = 2f * u
        canvas.save()
        canvas.translate(b.left + (b.width() - 24f * u) / 2f, b.top + (b.height() - 24f * u) / 2f)
        canvas.scale(u, u)
        paint.strokeWidth = 1.8f
        val p = Path()
        when (kind) {
            Kind.PAD -> {
                p.moveTo(7f,6f); p.lineTo(17f,6f)
                p.cubicTo(21f,6f,24f,23f,18f,18f)
                p.lineTo(15f,15f); p.lineTo(9f,15f); p.lineTo(6f,18f)
                p.cubicTo(0f,23f,3f,6f,7f,6f)
                p.moveTo(6f,11f); p.lineTo(10f,11f)
                p.moveTo(8f,9f); p.lineTo(8f,13f)
                p.addCircle(15f,11f,.5f,Path.Direction.CW)
                p.addCircle(18f,10f,.5f,Path.Direction.CW)
            }
            Kind.LANDSCAPE -> {
                p.moveTo(2f,19f); p.lineTo(9f,7f); p.lineTo(16f,19f); p.close()
                p.moveTo(13f,14f); p.lineTo(16f,10f); p.lineTo(22f,19f); p.lineTo(16f,19f)
                p.addCircle(16f,5f,1.8f,Path.Direction.CW)
            }
            Kind.SETTINGS -> {
                for ((y, x) in listOf(6f to 9f, 12f to 16f, 18f to 8f)) {
                    p.moveTo(3f, y); p.lineTo(x - 2f, y)
                    p.addCircle(x, y, 2f, Path.Direction.CW)
                    p.moveTo(x + 2f, y); p.lineTo(21f, y)
                }
            }
            Kind.REFRESH -> {
                p.arcTo(RectF(4f, 4f, 20f, 20f), 12f, 304f)
                p.moveTo(18f, 2f); p.lineTo(18f, 7f); p.lineTo(13f, 7f)
            }
            Kind.HEART -> {
                p.moveTo(12f, 20f)
                p.cubicTo(-6f, 8f, 7f, -1f, 12f, 7f)
                p.cubicTo(17f, -1f, 30f, 8f, 12f, 20f)
            }
            Kind.PIN -> {
                p.moveTo(12f, 21f)
                p.cubicTo(1f, 10f, 5f, 3f, 12f, 3f)
                p.cubicTo(19f, 3f, 23f, 10f, 12f, 21f)
                p.addCircle(12f, 10f, 2.5f, Path.Direction.CW)
            }
            Kind.POWER -> {
                p.arcTo(RectF(4f, 4f, 20f, 20f), -55f, 290f)
                p.moveTo(12f, 3f); p.lineTo(12f, 11f)
            }
            Kind.CAR -> {
                p.moveTo(3f, 16f); p.lineTo(3f, 13f); p.lineTo(6f, 7f); p.lineTo(18f, 7f); p.lineTo(21f, 13f)
                p.lineTo(21f, 16f); p.close()
                p.moveTo(6f, 16f); p.lineTo(6f, 18.5f)
                p.moveTo(18f, 16f); p.lineTo(18f, 18.5f)
                p.moveTo(3.5f, 12.5f); p.lineTo(20.5f, 12.5f)
            }
            Kind.ENERGY -> {
                p.moveTo(13f, 3f); p.lineTo(5f, 14f); p.lineTo(11f, 14f); p.lineTo(10f, 21f); p.lineTo(18f, 10f)
                p.lineTo(12f, 10f); p.close()
            }
            Kind.TRIPS -> {
                p.addCircle(6f, 18f, 2f, Path.Direction.CW)
                p.addCircle(18f, 6f, 2f, Path.Direction.CW)
                p.moveTo(8f, 18f); p.lineTo(14f, 18f)
                p.arcTo(RectF(10f, 10f, 18f, 18f), 90f, -180f)
                p.lineTo(10f, 10f)
                p.arcTo(RectF(6f, 2f, 14f, 10f), 90f, 180f)
                p.lineTo(16f, 2f)
            }
            Kind.LOCK, Kind.UNLOCK -> {
                p.addRoundRect(RectF(5f, 11f, 19f, 20f), 2f, 2f, Path.Direction.CW)
                p.moveTo(8f, 11f); p.lineTo(8f, 8f)
                p.arcTo(RectF(8f, 4f, 16f, 12f), 180f, if (kind == Kind.LOCK) 180f else 140f)
                if (kind == Kind.LOCK) p.lineTo(16f, 11f)
            }
            Kind.SNOW -> {
                p.moveTo(12f, 3f); p.lineTo(12f, 21f)
                p.moveTo(4.2f, 7.5f); p.lineTo(19.8f, 16.5f)
                p.moveTo(19.8f, 7.5f); p.lineTo(4.2f, 16.5f)
            }
            Kind.DEFROST -> {
                p.moveTo(3f, 9f); p.quadTo(12f, 2f, 21f, 9f); p.lineTo(19f, 18f); p.lineTo(5f, 18f); p.close()
                p.moveTo(9f, 14f); p.lineTo(9f, 12f)
                p.moveTo(12f, 15f); p.lineTo(12f, 12f)
                p.moveTo(15f, 14f); p.lineTo(15f, 12f)
            }
            Kind.WINDOW -> {
                p.moveTo(4f, 18f); p.lineTo(4f, 11f); p.quadTo(4f, 5f, 12f, 5f); p.lineTo(20f, 5f); p.lineTo(20f, 18f); p.close()
                p.moveTo(4f, 12f); p.lineTo(20f, 12f)
            }
            Kind.TRUNK -> {
                p.moveTo(3f, 17f); p.lineTo(21f, 17f); p.lineTo(21f, 13f); p.lineTo(18f, 8f); p.lineTo(9f, 8f); p.lineTo(3f, 14f); p.close()
                p.moveTo(9f, 8f); p.lineTo(7f, 4f)
            }
            Kind.PLUG -> {
                p.moveTo(9f, 3f); p.lineTo(9f, 8f)
                p.moveTo(15f, 3f); p.lineTo(15f, 8f)
                p.moveTo(7f, 8f); p.lineTo(17f, 8f); p.lineTo(17f, 12f)
                p.arcTo(RectF(7f, 7f, 17f, 17f), 0f, 180f)
                p.close()
                p.moveTo(12f, 17f); p.lineTo(12f, 21f)
            }
            Kind.CLOCK -> {
                p.addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                p.moveTo(12f, 7.5f); p.lineTo(12f, 12f); p.lineTo(15f, 14f)
            }
            Kind.HOME -> {
                p.moveTo(4f, 11f); p.lineTo(12f, 4f); p.lineTo(20f, 11f); p.lineTo(20f, 20f); p.lineTo(4f, 20f); p.close()
                p.moveTo(10f, 20f); p.lineTo(10f, 14f); p.lineTo(14f, 14f); p.lineTo(14f, 20f)
            }
        }
        canvas.drawPath(p, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
