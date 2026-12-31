package com.headqlink.unit.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The home screen background: the driver's own picture (cropped to fill, never stretched) or one
 * of three drawn ones, with a black layer on top so the text stays readable.
 *
 * The drawn ones come from the road rather than from decoration: a night-sky glow, a road going
 * off into the distance and the contour lines of a map. They are drawn once per size and cached,
 * so scrolling costs nothing.
 */
class HomeBackgroundDrawable(
    private val mode: String,
    private val image: Bitmap?,
    private val dimPct: Int,
    private val accent: Int,
    private val baseColor: Int,
    private val density: Float,
    private val resources: android.content.res.Resources,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var cache: Bitmap? = null
    private var cacheW = 0
    private var cacheH = 0

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        canvas.drawColor(baseColor)
        when {
            mode == HomeLayout.BG_IMAGE && image != null -> drawCover(canvas, image, b)
            mode in HomeLayout.BG_PATTERNS -> {
                val bmp = patternBitmap(b.width(), b.height())
                if (bmp != null) canvas.drawBitmap(bmp, b.left.toFloat(), b.top.toFloat(), paint)
            }
        }
        val dim = if (HomeLook.brisa && BrisaHome.dark(resources.configuration.uiMode))
            max(75, dimPct) else dimPct
        if (dim > 0) canvas.drawColor(Color.argb((dim * 255 / 100f).roundToInt(), 0, 0, 0))
    }

    /**
     * How light the background is behind [area] (in this drawable's own coordinates), with the darkening
     * in: relative luminance, 0..1. Null while the size is not known.
     */
    fun lightAt(area: Rect): Float? {
        val r = Rect(area)
        if (bounds.isEmpty || !r.intersect(bounds)) return null
        val small = runCatching { Bitmap.createBitmap(LIGHT_W, LIGHT_H, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val c = Canvas(small)
        c.scale(LIGHT_W / r.width().toFloat(), LIGHT_H / r.height().toFloat())
        c.translate(-r.left.toFloat(), -r.top.toFloat())
        draw(c)
        val pixels = IntArray(LIGHT_W * LIGHT_H)
        small.getPixels(pixels, 0, LIGHT_W, 0, 0, LIGHT_W, LIGHT_H)
        small.recycle()
        return HomeInk.light(pixels)
    }

    private fun drawCover(canvas: Canvas, bmp: Bitmap, b: Rect) {
        val scale = max(b.width() / bmp.width.toFloat(), b.height() / bmp.height.toFloat())
        val dx = b.left + (b.width() - bmp.width * scale) / 2f
        val dy = b.top + (b.height() - bmp.height * scale) / 2f
        val m = Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) }
        canvas.drawBitmap(bmp, m, paint)
    }

    private fun patternBitmap(w: Int, h: Int): Bitmap? {
        if (cache != null && cacheW == w && cacheH == h) return cache
        // Half resolution is plenty for soft shapes and keeps memory low on a 2560 px screen.
        val sw = max(1, w / 2)
        val sh = max(1, h / 2)
        val bmp = runCatching { Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val c = Canvas(bmp)
        c.drawColor(baseColor)
        when (mode) {
            HomeLayout.BG_AURORA -> drawAurora(c, sw.toFloat(), sh.toFloat())
            HomeLayout.BG_ROAD -> drawRoad(c, sw.toFloat(), sh.toFloat())
            HomeLayout.BG_CONTOUR -> drawContour(c, sw.toFloat(), sh.toFloat())
        }
        val full = runCatching { Bitmap.createScaledBitmap(bmp, w, h, true) }.getOrNull() ?: bmp
        if (full !== bmp) bmp.recycle()
        cache?.recycle()
        cache = full
        cacheW = w
        cacheH = h
        return full
    }

    private fun withAlpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun glow(c: Canvas, cx: Float, cy: Float, r: Float, color: Int, alpha: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(color, alpha), withAlpha(color, alpha / 3), withAlpha(color, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
    }

    /** Soft light low over the horizon, as on a night drive. */
    private fun drawAurora(c: Canvas, w: Float, h: Float) {
        val second = shiftHue(accent, 48f)
        val third = shiftHue(accent, -70f)
        glow(c, w * 0.18f, h * 1.05f, w * 0.62f, accent, 92)
        glow(c, w * 0.78f, h * 0.95f, w * 0.55f, second, 70)
        glow(c, w * 0.55f, h * 0.05f, w * 0.40f, third, 34)
        vignette(c, w, h)
    }

    /** A road running to the horizon: edges, dashed centre line and a faint glow where it ends. */
    private fun drawRoad(c: Canvas, w: Float, h: Float) {
        val vx = w * 0.62f
        val vy = h * 0.40f
        // Sky to road: a slightly lighter band at the horizon.
        val sky = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(baseColor, withAlpha(accent, 26), baseColor), floatArrayOf(0f, 0.40f, 1f), Shader.TileMode.CLAMP)
        }
        c.drawRect(0f, 0f, w, h, sky)
        glow(c, vx, vy, w * 0.35f, accent, 40)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            color = withAlpha(Color.WHITE, 30)
            strokeWidth = 1.6f * density / 2f
        }
        // Road edges and the lanes either side.
        for (x in floatArrayOf(-0.35f, 0.15f, 1.05f, 1.6f)) {
            c.drawLine(vx, vy, w * x, h, line)
        }
        // Dashed centre line: dashes get longer as they come closer.
        val dash = Paint(line).apply { color = withAlpha(accent, 70); strokeWidth = 2.2f * density / 2f }
        var t = 0.04f
        while (t < 1f) {
            val len = 0.02f + t * 0.10f
            val t2 = min(1f, t + len)
            val x1 = vx + (w * 0.70f - vx) * t
            val y1 = vy + (h - vy) * t
            val x2 = vx + (w * 0.70f - vx) * t2
            val y2 = vy + (h - vy) * t2
            c.drawLine(x1, y1, x2, y2, dash)
            t = t2 + len * 0.9f
        }
        // Horizon line.
        val horizon = Paint(line).apply { color = withAlpha(Color.WHITE, 18) }
        c.drawLine(0f, vy, w, vy, horizon)
        vignette(c, w, h)
    }

    /** Contour lines of a map around two hills. */
    private fun drawContour(c: Canvas, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density / 2f
        }
        val hills = listOf(Triple(w * 0.80f, h * 0.30f, 1.0f), Triple(w * 0.12f, h * 0.88f, 0.8f))
        for ((hi, hill) in hills.withIndex()) {
            val (cx, cy, size) = hill
            for (ring in 1..13) {
                val r = ring * min(w, h) * 0.055f * size
                val path = Path()
                val steps = 96
                for (i in 0..steps) {
                    val a = i * 2.0 * PI / steps
                    // Deterministic wobble so every ring is a little different but never crosses its neighbour.
                    val wob = 1f + 0.10f * sin(a * 3 + ring * 0.7 + hi).toFloat() + 0.05f * cos(a * 5 - ring * 0.4).toFloat()
                    val x = cx + (cos(a) * r * wob * 1.25f).toFloat()
                    val y = cy + (sin(a) * r * wob).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                p.color = if (ring % 5 == 0) withAlpha(accent, 64) else withAlpha(Color.WHITE, 20)
                c.drawPath(path, p)
            }
        }
        vignette(c, w, h)
    }

    private fun vignette(c: Canvas, w: Float, h: Float) {
        val p = Paint()
        p.shader = RadialGradient(w / 2f, h / 2f, max(w, h) * 0.75f, intArrayOf(0x00000000, 0x66000000), floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
    }

    private fun shiftHue(color: Int, by: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = ((hsv[0] + by) % 360f + 360f) % 360f
        return Color.HSVToColor(hsv)
    }

    private companion object {
        const val LIGHT_W = 32
        const val LIGHT_H = 8
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        if (bounds.width() != cacheW || bounds.height() != cacheH) {
            cache?.recycle()
            cache = null
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
