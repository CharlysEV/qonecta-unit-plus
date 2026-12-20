package com.headqlink.unit.companion

import android.graphics.*
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** Capas de horizonte sobre la superficie, sin mapas de bits. */
internal class BrisaHorizon(
    private val palette: CompanionLook.Palette,
    private val radius: Float,
    private val reverse: Boolean = false,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val waves = List(3) { Path() }

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        clip.reset()
        clip.addRoundRect(0f, 0f, w, h, radius, radius, Path.Direction.CW)
        waves.forEachIndexed { i, path ->
            val y = h * (.52f + i * .07f)
            path.reset()
            path.moveTo(0f, y)
            path.cubicTo(w*.36f, y+h*.24f, w*.64f, y-h*.35f, w, y-h*.16f)
            path.lineTo(w, h)
            path.lineTo(0f, h)
            path.close()
        }
        paint.shader = LinearGradient(0f, h*.35f, 0f, h,
            if (reverse) palette.accentSoft else palette.surfaceTop, palette.bg, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.clipPath(clip)
        canvas.drawColor(ColorUtils.setAlphaComponent(palette.surface, paint.alpha))
        if (reverse) canvas.scale(-1f, 1f, bounds.width()/2f, 0f)
        waves.forEachIndexed { i, wave ->
            val alpha = paint.alpha
            if (i < 2) paint.alpha = alpha * (i+1) / 3
            canvas.drawPath(wave, paint)
            paint.alpha = alpha
        }
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
