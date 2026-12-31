package com.headqlink.unit.extended.plus

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.andrerinas.openheadunit.R
import com.headqlink.unit.extended.plus.AquariumLife.Kind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The aquarium of **Qonecta Unit+ › Games**. Who the fish are and what they do is in [AquariumLife]; what is painted once, in [AquariumArt].
 * Here it is put together and moved: tap the water to feed them, tap a fish to startle it, rest a finger on the glass and the bold ones come.
 * It stops at once with [setActive] (false), so it costs nothing out of sight.
 */
class AquariumGameView(context: Context) : View(context) {

    private class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)
    private class Plant(val x: Float, val y: Float, val tall: Float, val wide: Float, val phase: Float, val dark: Int, val light: Int, val near: Boolean)

    private val life = AquariumLife()
    private val rnd = Random(System.nanoTime())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val box = RectF()
    private val matrixA = Matrix()

    private var reef: Bitmap? = null
    private var sprites = HashMap<Kind, Bitmap>()
    private var sideFins = HashMap<Kind, Bitmap>()
    private val net by lazy { BitmapShader(AquariumArt.caustics(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val ray by lazy { AquariumArt.ray() }
    private val bubbleArt by lazy { AquariumArt.bubble() }
    private val shade by lazy { AquariumArt.spot(0x66041020) }
    private val mote by lazy { AquariumArt.spot(0x99E8FBFF.toInt(), 24) }
    private val leaves = HashMap<Int, Bitmap>()
    private val leafMesh = FloatArray((LEAF + 1) * 4)
    private val armNear by lazy { AquariumArt.leaf(0xFF9A4C7A.toInt(), 0xFFF0A6C8.toInt(), 40, 160, 0xFFFFE6F1.toInt()) }
    private val armFar by lazy { AquariumArt.leaf(0xFF6E3458.toInt(), 0xFFC97AA3.toInt(), 40, 160, 0xFFF2C6DC.toInt()) }
    private var vignette: Shader? = null
    private val bubbles = ArrayList<Bubble>()
    private var plants = emptyList<Plant>()
    private var motes = FloatArray(0)
    private var arms = emptyList<FloatArray>()
    private val mesh = FloatArray((COLS + 1) * (ROWS + 1) * 2)
    private val order = ArrayList<AquariumLife.Fish>()

    private var active = false
    private var last = 0L
    private var nextBubble = 0f
    private var downAt = 0L
    private var held = false

    var onStatusChanged: ((String) -> Unit)? = null

    fun setActive(on: Boolean) {
        active = on
        if (on) { last = System.nanoTime(); postInvalidateOnAnimation() } else life.hold(0f, 0f, false)
    }

    fun addExtraFish() {
        if (life.fish.size < MAX_FISH && width > 0 && height > 0) { life.add(); status(); invalidate() }
    }

    fun resetTank() {
        life.clear(); bubbles.clear()
        if (width > 0 && height > 0) repeat(START_FISH) { life.add() }
        status(); invalidate()
    }

    private fun status() { onStatusChanged?.invoke(context.getString(R.string.qz_aq_status, life.fish.size.toString())) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        life.size(w.toFloat(), h.toFloat())
        val u = life.unit
        reef = AquariumArt.reef(w, h, life)
        sprites.clear(); sideFins.clear()
        vignette = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0x33FFFFFF, 0, 0, 0x59020A16), floatArrayOf(0f, 0.04f, 0.70f, 1f), Shader.TileMode.CLAMP)

        val r = Random(29)
        fun tuft(cx: Float, n: Int, tall: Float, dark: Int, light: Int, near: Boolean) = List(n) {
            val x = w * cx + (r.nextFloat() - 0.5f) * u * 0.11f
            Plant(x, if (near) h * 1.02f else life.sand(x) + h * (0.01f + r.nextFloat() * 0.03f), h * tall * (0.55f + r.nextFloat() * 0.55f), u * (0.007f + r.nextFloat() * 0.006f) * if (near) 1.7f else 1f, r.nextFloat() * 6.28f, dark, light, near)
        }
        plants = tuft(0.035f, 9, 0.50f, 0xFF0C5B3F.toInt(), 0xFF4FC27A.toInt(), false) + tuft(0.33f, 6, 0.26f, 0xFF6B1F3A.toInt(), 0xFFE0637F.toInt(), false) +
            tuft(0.42f, 7, 0.36f, 0xFF16663A.toInt(), 0xFF8ED65A.toInt(), false) + tuft(0.985f, 8, 0.56f, 0xFF0C5B3F.toInt(), 0xFF46B98A.toInt(), false) +
            tuft(0.0f, 4, 0.34f, 0xFF04261F.toInt(), 0xFF0E5A45.toInt(), true) + tuft(1.0f, 3, 0.26f, 0xFF04261F.toInt(), 0xFF0E5A45.toInt(), true)
        // The anemone: a cushion of arms, in rows.
        arms = List(46) { val t = r.nextFloat() * 2f - 1f; floatArrayOf(t, r.nextFloat(), r.nextFloat() * 6.28f, 0.75f + r.nextFloat() * 0.45f) }.sortedBy { it[1] }
        motes = FloatArray(44 * 4) { r.nextFloat() }
        bubbles.clear()
        if (life.fish.isEmpty()) { repeat(START_FISH) { life.add() }; status() }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        active = false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downAt = event.eventTime; held = false; life.tap(event.x, event.y); parent?.requestDisallowInterceptTouchEvent(false) }
            MotionEvent.ACTION_MOVE -> if (event.eventTime - downAt > HOLD_MS) { held = true; life.hold(event.x, event.y, true) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { held = false; downAt = 0L; life.hold(0f, 0f, false) }
        }
        touchX = event.x; touchY = event.y
        invalidate()
        return true
    }
    private var touchX = 0f
    private var touchY = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val back = reef ?: return
        val now = System.nanoTime()
        val dt = if (last > 0L) ((now - last) / 1e9f).coerceIn(0.002f, 0.05f) else 0.016f
        last = now
        if (active) {
            if (downAt > 0L && !held && android.os.SystemClock.uptimeMillis() - downAt > HOLD_MS) { held = true; life.hold(touchX, touchY, true) }
            life.step(dt); blow(dt, w, h)
        }
        val t = life.time; val u = life.unit

        paint.alpha = 255
        canvas.drawBitmap(back, 0f, 0f, paint)
        rays(canvas, w, h, t)
        light(canvas, u, t)
        for (p in plants) if (!p.near) plant(canvas, p, t)

        order.clear(); order.addAll(life.fish); order.sortBy { it.near }
        for (f in order) shadow(canvas, f, h)
        var anemone = false
        for (f in order) {
            // Half of the arms, in front of those that are farther back: the clownfish is among them.
            if (!anemone && f.near > 0.5f) { anemone(canvas, u, t); anemone = true }
            fish(canvas, f)
        }
        if (!anemone) anemone(canvas, u, t)

        for (p in life.food) {
            val s = u * 0.0042f * (0.8f + p.near * 0.5f)
            canvas.save(); canvas.translate(p.x, p.y); canvas.rotate(p.seed * 57f + sin(p.age * 3f + p.seed) * 40f)
            canvas.scale(1f, 0.45f + 0.5f * kotlin.math.abs(cos(p.age * 2.4f + p.seed)))
            paint.color = 0xFF9C4A16.toInt(); canvas.drawCircle(0f, s * 0.25f, s, paint)
            paint.color = 0xFFFFB347.toInt(); canvas.drawCircle(0f, 0f, s * 0.92f, paint)
            canvas.restore()
        }
        paint.alpha = 255
        for (b in bubbles) { box.set(b.x - b.r, b.y - b.r, b.x + b.r, b.y + b.r); canvas.drawBitmap(bubbleArt, null, box, paint) }
        dust(canvas, w, h, u, t)
        for (p in plants) if (p.near) plant(canvas, p, t)
        paint.shader = vignette; paint.alpha = 255
        canvas.drawRect(0f, 0f, w, h, paint); paint.shader = null

        if (active) postInvalidateOnAnimation()
    }

    /** From the cave and from the small rock, in strings, as they come out of a real one. */
    private fun blow(dt: Float, w: Float, h: Float) {
        nextBubble -= dt
        if (nextBubble <= 0f && bubbles.size < 46) {
            val from = if (rnd.nextFloat() < 0.6f) life.caveX + life.unit * 0.05f else w * 0.48f
            repeat(1 + rnd.nextInt(3)) {
                bubbles.add(Bubble(from + (rnd.nextFloat() - 0.5f) * life.unit * 0.02f, life.sand(from) - h * 0.02f + it * life.unit * 0.02f, life.unit * (0.004f + rnd.nextFloat() * rnd.nextFloat() * 0.013f), h * (0.10f + rnd.nextFloat() * 0.05f), rnd.nextFloat() * 6.28f))
            }
            nextBubble = if (rnd.nextFloat() < 0.7f) 0.12f + rnd.nextFloat() * 0.3f else 1.6f + rnd.nextFloat() * 2.6f
        }
        val i = bubbles.iterator()
        while (i.hasNext()) {
            val b = i.next()
            b.y -= (b.speed + b.r * 5f) * dt
            b.x += sin(life.time * 3.4f + b.phase) * b.r * 1.6f * dt
            if (b.y < b.r) i.remove()
        }
    }

    private fun rays(c: Canvas, w: Float, h: Float, t: Float) {
        for (i in 0..5) {
            val x = w * (0.02f + i * 0.17f) + sin(t * 0.13f + i * 1.9f) * w * 0.035f
            val wide = w * (0.07f + 0.035f * sin(t * 0.21f + i * 2.3f))
            glow.alpha = (58 + 42 * sin(t * 0.37f + i * 1.3f)).toInt()
            c.save(); c.translate(x, -h * 0.03f); c.rotate(-13f + i * 1.6f)
            box.set(-wide / 2f, 0f, wide / 2f, h * 1.02f)
            c.drawBitmap(ray, null, box, glow); c.restore()
        }
    }

    /** Two nets of light crossing over the sand and the rocks. */
    private fun light(c: Canvas, u: Float, t: Float) {
        glow.shader = net
        for (k in 0..1) {
            val s = u / 900f * (1.15f + k * 0.5f)
            matrixA.setScale(s * 1.7f, s * 0.62f)
            matrixA.postTranslate((if (k == 0) t * 14f else -t * 11f) * u / 900f, sin(t * 0.4f + k * 2f) * u * 0.012f)
            net.setLocalMatrix(matrixA)
            glow.alpha = if (k == 0) 62 else 46
            c.drawRect(0f, height * 0.884f, width.toFloat(), height.toFloat(), glow)
        }
        glow.shader = null
    }

    /** The leaves of a plant and the arms of the anemone are one picture each, bent on a net: a curve costs nothing that way. */
    private fun bend(c: Canvas, art: Bitmap, x: Float, y: Float, tall: Float, wide: Float, lean: (Float) -> Float) {
        var i = 0
        for (r in 0..LEAF) {
            val up = 1f - r.toFloat() / LEAF
            val cx = x + lean(up); val cy = y - tall * up
            // Across the leaf, not just sideways: it does not get thinner as it bends.
            val slope = (lean(up + 0.02f) - lean(up - 0.02f)) / (tall * 0.04f)
            val n = 1f / kotlin.math.sqrt(1f + slope * slope)
            leafMesh[i++] = cx - wide * n; leafMesh[i++] = cy - wide * slope * n
            leafMesh[i++] = cx + wide * n; leafMesh[i++] = cy + wide * slope * n
        }
        c.drawBitmapMesh(art, 1, LEAF, leafMesh, 0, null, 0, paint)
    }

    private fun plant(c: Canvas, p: Plant, t: Float) {
        val art = leaves.getOrPut(p.dark) { AquariumArt.leaf(p.dark, p.light, 48, 512) }
        val sway = p.tall * (0.10f * sin(t * 0.8f + p.phase) + 0.05f * sin(t * 1.7f + p.phase * 2f)); val set = p.tall * 0.12f * sin(p.phase * 3f)
        bend(c, art, p.x, p.y, p.tall, p.wide * 1.25f) { up -> (sway + set) * up * up + p.wide * 1.2f * up * sin(up * 5f + p.phase - t * 1.3f) }
    }

    private fun anemone(c: Canvas, u: Float, t: Float) {
        val y = life.anemoneY - u * 0.012f
        for (a in arms) {
            val long = u * 0.074f * a[3] * (1.12f - 0.40f * a[0] * a[0])
            val lean = long * (a[0] * 0.62f + 0.20f * sin(t * 1.1f + a[2]) + 0.09f * sin(t * 2.3f + a[2] * 2f))
            bend(c, if (a[1] > 0.5f) armNear else armFar, life.anemoneX + a[0] * u * 0.062f, y + a[1] * u * 0.022f, long, u * 0.0085f) { up -> lean * up * up }
        }
    }

    private fun shadow(c: Canvas, f: AquariumLife.Fish, h: Float) {
        val floor = life.sand(f.x) + h * (0.02f + 0.07f * f.near)
        val up = ((floor - f.y) / (h * 0.5f)).coerceIn(0f, 1f)
        val s = f.size * (0.7f + 0.5f * up) * (0.35f + 0.65f * kotlin.math.abs(cos(f.yaw)))
        paint.alpha = (150 * (1f - up)).toInt()
        if (paint.alpha > 6) { box.set(f.x - s, floor - s * 0.14f, f.x + s, floor + s * 0.14f); c.drawBitmap(shade, null, box, paint) }
        paint.alpha = 255
    }

    /**
     * The picture of the fish on a net of [COLS] columns that is bent as a fish is: the wave runs down the body and grows towards the tail,
     * and as it is seen from the side, what comes and goes is depth. That is also how it turns: around, not flipping like a card.
     */
    private fun fish(c: Canvas, f: AquariumLife.Fish) {
        val depth = 0.78f + 0.34f * f.near
        val long = f.size * 1.9f * depth
        val art = sprites.getOrPut(f.kind) { AquariumArt.fish(f.kind, AquariumArt.spriteWidth(life.unit * 0.062f * f.kind.scale * 1.14f * 1.12f)) }
        val tall = long * AquariumArt.SPRITE_RATIO
        val cosY = cos(f.yaw); val sinY = sin(f.yaw)
        val amp = long * (0.018f + 0.075f * f.effort)
        var i = 0
        var finX = 0f; var finLat = 0f
        for (r in 0..ROWS) {
            for (k in 0..COLS) {
                val a = k.toFloat() / COLS                   // 0 at the tail, 1 at the snout
                val back = 1f - a
                val lat = amp * (0.12f + back * back * 1.25f) * sin(f.beat - back * 4.2f) + f.bend * long * 0.42f * (back - 0.35f) * (back - 0.35f)
                val along = (a - 0.56f) * long * (1f - 0.10f * f.effort * back)
                val x = along * cosY - lat * sinY
                val z = along * sinY + lat * cosY
                val persp = 1f + z / (long * 3.4f)
                // Never as thin as paper when it looks at you.
                val thick = (a - 0.56f) * long * 0.16f * sinY * sinY
                mesh[i++] = x * persp + thick
                mesh[i++] = (r.toFloat() / ROWS - 0.5f) * tall * persp
                if (r == 0 && k == FIN_COL) { finX = x * persp; finLat = persp }
            }
        }
        c.save()
        c.translate(f.x, f.y)
        c.rotate(Math.toDegrees(f.pitch.toDouble()).toFloat() * if (cosY >= 0f) 1f else -1f)
        if (f.mouth > 0f) c.scale(1f + 0.03f * sin(f.mouth * PI.toFloat()), 1f)
        paint.alpha = 255
        c.drawBitmapMesh(art, COLS, ROWS, mesh, 0, null, 0, paint)
        // The fin of the side brakes and steers: it opens more when it goes slowly.
        if (kotlin.math.abs(cosY) > 0.25f) {
            val fin = sideFins.getOrPut(f.kind) { AquariumArt.sideFin(f.kind, max(48, art.width / 3)) }
            val size = long * 0.19f
            c.translate(finX, tall * 0.075f)
            c.scale(cosY * (0.62f + 0.34f * sin(f.beat * 0.55f)), finLat)
            c.rotate(-24f + 20f * sin(f.beat * 0.55f + 1f) - 14f * (1f - f.effort))
            box.set(-size, -size * 0.5f, 0f, size * 0.5f)
            c.drawBitmap(fin, null, box, paint)
        }
        c.restore()
    }

    private fun dust(c: Canvas, w: Float, h: Float, u: Float, t: Float) {
        var i = 0
        while (i + 3 < motes.size) {
            val z = motes[i + 2]
            val x = ((motes[i] + t * (0.002f + 0.004f * z) + 0.01f * sin(t * 0.3f + i)) % 1f) * w
            val y = ((motes[i + 1] + t * 0.0025f * (z - 0.3f) + 1f) % 1f) * h * 0.9f
            val s = u * (0.0016f + 0.0036f * z)
            paint.alpha = (70 + 80 * motes[i + 3] * (0.6f + 0.4f * sin(t * 0.8f + i))).toInt().coerceIn(0, 255)
            box.set(x - s, y - s, x + s, y + s); c.drawBitmap(mote, null, box, paint)
            i += 4
        }
        paint.alpha = 255
    }

    companion object {
        private const val START_FISH = 9
        private const val MAX_FISH = 18
        private const val HOLD_MS = 350L
        private const val COLS = 18
        private const val ROWS = 2
        private const val FIN_COL = 13
        private const val LEAF = 7
    }
}
