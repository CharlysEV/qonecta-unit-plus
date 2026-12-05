package com.headqlink.unit.extended.plus

import com.andrerinas.openheadunit.R
import android.content.Context
import com.headqlink.unit.extended.coerceInSafe
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Acuario interactivo portado de Qonecta+ (`AquariumView.java`) para **Qonecta Unit+ › Juegos**:
 * - Peces de 6 especies nadando libremente, rayos de luz, algas mecidas y burbujas ascendentes.
 * - Tocar el agua suelta escamas de comida (los peces acuden a comer); tocar un pez lo asusta;
 *   [addExtraFish] añade más peces (hasta 14).
 * - Se pausa al instante con [setActive](false) para consumir 0% CPU fuera de la pestaña Juegos.
 */
class AquariumGameView(context: Context) : View(context) {

    private data class Fish(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var tx: Float,
        var ty: Float,
        val size: Float,
        val phase: Float,
        val kind: Int,
        var dir: Float = 1f,
        val speed: Float,
        var wanderUntilMs: Long = 0L,
        var scaredUntilMs: Long = 0L,
    )

    private data class Food(var x: Float, var y: Float, val drift: Float)
    private data class Bubble(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)

    private val fish = ArrayList<Fish>()
    private val food = ArrayList<Food>()
    private val bubbles = ArrayList<Bubble>()
    private val rnd = Random(System.currentTimeMillis())

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()
    private var waterShader: LinearGradient? = null
    private var sandShader: LinearGradient? = null
    private var weedX = FloatArray(0)
    private var weedH = FloatArray(0)
    private var weedPhase = FloatArray(0)
    private var pebbles = FloatArray(0)

    private var active = false
    private var lastFrameMs = 0L
    private var nextBubbleMs = 0L
    private var elapsedSec = 0f

    var onStatusChanged: ((String) -> Unit)? = null

    fun setActive(on: Boolean) {
        active = on
        if (on) {
            lastFrameMs = System.currentTimeMillis()
            postInvalidateOnAnimation()
        }
    }

    fun addExtraFish() {
        if (fish.size < MAX_FISH && width > 0 && height > 0) {
            spawnFish()
            notifyStatus()
        }
    }

    fun resetTank() {
        fish.clear()
        food.clear()
        bubbles.clear()
        if (width > 0 && height > 0) {
            repeat(START_FISH) { spawnFish() }
        }
        notifyStatus()
        invalidate()
    }

