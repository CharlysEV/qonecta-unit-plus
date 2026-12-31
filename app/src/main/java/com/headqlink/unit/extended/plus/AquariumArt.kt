package com.headqlink.unit.extended.plus

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.headqlink.unit.extended.plus.AquariumLife.Kind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Everything in the aquarium that is painted once, at the size it will be seen, and then only moved. All drawn here: no pictures of others. */
internal object AquariumArt {

    /** The body of the fish takes this part of its picture; the rest is room for the fins. */
    const val SPRITE_RATIO = 0.80f

    private class Look(val body: IntArray, val fin: Int, val finEdge: Int, val height: Float, val fork: Float, val dorsal: Float, val snout: Float)

    private val LOOKS = mapOf(
        Kind.CLOWN to Look(intArrayOf(0xFFD9480F.toInt(), 0xFFFF7A1A.toInt(), 0xFFFFB067.toInt()), 0xFFFF8A2B.toInt(), 0xFF23120A.toInt(), 0.38f, 0.02f, 0.15f, 0.30f),
        Kind.BLUE_TANG to Look(intArrayOf(0xFF0B2F9E.toInt(), 0xFF2563EB.toInt(), 0xFF6FA8FF.toInt()), 0xFF1D4FD0.toInt(), 0xFF06123F.toInt(), 0.46f, 0.12f, 0.15f, 0.36f),
        Kind.YELLOW_TANG to Look(intArrayOf(0xFFE0A100.toInt(), 0xFFFFD21F.toInt(), 0xFFFFF08A.toInt()), 0xFFFFDC3D.toInt(), 0xFFE0A100.toInt(), 0.56f, 0.08f, 0.24f, 0.52f),
        Kind.GRAMMA to Look(intArrayOf(0xFF5B21B6.toInt(), 0xFF9333EA.toInt(), 0xFFC68BFF.toInt()), 0xFF8B3BE0.toInt(), 0xFF3B0F7A.toInt(), 0.32f, 0.16f, 0.16f, 0.30f),
        Kind.BUTTERFLY to Look(intArrayOf(0xFFD9C9A8.toInt(), 0xFFFFF8E8.toInt(), 0xFFFFFFFF.toInt()), 0xFFFFC21A.toInt(), 0xFFD48A00.toInt(), 0.58f, 0.03f, 0.22f, 0.60f),
        Kind.CHROMIS to Look(intArrayOf(0xFF0B7F8C.toInt(), 0xFF2CD3C4.toInt(), 0xFFB9FFF1.toInt()), 0xFF55E6D6.toInt(), 0xFF0A6470.toInt(), 0.36f, 0.24f, 0.13f, 0.30f),
    )

