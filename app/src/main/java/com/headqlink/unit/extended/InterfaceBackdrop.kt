package com.headqlink.unit.extended

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable

/** El degradado deja libre la zona de texto y mantiene el contraste de la paleta actual. */
internal class InterfaceBackdrop(
    context: Context, artwork: Int, private val radius: Float, private val strength: Int = 140
) : Drawable() {
    private val scene = if (PanelLook.brisa) null else requireNotNull(context.getDrawable(artwork))
    private val mask = Path()
    private val fade = Paint()
    private val base = PanelFormat.SURFACE

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val rect = RectF(bounds)
        mask.reset()
        mask.addRoundRect(rect, radius, radius, Path.Direction.CW)
        if (scene == null) {
            fade.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom, base, PanelFormat.SURFACE_TOP, Shader.TileMode.CLAMP)
            return
        }
        scene.bounds = bounds
        scene.alpha = if (PanelFormat.isNight) strength else strength / 2
        fade.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            intArrayOf(base, PanelLook.withAlpha(base, 0), PanelLook.withAlpha(base, 0), base),
            floatArrayOf(0f, .23f, .54f, .95f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val checkpoint = canvas.save()
        canvas.clipPath(mask)
        canvas.drawColor(base)
        scene?.draw(canvas)
        canvas.drawRect(bounds, fade)
        canvas.restoreToCount(checkpoint)
    }
    override fun setAlpha(alpha: Int) { scene?.alpha = alpha * strength / 255; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { scene?.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