    private fun notifyStatus() {
        onStatusChanged?.invoke(context.getString(R.string.qz_aq_status, fish.size.toString()))
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        waterShader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF1988B4.toInt(), 0xFF0E5280.toInt(), 0xFF062542.toInt()),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP,
        )
        sandShader = LinearGradient(
            0f, h * 0.84f, 0f, h.toFloat(),
            0xFFD9B878.toInt(), 0xFF9F7E46.toInt(), Shader.TileMode.CLAMP,
        )
        val r = Random(w * 31L + h)
        val n = max(6, w / 220)
        weedX = FloatArray(n) { (it + 0.2f + r.nextFloat() * 0.6f) * w / n }
        weedH = FloatArray(n) { h * (0.20f + r.nextFloat() * 0.28f) }
        weedPhase = FloatArray(n) { r.nextFloat() * (2f * PI.toFloat()) }
        val pCount = max(10, w / 85)
        pebbles = FloatArray(pCount * 3)
        for (i in 0 until pCount) {
            val px = r.nextFloat() * w
            val top = sandTop(px, h.toFloat())
            pebbles[i * 3] = px
            pebbles[i * 3 + 1] = top + 10f + r.nextFloat() * max(10f, h - top - 16f)
            pebbles[i * 3 + 2] = 4f + r.nextFloat() * 7f
        }
        if (fish.isEmpty()) {
            repeat(START_FISH) { spawnFish() }
            notifyStatus()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            val tx = event.x
            val ty = event.y
            val now = System.currentTimeMillis()
            var scaredAny = false
            for (f in fish) {
                if (hypot(f.x - tx, f.y - ty) < f.size * 1.45f) {
                    f.scaredUntilMs = now + 1_300L
                    val dx = f.x - tx
                    val dy = f.y - ty
                    val d = max(1f, hypot(dx, dy))
                    f.vx = (dx / d) * f.speed * 2.5f
                    f.vy = (dy / d) * f.speed * 2.0f
                    scaredAny = true
                }
            }
            if (!scaredAny) {
                repeat(FOOD_PER_TAP) {
                    if (food.size >= MAX_FOOD) food.removeAt(0)
                    food.add(
                        Food(
                            x = (tx + (rnd.nextFloat() - 0.5f) * 44f).coerceIn(24f, max(25f, width - 24f)),
                            y = (ty + (rnd.nextFloat() - 0.5f) * 24f).coerceIn(20f, max(21f, height * 0.80f)),
                            drift = (rnd.nextFloat() - 0.5f) * 18f,
                        ),
                    )
                }
            }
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

        val now = System.currentTimeMillis()
        val dt = if (lastFrameMs > 0L) ((now - lastFrameMs) / 1000f).coerceIn(0.004f, 0.05f) else 0.016f
        lastFrameMs = now
        if (active) {
            elapsedSec += dt
            stepSimulation(dt, now, w, h)
        }

        // 1. Agua degradada
        paint.shader = waterShader
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // 2. Rayos de sol suaves desde la superficie
        paint.color = 0x16E8FAFF
        for (i in 0..3) {
            val bx = w * (0.14f + i * 0.24f) + sin(elapsedSec * 0.45f + i).toFloat() * 18f
            path.rewind()
            path.moveTo(bx - w * 0.04f, 0f)
            path.lineTo(bx + w * 0.04f, 0f)
            path.lineTo(bx + w * 0.11f, h * 0.88f)
            path.lineTo(bx - w * 0.01f, h * 0.88f)
            path.close()
            canvas.drawPath(path, paint)
        }

        // 3. Algas mecidas
        for (i in weedX.indices) {
            drawWeed(canvas, weedX[i], sandTop(weedX[i], h), weedH[i], weedPhase[i])
        }

        // 4. Fondo de arena + piedritas
        path.rewind()
        path.moveTo(0f, h)
        val segs = 24
        for (i in 0..segs) {
            val sx = w * i / segs
            path.lineTo(sx, sandTop(sx, h))
        }
        path.lineTo(w, h)
        path.close()
        paint.shader = sandShader
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.shader = null

        paint.color = 0x554E3A1C
        var pi = 0
        while (pi + 2 < pebbles.size) {
            canvas.drawCircle(pebbles[pi], pebbles[pi + 1], pebbles[pi + 2], paint)
            pi += 3
        }

        // 5. Escamas de comida
        paint.color = 0xFFFFD166.toInt()
        for (fl in food) {
            canvas.drawCircle(fl.x, fl.y, 4.5f, paint)
        }

        // 6. Burbujas
        for (b in bubbles) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = 0x88CCF4FF.toInt()
            canvas.drawCircle(b.x, b.y, b.r, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0x99FFFFFF.toInt()
            canvas.drawCircle(b.x - b.r * 0.3f, b.y - b.r * 0.3f, max(1.5f, b.r * 0.25f), paint)
        }

        // 7. Peces
        for (f in fish) drawFish(canvas, f)

        if (active) {
            postInvalidateOnAnimation()
        }
    }

    private fun stepSimulation(dt: Float, now: Long, w: Float, h: Float) {
        val maxY = h * 0.80f
        // Burbujas
        if (now >= nextBubbleMs && bubbles.size < 22) {
            nextBubbleMs = now + 350L + rnd.nextLong(650L)
            bubbles.add(
                Bubble(
                    x = w * (0.08f + rnd.nextFloat() * 0.84f),
                    y = h * 0.86f,
                    r = 4f + rnd.nextFloat() * 8f,
                    speed = 38f + rnd.nextFloat() * 48f,
                    phase = rnd.nextFloat() * 6.28f,
                ),
            )
        }
        val bit = bubbles.iterator()
        while (bit.hasNext()) {
            val b = bit.next()
            b.y -= b.speed * dt
            b.x += sin(elapsedSec * 2.5f + b.phase).toFloat() * 14f * dt
            if (b.y < -b.r * 2f) bit.remove()
        }

        // Comida hundiéndose suave
        val fit = food.iterator()
        while (fit.hasNext()) {
            val fl = fit.next()
            fl.y += 28f * dt
            fl.x = (fl.x + fl.drift * dt).coerceInSafe(20f, w - 20f)
            if (fl.y > h * 0.85f) fit.remove()
        }

        // Peces
        for (f in fish) {
            val scared = now < f.scaredUntilMs
            if (!scared) {
                val nearestFood = food.minByOrNull { hypot(it.x - f.x, it.y - f.y) }
                if (nearestFood != null) {
                    f.tx = nearestFood.x
                    f.ty = nearestFood.y
                    if (hypot(nearestFood.x - f.x, nearestFood.y - f.y) < f.size * 0.55f) {
                        food.remove(nearestFood)
                    }
                } else if (now > f.wanderUntilMs || hypot(f.tx - f.x, f.ty - f.y) < 35f) {
                    f.tx = w * (0.10f + rnd.nextFloat() * 0.80f)
                    f.ty = h * (0.14f + rnd.nextFloat() * 0.62f)
                    f.wanderUntilMs = now + 2_200L + rnd.nextLong(3_200L)
                }
                val dx = f.tx - f.x
                val dy = f.ty - f.y
                val d = max(1f, hypot(dx, dy))
                val targetSpeed = if (nearestFood != null) f.speed * 1.55f else f.speed
                val desiredVx = (dx / d) * targetSpeed
                val desiredVy = (dy / d) * targetSpeed
                f.vx += (desiredVx - f.vx) * min(1f, dt * 3.2f)
                f.vy += (desiredVy - f.vy) * min(1f, dt * 3.2f)
            } else {
                f.vx *= (1f - dt * 1.2f)
                f.vy *= (1f - dt * 1.2f)
            }

            f.x += f.vx * dt
            f.y += f.vy * dt

            val margin = f.size * 0.9f
            if (f.x < margin) { f.x = margin; f.vx = abs(f.vx) }
            if (f.x > w - margin) { f.x = w - margin; f.vx = -abs(f.vx) }
            if (f.y < margin) { f.y = margin; f.vy = abs(f.vy) }
            if (f.y > maxY) { f.y = maxY; f.vy = -abs(f.vy) }

            if (abs(f.vx) > 8f) {
                f.dir = if (f.vx >= 0f) 1f else -1f
            }
        }
    }

    private fun drawWeed(cv: Canvas, baseX: Float, baseY: Float, h: Float, phase: Float) {
        val sway = sin(elapsedSec * 1.3f + phase).toFloat() * 18f
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 9f
        paint.color = 0xAA17855E.toInt()
        path.rewind()
        path.moveTo(baseX, baseY + 8f)
        path.cubicTo(
            baseX - sway * 0.5f, baseY - h * 0.35f,
            baseX + sway, baseY - h * 0.72f,
            baseX + sway * 0.6f, baseY - h,
        )
        cv.drawPath(path, paint)
    }

    private fun drawFish(cv: Canvas, f: Fish) {
        val pal = KINDS[f.kind % KINDS.size]
        val s = f.size
        val wag = sin(elapsedSec * 8f + f.phase).toFloat() * s * 0.14f

        cv.save()
        cv.translate(f.x, f.y)
        cv.scale(f.dir, 1f)

        // Cola
        paint.style = Paint.Style.FILL
        paint.color = pal[1]
        path.rewind()
        path.moveTo(-s * 0.45f, 0f)
        path.lineTo(-s * 1.05f, -s * 0.42f + wag)
        path.lineTo(-s * 0.88f, wag * 0.5f)
        path.lineTo(-s * 1.05f, s * 0.42f + wag)
        path.close()
        cv.drawPath(path, paint)

        // Aleta dorsal
        path.rewind()
        path.moveTo(-s * 0.25f, -s * 0.32f)
        path.quadTo(0f, -s * 0.68f, s * 0.25f, -s * 0.28f)
        path.close()
        cv.drawPath(path, paint)

        // Cuerpo ovalado
        paint.color = pal[0]
        oval.set(-s * 0.62f, -s * 0.38f, s * 0.62f, s * 0.38f)
        cv.drawOval(oval, paint)

        // Rayas opcionales (payaso / cebra)
        if (pal[2] != 0) {
            paint.color = pal[2]
            cv.drawRect(-s * 0.15f, -s * 0.35f, -s * 0.02f, s * 0.35f, paint)
            cv.drawRect(s * 0.14f, -s * 0.31f, s * 0.25f, s * 0.31f, paint)
        }

        // Ojo
        paint.color = 0xFFFFFFFF.toInt()
        cv.drawCircle(s * 0.34f, -s * 0.08f, s * 0.11f, paint)
        paint.color = 0xFF0A0E14.toInt()
        cv.drawCircle(s * 0.37f, -s * 0.08f, s * 0.055f, paint)

        cv.restore()
    }

    private fun spawnFish() {
        val baseSize = (min(width, height) * 0.068f).coerceIn(28f, 64f)
        fish.add(
            Fish(
                x = width * (0.15f + rnd.nextFloat() * 0.70f),
                y = height * (0.18f + rnd.nextFloat() * 0.55f),
                vx = (rnd.nextFloat() - 0.5f) * 80f,
                vy = (rnd.nextFloat() - 0.5f) * 30f,
                tx = width * 0.5f,
                ty = height * 0.45f,
                size = baseSize * (0.82f + rnd.nextFloat() * 0.38f),
                phase = rnd.nextFloat() * 6.28f,
                kind = fish.size % KINDS.size,
                speed = 70f + rnd.nextFloat() * 65f,
            ),
        )
    }

    private fun sandTop(x: Float, h: Float): Float =
        h * 0.87f + sin(x * 0.008f).toFloat() * 14f

    companion object {
        private const val START_FISH = 7
        private const val MAX_FISH = 14
        private const val FOOD_PER_TAP = 5
        private const val MAX_FOOD = 36

        private val KINDS = arrayOf(
            intArrayOf(0xFFFF7A1A.toInt(), 0xFFFF9A45.toInt(), 0xFFFFFFFF.toInt()), // Payaso
            intArrayOf(0xFF2E6BEB.toInt(), 0xFFFFD23F.toInt(), 0),                  // Cirujano azul
            intArrayOf(0xFFFFD23F.toInt(), 0xFFFFB300.toInt(), 0),                  // Cirujano amarillo
            intArrayOf(0xFF9C6ADE.toInt(), 0xFF6A3FB5.toInt(), 0),                  // Morado
            intArrayOf(0xFFE8505B.toInt(), 0xFFB83240.toInt(), 0xFFFFE0E0.toInt()), // Coral rayado
            intArrayOf(0xFF00E5C7.toInt(), 0xFF059669.toInt(), 0),                  // Turquesa EV
        )
    }
}