    private fun mix(a: Int, b: Int, t: Float): Int = Color.argb(
        (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )
    private fun fade(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)

    /** A fish looking to the right, [w] pixels long from the snout to the end of the tail. */
    fun fish(kind: Kind, w: Int): Bitmap {
        val look = LOOKS.getValue(kind)
        val h = (w * SPRITE_RATIO).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = w.toFloat(); val cy = h * 0.5f
        val half = s * look.height * 0.5f
        val noseX = s * 0.985f; val stemX = s * 0.27f
        val stem = half * 0.24f

        val body = Path().apply {
            moveTo(noseX, cy + half * 0.06f)
            cubicTo(s * (0.96f - look.snout * 0.10f), cy - half * (1f - look.snout) * 0.75f, s * 0.80f, cy - half * 1.03f, s * 0.62f, cy - half)
            cubicTo(s * 0.48f, cy - half * 0.97f, s * 0.36f, cy - half * 0.42f, stemX, cy - stem)
            lineTo(stemX, cy + stem)
            cubicTo(s * 0.36f, cy + half * 0.42f, s * 0.48f, cy + half * 0.95f, s * 0.62f, cy + half)
            cubicTo(s * 0.80f, cy + half * 1.0f, s * (0.95f - look.snout * 0.08f), cy + half * (1f - look.snout) * 0.8f, noseX, cy + half * 0.06f)
            close()
        }

        // Fins behind the body: tail, back and belly, translucent and with their rays.
        val span = s * (0.17f + look.fork * 0.35f)
        val tail = Path().apply {
            moveTo(stemX + s * 0.03f, cy - stem * 0.95f)
            cubicTo(s * 0.20f, cy - stem * 1.4f, s * 0.12f, cy - span, s * 0.02f, cy - span * 1.02f)
            quadTo(s * (0.045f + look.fork * 0.55f), cy, s * 0.02f, cy + span * 1.02f)
            cubicTo(s * 0.12f, cy + span, s * 0.20f, cy + stem * 1.4f, stemX + s * 0.03f, cy + stem * 0.95f)
            close()
        }
        val rise = s * look.dorsal
        val back = Path().apply {
            moveTo(s * 0.78f, cy - half * 0.80f)
            cubicTo(s * 0.70f, cy - half - rise * 0.95f, s * 0.50f, cy - half * 0.95f - rise, s * 0.36f, cy - half * 0.45f - rise * 0.95f)
            quadTo(s * 0.35f, cy - half * 0.5f, s * 0.33f, cy - stem * 1.1f)
            lineTo(s * 0.60f, cy)
            close()
        }
        val belly = Path().apply {
            moveTo(s * 0.60f, cy + half * 0.90f)
            cubicTo(s * 0.52f, cy + half * 0.95f + rise * 0.85f, s * 0.42f, cy + half * 0.50f + rise, s * 0.35f, cy + half * 0.35f + rise * 0.80f)
            quadTo(s * 0.35f, cy + half * 0.4f, s * 0.33f, cy + stem * 1.1f)
            lineTo(s * 0.56f, cy)
            close()
        }
        val pelvic = Path().apply {
            moveTo(s * 0.70f, cy + half * 0.90f)
            quadTo(s * 0.65f, cy + half + rise * 0.75f, s * 0.56f, cy + half + rise * 0.72f)
            quadTo(s * 0.60f, cy + half * 1.0f, s * 0.62f, cy + half * 0.85f)
            close()
        }
        val finTail = if (kind == Kind.BLUE_TANG) 0xFFFFD23F.toInt() else if (kind == Kind.GRAMMA) 0xFFFFC928.toInt() else look.fin
        fin(c, p, tail, s * 0.27f, cy, finTail, if (kind == Kind.BLUE_TANG || kind == Kind.GRAMMA) 0xFFE09A00.toInt() else look.finEdge, s, 235, 15, PI.toFloat() * 0.66f, PI.toFloat() * 1.34f)
        fin(c, p, back, s * 0.56f, cy + half * 0.4f, look.fin, look.finEdge, s, 215, 17, PI.toFloat() * 1.12f, PI.toFloat() * 1.80f)
        fin(c, p, belly, s * 0.56f, cy - half * 0.4f, look.fin, look.finEdge, s, 215, 12, PI.toFloat() * 0.40f, PI.toFloat() * 0.88f)
        fin(c, p, pelvic, s * 0.68f, cy + half * 0.7f, look.fin, look.finEdge, s, 220, 6, PI.toFloat() * 0.5f, PI.toFloat() * 0.9f)

        // The body: dark back, clear belly, as in the sea.
        c.save(); c.clipPath(body)
        p.style = Paint.Style.FILL
        p.color = -1; p.shader = LinearGradient(0f, cy - half, 0f, cy + half, look.body, floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, h.toFloat(), p); p.shader = null
        pattern(c, p, kind, s, cy, half)
        scales(c, p, s, cy, half)
        // Round: light from above, shade below and at both ends.
        p.color = -1; p.shader = RadialGradient(s * 0.66f, cy - half * 0.55f, s * 0.34f, intArrayOf(0x73FFFFFF, 0x1FFFFFFF, 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, h.toFloat(), p)
        p.color = -1; p.shader = LinearGradient(0f, cy + half * 0.15f, 0f, cy + half, 0, 0x5A04101E, Shader.TileMode.CLAMP)
        c.drawRect(0f, cy, s, h.toFloat(), p)
        p.color = -1; p.shader = LinearGradient(stemX, 0f, s * 0.44f, 0f, 0x4A04101E, 0, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s * 0.45f, h.toFloat(), p); p.shader = null
        // Gill
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.008f; p.strokeCap = Paint.Cap.ROUND; p.color = 0x55101820
        c.drawArc(RectF(s * 0.68f, cy - half * 0.50f, s * 0.80f, cy + half * 0.55f), 105f, 150f, false, p)
        c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.006f; p.color = fade(look.body[0], 150)
        c.drawPath(body, p)

        // Mouth
        p.strokeWidth = s * 0.008f; p.color = 0x99301010.toInt()
        c.drawLine(noseX - s * 0.004f, cy + half * 0.10f, noseX - s * 0.035f, cy + half * 0.19f, p)
        // Eye, wet and alive
        val ex = s * 0.865f; val ey = cy - half * (0.20f + look.snout * 0.05f); val er = s * 0.036f
        p.style = Paint.Style.FILL
        p.color = 0x66000000; c.drawCircle(ex, ey, er * 1.18f, p)
        p.color = -1; p.shader = RadialGradient(ex, ey, er, intArrayOf(0xFFFFE9B0.toInt(), 0xFFE8A93A.toInt(), 0xFF6B4310.toInt()), floatArrayOf(0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(ex, ey, er, p); p.shader = null
        p.color = 0xFF05070B.toInt(); c.drawCircle(ex, ey, er * 0.62f, p)
        p.color = 0xF2FFFFFF.toInt(); c.drawCircle(ex + er * 0.26f, ey - er * 0.32f, er * 0.24f, p)
        p.color = 0x66FFFFFF; c.drawCircle(ex - er * 0.25f, ey + er * 0.28f, er * 0.13f, p)
        return bmp
    }

    /** The fin of the side, which beats on its own over the body. Its root is at the right, in the middle. */
    fun sideFin(kind: Kind, w: Int): Bitmap {
        val look = LOOKS.getValue(kind)
        val bmp = Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888)
        val s = w.toFloat()
        val shape = Path().apply {
            moveTo(s * 0.98f, s * 0.44f); cubicTo(s * 0.70f, s * 0.18f, s * 0.22f, s * 0.24f, s * 0.05f, s * 0.44f)
            cubicTo(s * 0.10f, s * 0.70f, s * 0.55f, s * 0.86f, s * 0.98f, s * 0.56f); close()
        }
        val tone = if (kind == Kind.BLUE_TANG) 0xFF5C93FF.toInt() else look.fin
        fin(Canvas(bmp), Paint(Paint.ANTI_ALIAS_FLAG), shape, s, s * 0.5f, tone, look.finEdge, s * 2.4f, 200, 10, PI.toFloat() * 0.80f, PI.toFloat() * 1.16f)
        return bmp
    }

    private fun fin(c: Canvas, p: Paint, raw: Path, rx: Float, ry: Float, tone: Int, edge: Int, s: Float, alpha: Int, rays: Int, from: Float, to: Float) {
        // Fins have no corners.
        val shape = Path().also { out -> Paint().apply { pathEffect = android.graphics.CornerPathEffect(s * 0.045f) }.getFillPath(raw, out) }
        c.save(); c.clipPath(shape)
        p.style = Paint.Style.FILL
        p.color = -1; p.shader = RadialGradient(rx, ry, s * 0.42f, intArrayOf(fade(tone, alpha), fade(tone, (alpha * 0.86f).toInt()), fade(mix(tone, Color.WHITE, 0.35f), (alpha * 0.55f).toInt())), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(shape, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.0045f; p.color = fade(edge, 70)
        for (i in 0..rays) {
            val a = from + (to - from) * i / rays
            c.drawLine(rx, ry, rx + cos(a) * s * 0.6f, ry + sin(a) * s * 0.6f, p)
        }
        p.strokeWidth = s * 0.020f; p.color = fade(edge, 120)
        c.drawPath(shape, p)
        c.restore()
        p.style = Paint.Style.FILL
    }

    private fun scales(c: Canvas, p: Paint, s: Float, cy: Float, half: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.0035f
        val r = s * 0.021f
        var row = 0; var y = cy - half
        val o = RectF()
        while (y < cy + half) {
            var x = s * 0.27f + if (row % 2 == 0) 0f else r
            while (x < s * 0.74f) {
                o.set(x - r, y - r, x + r, y + r)
                p.color = 0x1C000000; c.drawArc(o, 100f, 160f, false, p)
                o.offset(s * 0.003f, 0f)
                p.color = 0x2EFFFFFF; c.drawArc(o, 110f, 140f, false, p)
                x += r * 2f
            }
            y += r * 0.95f; row++
        }
        p.style = Paint.Style.FILL
    }

    private fun pattern(c: Canvas, p: Paint, kind: Kind, s: Float, cy: Float, half: Float) {
        p.style = Paint.Style.FILL
        fun band(x: Float, wide: Float, bulge: Float, tone: Int) {
            val path = Path().apply {
                moveTo(s * (x - wide), cy - half * 1.1f); quadTo(s * (x - wide + bulge), cy, s * (x - wide), cy + half * 1.1f)
                lineTo(s * (x + wide), cy + half * 1.1f); quadTo(s * (x + wide + bulge), cy, s * (x + wide), cy - half * 1.1f); close()
            }
            p.color = tone; c.drawPath(path, p)
        }
        when (kind) {
            Kind.CLOWN -> for ((x, wide, bulge) in listOf(Triple(0.765f, 0.032f, -0.035f), Triple(0.545f, 0.036f, 0.075f), Triple(0.325f, 0.020f, 0f))) {
                band(x, wide + 0.011f, bulge, 0xFF1B0D06.toInt()); band(x, wide, bulge, 0xFFFDFDFD.toInt())
            }
            Kind.BLUE_TANG -> {
                p.color = 0xE6050B2E.toInt()
                c.drawPath(Path().apply {
                    moveTo(s * 0.86f, cy - half * 0.42f); cubicTo(s * 0.74f, cy - half * 1.1f, s * 0.46f, cy - half * 1.0f, s * 0.26f, cy - half * 0.30f)
                    lineTo(s * 0.26f, cy + half * 0.12f); cubicTo(s * 0.38f, cy + half * 0.05f, s * 0.44f, cy + half * 0.55f, s * 0.60f, cy + half * 0.30f)
                    cubicTo(s * 0.70f, cy + half * 0.12f, s * 0.66f, cy - half * 0.28f, s * 0.86f, cy - half * 0.42f); close()
                }, p)
                p.color = -1; p.shader = RadialGradient(s * 0.555f, cy - half * 0.08f, s * 0.085f, 0xFF3B7BFF.toInt(), 0xFF2159DA.toInt(), Shader.TileMode.CLAMP)
                c.drawOval(RectF(s * 0.475f, cy - half * 0.36f, s * 0.635f, cy + half * 0.16f), p); p.shader = null
                p.color = 0xFFFFD23F.toInt()
                c.drawPath(Path().apply { moveTo(s * 0.26f, cy - half * 0.2f); lineTo(s * 0.37f, cy); lineTo(s * 0.26f, cy + half * 0.2f); close() }, p)
            }
            Kind.YELLOW_TANG -> { p.color = 0xCCFFFFFF.toInt(); c.drawOval(RectF(s * 0.285f, cy - half * 0.05f, s * 0.345f, cy + half * 0.05f), p) }
            Kind.GRAMMA -> {
                p.color = -1; p.shader = LinearGradient(s * 0.42f, 0f, s * 0.60f, 0f, 0xFFFFC928.toInt(), 0x00FFC928, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, s * 0.62f, s, p); p.shader = null
                p.color = 0x99240A4A.toInt(); p.strokeWidth = s * 0.014f; p.style = Paint.Style.STROKE
                c.drawLine(s * 0.97f, cy - half * 0.05f, s * 0.78f, cy - half * 0.42f, p); p.style = Paint.Style.FILL
            }
            Kind.BUTTERFLY -> {
                p.color = -1; p.shader = LinearGradient(s * 0.34f, 0f, s * 0.56f, 0f, 0xFFFFB300.toInt(), 0x00FFC94A, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, s * 0.6f, s, p); p.shader = null
                band(0.865f, 0.024f, 0.0f, 0xF0151515.toInt())
                band(0.70f, 0.010f, 0.03f, 0x66B98A2B); band(0.62f, 0.010f, 0.03f, 0x66B98A2B); band(0.54f, 0.010f, 0.03f, 0x55B98A2B)
                p.color = 0xFF101418.toInt(); c.drawCircle(s * 0.42f, cy - half * 0.38f, s * 0.026f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.008f; p.color = 0xCCFFFFFF.toInt(); c.drawCircle(s * 0.42f, cy - half * 0.38f, s * 0.031f, p); p.style = Paint.Style.FILL
            }
            Kind.CHROMIS -> {
                p.color = -1; p.shader = LinearGradient(0f, cy - half * 0.35f, 0f, cy + half * 0.10f, intArrayOf(0, 0xB3E8FFFA.toInt(), 0), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, cy - half * 0.35f, s, cy + half * 0.10f, p); p.shader = null
            }
        }
    }

    // The place -------------------------------------------------------------------------------------------------------

    /** Water, far rocks, sand, rocks and corals: all that stays still. */
    fun reef(w: Int, h: Int, life: AquariumLife): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val fw = w.toFloat(); val fh = h.toFloat(); val u = life.unit
        val r = Random(7)
        p.color = -1; p.shader = LinearGradient(0f, 0f, 0f, fh, intArrayOf(0xFF4CC3E0.toInt(), 0xFF1688B8.toInt(), 0xFF0A4F80.toInt(), 0xFF063057.toInt()), floatArrayOf(0f, 0.28f, 0.70f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, fw, fh, p)
        p.color = -1; p.shader = RadialGradient(fw * 0.42f, -fh * 0.10f, fw * 0.55f, intArrayOf(0x8CE6FBFF.toInt(), 0x26BFEFFF, 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, fw, fh, p); p.shader = null

        // Three ranges of rock lost in the blue, the farther the paler.
        for (k in 0..2) {
            val base = life.sand(0f) + fh * 0.03f; val tall = fh * (0.30f - k * 0.065f)
            val ph = r.nextFloat() * 6f
            val range = Path().apply {
                moveTo(0f, fh)
                var x = 0f
                while (x <= fw) {
                    val t = x / fw
                    val y = (0.45f + 0.30f * sin(t * (5f + k * 2f) + ph) + 0.16f * sin(t * (13f + k * 5f) + ph * 2f) + 0.07f * sin(t * 41f + ph * 3f)).coerceAtLeast(0f)
                    lineTo(x, base - tall * y); x += fw / 160f
                }
                lineTo(fw, fh); close()
            }
            p.color = -1; p.shader = LinearGradient(0f, base - tall, 0f, base, intArrayOf(fade(mix(0xFF1B7FAE.toInt(), 0xFF0A3F66.toInt(), k * 0.45f), 190), fade(mix(0xFF135F8E.toInt(), 0xFF072F50.toInt(), k * 0.45f), 235)), null, Shader.TileMode.CLAMP)
            c.drawPath(range, p); p.shader = null
        }

        // Sand, with ripples and grains.
        val ground = Path().apply {
            moveTo(0f, fh); var x = 0f
            while (x <= fw) { lineTo(x, life.sand(x)); x += fw / 120f }
            lineTo(fw, life.sand(fw)); lineTo(fw, fh); close()
        }
        val top = life.sand(fw * 0.5f)
        p.color = -1; p.shader = LinearGradient(0f, top - fh * 0.02f, 0f, fh, intArrayOf(0xFF8FB7AE.toInt(), 0xFFD9C595.toInt(), 0xFFB9975A.toInt(), 0xFF7E6238.toInt()), floatArrayOf(0f, 0.25f, 0.68f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(ground, p); p.shader = null
        c.save(); c.clipPath(ground)
        p.style = Paint.Style.STROKE
        for (k in 0..8) {
            val y0 = top + (fh - top) * (0.12f + k * 0.11f); val ph = r.nextFloat() * 6f
            for ((shift, tone) in listOf(0f to 0x1F3B2A10, 0.004f to 0x2EFFF3CF)) {
                p.color = tone; p.strokeWidth = u * (0.002f + k * 0.0007f)
                c.drawPath(Path().apply {
                    var x = 0f; moveTo(0f, y0)
                    while (x <= fw) { lineTo(x, y0 + fh * shift + sin(x / fw * (22f - k) + ph) * fh * 0.006f + sin(x / fw * 61f + ph) * fh * 0.002f); x += fw / 200f }
                }, p)
            }
        }
        p.style = Paint.Style.FILL
        repeat((w * (h - top.toInt()) / 260).coerceIn(300, 5000)) {
            val y = top + r.nextFloat() * (fh - top)
            p.color = if (r.nextBoolean()) 0x33FFFFFF else 0x33281B08
            c.drawCircle(r.nextFloat() * fw, y, u * (0.0007f + r.nextFloat() * 0.0013f), p)
        }
        c.restore()

        // Rocks: the clownfish's, the big one with the cave, and a small one.
        rock(c, p, fw * 0.24f, life.sand(fw * 0.24f) + fh * 0.03f, u * 0.13f, fh * 0.055f, 11)
        rock(c, p, fw * 0.12f, life.sand(fw * 0.12f) + fh * 0.03f, u * 0.13f, fh * 0.13f, 3)
        rock(c, p, fw * 0.77f, life.sand(fw * 0.77f) + fh * 0.035f, u * 0.31f, fh * 0.21f, 5)
        rock(c, p, fw * 0.90f, life.sand(fw * 0.90f) + fh * 0.04f, u * 0.17f, fh * 0.16f, 9)
        rock(c, p, fw * 0.48f, life.sand(fw * 0.48f) + fh * 0.03f, u * 0.07f, fh * 0.05f, 21)
        // The mouth of the cave
        val cx = life.caveX; val cy = life.caveY + fh * 0.012f; val cr = u * 0.072f
        c.save(); c.clipRect(0f, 0f, fw, life.sand(cx) + fh * 0.012f)
        p.color = -1; p.shader = RadialGradient(cx, cy, cr * 1.15f, intArrayOf(0xFF02070F.toInt(), 0xF2030B18.toInt(), 0), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
        c.drawOval(RectF(cx - cr * 1.2f, cy - cr * 0.85f, cx + cr * 1.2f, cy + cr * 0.85f), p); p.shader = null; c.restore()

        branch(c, p, fw * 0.655f, life.sand(fw * 0.655f) - fh * 0.05f, u * 0.075f, -1.57f, u * 0.017f, 0, 0xFFE8467C.toInt(), Random(4))
        branch(c, p, fw * 0.88f, life.sand(fw * 0.88f) - fh * 0.115f, u * 0.060f, -1.45f, u * 0.012f, 0, 0xFFFF9D4D.toInt(), Random(8))
        branch(c, p, fw * 0.085f, life.sand(fw * 0.085f) - fh * 0.075f, u * 0.055f, -1.7f, u * 0.011f, 0, 0xFFB06BFF.toInt(), Random(6))
        tubes(c, p, fw * 0.945f, life.sand(fw * 0.945f) + fh * 0.02f, u, 0xFFFFC94A.toInt(), Random(12))
        tubes(c, p, fw * 0.165f, life.sand(fw * 0.165f) + fh * 0.015f, u * 0.75f, 0xFF4FD8C8.toInt(), Random(15))
        brain(c, p, fw * 0.545f, life.sand(fw * 0.545f) + fh * 0.03f, u * 0.060f, 0xFF6FBF5E.toInt())
        brain(c, p, fw * 0.60f, life.sand(fw * 0.60f) + fh * 0.045f, u * 0.036f, 0xFFD8609A.toInt())
        shell(c, p, fw * 0.38f, fh * 0.955f, u * 0.022f); star(c, p, fw * 0.445f, fh * 0.935f, u * 0.024f)
        return bmp
    }

    private fun rock(c: Canvas, p: Paint, x: Float, foot: Float, wide: Float, tall: Float, seed: Int) {
        val r = Random(seed)
        val n = 26
        val rough = FloatArray(n + 1) { 0.86f + r.nextFloat() * 0.24f }
        val shape = Path().apply {
            moveTo(x - wide * 1.04f, foot)
            for (i in 0..n) {
                val a = PI.toFloat() * (1f + i.toFloat() / n)
                lineTo(x + cos(a) * wide * rough[i], foot + sin(a) * tall * rough[i])
            }
            lineTo(x + wide * 1.04f, foot); close()
        }
        p.color = 0x55041018; c.drawOval(RectF(x - wide * 1.2f, foot - tall * 0.10f, x + wide * 1.2f, foot + tall * 0.10f + wide * 0.05f), p)
        c.save(); c.clipPath(shape)
        p.color = -1; p.shader = LinearGradient(x - wide * 0.4f, foot - tall, x + wide * 0.5f, foot, intArrayOf(0xFF8C94A0.toInt(), 0xFF565E70.toInt(), 0xFF252B3B.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(x - wide * 1.3f, foot - tall * 1.3f, x + wide * 1.3f, foot, p); p.shader = null
        // Lumps with their light and their shade, holes, and life stuck to it.
        repeat(70) {
            val bx = x + (r.nextFloat() - 0.5f) * wide * 2.1f; val by = foot - r.nextFloat() * tall * 1.05f; val br = wide * (0.05f + r.nextFloat() * 0.13f)
            p.color = -1; p.shader = RadialGradient(bx - br * 0.35f, by - br * 0.45f, br, intArrayOf(0x3DDDE8F2, 0x14808FA5, 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(bx, by, br, p)
            p.color = -1; p.shader = RadialGradient(bx + br * 0.7f, by + br * 0.8f, br, 0x3D060A14, 0, Shader.TileMode.CLAMP)
            c.drawCircle(bx + br * 0.7f, by + br * 0.8f, br, p)
        }
        p.shader = null
        val lichen = intArrayOf(0x59B4508C, 0x594C9A6A, 0x59C77B3A, 0x4D8E6BD0)
        repeat(26) {
            p.color = lichen[r.nextInt(lichen.size)]
            val bx = x + (r.nextFloat() - 0.5f) * wide * 1.9f; val by = foot - (0.35f + r.nextFloat() * 0.7f) * tall
            repeat(7) { c.drawCircle(bx + (r.nextFloat() - 0.5f) * wide * 0.13f, by + (r.nextFloat() - 0.5f) * wide * 0.08f, wide * (0.008f + r.nextFloat() * 0.022f), p) }
        }
        repeat(18) { p.color = 0x73060A12; c.drawCircle(x + (r.nextFloat() - 0.5f) * wide * 1.8f, foot - r.nextFloat() * tall * 0.9f, wide * (0.010f + r.nextFloat() * 0.018f), p) }
        p.color = -1; p.shader = LinearGradient(0f, foot - tall * 0.35f, 0f, foot, 0, 0x8C050B16.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(x - wide * 1.3f, foot - tall * 0.35f, x + wide * 1.3f, foot, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = wide * 0.022f; p.color = 0x40DFF6FF; c.drawPath(shape, p); p.style = Paint.Style.FILL
        c.restore()
        mound(c, p, x, foot + wide * 0.02f, wide * 1.30f, wide * 0.075f + tall * 0.03f)
    }

    /** Sand gathered at the foot of a rock: it does not end in a line. */
    private fun mound(c: Canvas, p: Paint, x: Float, foot: Float, wide: Float, high: Float) {
        c.save(); c.translate(x, foot); c.scale(1f, high / wide)
        p.color = -1; p.shader = RadialGradient(0f, 0f, wide, intArrayOf(0xFFC8B384.toInt(), 0xE6C2AC7B.toInt(), 0x00B9A06C), floatArrayOf(0f, 0.80f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, wide, p); p.shader = null
        c.restore()
    }

    /** A leaf or an arm, standing, to be bent on a net: root below, tip above. */
    fun leaf(dark: Int, light: Int, w: Int, h: Int, tip: Int = 0): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val fw = w.toFloat(); val fh = h.toFloat()
        if (tip != 0) {
            val r = fw * 0.34f
            p.shader = LinearGradient(fw / 2 - r, 0f, fw / 2 + r, 0f, intArrayOf(dark, light, mix(light, Color.WHITE, 0.35f), light, dark), floatArrayOf(0f, 0.25f, 0.42f, 0.7f, 1f), Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(fw / 2 - r, fw * 0.3f, fw / 2 + r, fh), r, r, p); p.shader = null
            p.color = -1; p.shader = RadialGradient(fw * 0.42f, fw * 0.40f, fw * 0.6f, tip, mix(tip, dark, 0.45f), Shader.TileMode.CLAMP)
            c.drawCircle(fw / 2, fw * 0.5f, fw * 0.47f, p)
            return bmp
        }
        val whole = Path().apply { moveTo(fw * 0.28f, fh); cubicTo(0f, fh * 0.70f, fw * 0.02f, fh * 0.35f, fw * 0.5f, 0f); cubicTo(fw * 0.98f, fh * 0.35f, fw, fh * 0.70f, fw * 0.72f, fh); close() }
        c.clipPath(whole)
        p.shader = LinearGradient(0f, fh, 0f, 0f, intArrayOf(mix(dark, 0xFF02100C.toInt(), 0.45f), dark, mix(dark, light, 0.55f)), null, Shader.TileMode.CLAMP); c.drawPath(whole, p)
        p.shader = LinearGradient(fw * 0.5f, 0f, fw, 0f, light, mix(light, dark, 0.45f), Shader.TileMode.CLAMP)
        c.drawPath(Path().apply { moveTo(fw * 0.5f, fh); lineTo(fw * 0.5f, 0f); cubicTo(fw * 0.98f, fh * 0.35f, fw, fh * 0.70f, fw * 0.72f, fh); close() }, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = fw * 0.05f; p.color = fade(mix(light, Color.WHITE, 0.4f), 150); c.drawLine(fw / 2, fh, fw / 2, fh * 0.03f, p)
        p.strokeWidth = fw * 0.025f; p.color = fade(dark, 110)
        for (k in 1..14) { val y = fh * k / 15f; c.drawLine(fw / 2, y, 0f, y - fw * 0.9f, p); c.drawLine(fw / 2, y, fw, y - fw * 0.9f, p) }
        return bmp
    }

    private fun branch(c: Canvas, p: Paint, x: Float, y: Float, long: Float, angle: Float, thick: Float, depth: Int, tone: Int, r: Random) {
        val ex = x + cos(angle) * long; val ey = y + sin(angle) * long
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = thick; p.color = mix(tone, 0xFF14081E.toInt(), 0.45f); c.drawLine(x, y, ex, ey, p)
        p.strokeWidth = thick * 0.66f; p.color = mix(tone, 0xFF14081E.toInt(), 0.08f); c.drawLine(x - thick * 0.10f, y, ex - thick * 0.10f, ey, p)
        p.strokeWidth = thick * 0.20f; p.color = fade(mix(tone, Color.WHITE, 0.55f), 170); c.drawLine(x - thick * 0.22f, y, ex - thick * 0.22f, ey, p)
        p.style = Paint.Style.FILL
        if (depth >= 4) { p.color = mix(tone, Color.WHITE, 0.6f); c.drawCircle(ex, ey, thick * 0.55f, p); return }
        val n = if (depth == 0) 4 else 2 + if (r.nextFloat() < 0.35f) 1 else 0
        for (i in 0 until n) branch(c, p, ex, ey, long * (0.62f + r.nextFloat() * 0.22f), angle + (i - (n - 1) / 2f) * 0.52f + (r.nextFloat() - 0.5f) * 0.25f, thick * 0.74f, depth + 1, tone, r)
    }

    private fun tubes(c: Canvas, p: Paint, x: Float, y: Float, u: Float, tone: Int, r: Random) {
        for (i in 0 until 6) {
            val tx = x + (i - 2.5f) * u * 0.019f; val tall = u * (0.050f + r.nextFloat() * 0.075f); val tw = u * (0.010f + r.nextFloat() * 0.005f)
            p.color = -1; p.shader = LinearGradient(tx - tw, 0f, tx + tw, 0f, intArrayOf(mix(tone, Color.WHITE, 0.25f), tone, mix(tone, 0xFF0A1020.toInt(), 0.6f)), null, Shader.TileMode.CLAMP)
            c.drawRoundRect(RectF(tx - tw, y - tall, tx + tw, y + tw), tw, tw, p); p.shader = null
            p.color = mix(tone, Color.WHITE, 0.45f); c.drawOval(RectF(tx - tw, y - tall - tw * 0.45f, tx + tw, y - tall + tw * 0.75f), p)
            p.color = mix(tone, 0xFF05080F.toInt(), 0.85f); c.drawOval(RectF(tx - tw * 0.66f, y - tall - tw * 0.18f, tx + tw * 0.66f, y - tall + tw * 0.50f), p)
        }
    }

    private fun brain(c: Canvas, p: Paint, x: Float, y: Float, rad: Float, tone: Int) {
        val dome = Path().apply { addArc(RectF(x - rad, y - rad * 0.95f, x + rad, y + rad * 0.95f), 180f, 180f); close() }
        c.save(); c.clipPath(dome)
        p.color = -1; p.shader = RadialGradient(x - rad * 0.3f, y - rad * 0.65f, rad * 1.3f, intArrayOf(mix(tone, Color.WHITE, 0.4f), tone, mix(tone, 0xFF061018.toInt(), 0.65f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(x - rad, y - rad, x + rad, y, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.040f; p.color = 0x59081408
        for (k in 1..9) c.drawPath(Path().apply {
            val rr = rad * k * 0.115f; var a = PI.toFloat()
            while (a <= 2f * PI.toFloat() + 0.02f) { val q = rr + sin(a * 13f + k * 1.7f) * rad * 0.035f; val px = x + cos(a) * q; val py = y + sin(a) * q * 0.95f; if (a < PI.toFloat() + 0.01f) moveTo(px, py) else lineTo(px, py); a += 0.05f }
        }, p)
        p.style = Paint.Style.FILL
        c.restore()
    }

    private fun shell(c: Canvas, p: Paint, x: Float, y: Float, rad: Float) {
        p.color = 0x44201404; c.drawOval(RectF(x - rad * 1.1f, y - rad * 0.12f, x + rad * 1.1f, y + rad * 0.28f), p)
        val fan = Path().apply { moveTo(x, y); for (i in 0..12) { val a = PI.toFloat() * (1.08f + 0.84f * i / 12f); val q = rad * if (i % 2 == 0) 1f else 0.93f; lineTo(x + cos(a) * q, y + sin(a) * q) }; close() }
        p.color = -1; p.shader = RadialGradient(x, y, rad, intArrayOf(0xFFF7B9A5.toInt(), 0xFFFFE9DC.toInt(), 0xFFE79F88.toInt()), floatArrayOf(0.1f, 0.65f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(fan, p); p.shader = null
        p.color = 0x66A25A44; p.strokeWidth = rad * 0.035f
        for (i in 1..11) { val a = PI.toFloat() * (1.08f + 0.84f * i / 12f); c.drawLine(x, y, x + cos(a) * rad * 0.94f, y + sin(a) * rad * 0.94f, p) }
    }

    private fun star(c: Canvas, p: Paint, x: Float, y: Float, rad: Float) {
        val shape = Path().apply { for (i in 0..9) { val a = 0.3f + PI.toFloat() * i / 5f; val q = if (i % 2 == 0) rad else rad * 0.42f; val px = x + cos(a) * q; val py = y + sin(a) * q * 0.55f; if (i == 0) moveTo(px, py) else lineTo(px, py) }; close() }
        c.save(); c.translate(rad * 0.08f, rad * 0.12f); p.color = 0x44201404; c.drawPath(shape, p); c.restore()
        p.style = Paint.Style.FILL_AND_STROKE; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = rad * 0.16f
        p.color = -1; p.shader = RadialGradient(x, y - rad * 0.1f, rad, 0xFFFF9A5C.toInt(), 0xFFD1491F.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(shape, p); p.shader = null; p.style = Paint.Style.FILL
        p.color = 0x80FFE3C8.toInt()
        for (i in 0..4) { val a = 0.3f + PI.toFloat() * i * 0.4f; for (k in 1..4) c.drawCircle(x + cos(a) * rad * 0.2f * k, y + sin(a) * rad * 0.11f * k, rad * 0.03f, p) }
    }

    /** The net of light that the waves draw on the sand; it repeats without a seam. */
    fun caustics(n: Int = 256): Bitmap {
        val px = IntArray(n * n); val r = Random(3); val cells = 26
        val cx = FloatArray(cells) { r.nextFloat() * n }; val cy = FloatArray(cells) { r.nextFloat() * n }
        for (y in 0 until n) for (x in 0 until n) {
            var a = Float.MAX_VALUE; var b = Float.MAX_VALUE
            val wx = x + sin(y * 2f * PI.toFloat() * 3f / n) * 5f; val wy = y + sin(x * 2f * PI.toFloat() * 2f / n) * 5f
            for (i in 0 until cells) {
                var dx = kotlin.math.abs(wx - cx[i]); if (dx > n / 2) dx = n - dx
                var dy = kotlin.math.abs(wy - cy[i]); if (dy > n / 2) dy = n - dy
                val d = dx * dx + dy * dy
                if (d < a) { b = a; a = d } else if (d < b) b = d
            }
            val edge = kotlin.math.sqrt(b) - kotlin.math.sqrt(a)
            val light = (1f - edge / (n * 0.075f)).coerceIn(0f, 1f).pow(2.4f)
            px[y * n + x] = ((light * 255).toInt() shl 24) or 0xEFFFFF
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    }

    /** A shaft of sun, with soft edges. */
    fun ray(): Bitmap {
        val w = 96; val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint()
        p.color = -1; p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(0x00E8FBFF, 0x59E8FBFF, 0xA6F4FEFF.toInt(), 0x4DE8FBFF, 0x00E8FBFF), floatArrayOf(0f, 0.3f, 0.52f, 0.75f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        p.color = -1; p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(-1, 0x80FFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        return bmp
    }

    fun bubble(n: Int = 96): Bitmap {
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); val p = Paint(Paint.ANTI_ALIAS_FLAG); val r = n * 0.46f; val m = n / 2f
        p.color = -1; p.shader = RadialGradient(m, m, r, intArrayOf(0x0DFFFFFF, 0x1FD9F7FF, 0x8CE4FAFF.toInt(), 0xD9FFFFFF.toInt()), floatArrayOf(0f, 0.68f, 0.93f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(m, m, r, p); p.shader = null
        p.maskFilter = BlurMaskFilter(n * 0.02f, BlurMaskFilter.Blur.NORMAL)
        p.color = 0xE6FFFFFF.toInt(); c.drawOval(RectF(n * 0.24f, n * 0.20f, n * 0.44f, n * 0.33f), p)
        p.color = 0x80FFFFFF.toInt(); c.drawCircle(n * 0.70f, n * 0.73f, n * 0.035f, p)
        return bmp
    }

    /** A soft spot: the shadow of the fish and the motes in the water. */
    fun spot(tone: Int, n: Int = 64): Bitmap {
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val p = Paint().apply { shader = RadialGradient(n / 2f, n / 2f, n / 2f, intArrayOf(tone, fade(tone, Color.alpha(tone) / 2), fade(tone, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP) }
        Canvas(bmp).drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
        return bmp
    }

    fun spriteWidth(size: Float) = max(96, (size * 2.1f).toInt()).coerceAtMost(520)
}
