package com.headqlink.unit.extended.plus

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The life of the aquarium, without a single line of drawing: who each fish is, what it sees and what it decides.
 * Every fish has its own character, hunger, energy and memory of how it is treated, so no two do the same thing at once.
 */
internal class AquariumLife(private val rnd: Random = Random.Default) {

    enum class Mood { CRUISE, SCHOOL, GRAZE, SHELTER, REST, CHASE, EAT, FLEE, CURIOUS }

    /** How each species lives. [deep] is where it likes to be: 0 at the surface, 1 on the sand. */
    enum class Kind(val deep: Float, val cruise: Float, val social: Float, val bold: Float, val scale: Float) {
        CLOWN(0.74f, 0.075f, 0.1f, 0.85f, 0.85f),     // Never far from its anemone, and it defends it.
        BLUE_TANG(0.42f, 0.125f, 0.2f, 0.55f, 1.15f), // A tireless swimmer.
        YELLOW_TANG(0.62f, 0.095f, 0.2f, 0.60f, 1.0f), // Goes from rock to rock, nibbling.
        GRAMMA(0.80f, 0.070f, 0.0f, 0.20f, 0.70f),    // Shy: lives by its cave.
        BUTTERFLY(0.50f, 0.085f, 0.6f, 0.50f, 1.05f), // Goes in pairs.
        CHROMIS(0.30f, 0.115f, 1.0f, 0.45f, 0.62f),   // In a school, always.
    }

    class Fish(val kind: Kind, var x: Float, var y: Float, val size: Float, val bold: Float, val pace: Float, val seed: Float) {
        var vx = 0f; var vy = 0f
        /** Where it looks: 0 to the right, PI to the left; in between, turning in front of you. */
        var yaw = 0f
        var pitch = 0f
        var bend = 0f
        var beat = seed * 6.28f
        var effort = 0.3f
        /** 0 at the back of the tank, 1 against the glass. */
        var near = 0.5f; var nearGoal = 0.5f
        var hunger = 0.4f; var energy = 0.8f
        /** What it has learnt of the finger: food makes it grow, frights make it shrink. */
        var trust = 0.35f
        var mood = Mood.CRUISE
        var until = 0f
        var gx = x; var gy = y
        var prey: Fish? = null
        var fleeX = 0f; var fleeY = 0f
        var mouth = 0f
        /** Reacts a little later than the rest, each its own time. */
        var startle = -1f
        val speed get() = hypot(vx, vy)
    }

    class Food(var x: Float, var y: Float, val drift: Float, val seed: Float, val near: Float) { var age = 0f; var rest = 0f }

    val fish = ArrayList<Fish>()
    val food = ArrayList<Food>()
    var w = 0f; private set
    var h = 0f; private set
    /** The size everything is measured by. */
    var unit = 1f; private set
    var time = 0f; private set
    var anemoneX = 0f; var anemoneY = 0f
    var caveX = 0f; var caveY = 0f
    var rocks = FloatArray(0)
    private var fingerX = 0f; private var fingerY = 0f; private var finger = false

    fun size(w: Float, h: Float) {
        val fx = if (this.w > 0f) w / this.w else 1f
        val fy = if (this.h > 0f) h / this.h else 1f
        this.w = w; this.h = h; unit = min(w, h * 1.5f)
        for (f in fish) { f.x *= fx; f.y *= fy; f.gx = f.x; f.gy = f.y }
        food.clear()
        anemoneX = w * 0.24f; anemoneY = sand(anemoneX)
        caveX = w * 0.77f; caveY = sand(caveX) - h * 0.07f
        rocks = floatArrayOf(w * 0.68f, sand(w * 0.68f) - h * 0.17f, w * 0.86f, sand(w * 0.86f) - h * 0.13f, w * 0.13f, sand(w * 0.13f) - h * 0.10f)
    }

    fun sand(x: Float): Float = h * 0.865f + sin(x / max(1f, w) * 9f) * h * 0.012f + sin(x / max(1f, w) * 23f + 1f) * h * 0.005f

    fun add(kind: Kind = nextKind()): Fish {
        val base = (unit * 0.062f)
        val f = Fish(
            kind, w * (0.12f + rnd.nextFloat() * 0.76f), h * (0.16f + rnd.nextFloat() * 0.55f),
            base * kind.scale * (0.88f + rnd.nextFloat() * 0.26f),
            (kind.bold + (rnd.nextFloat() - 0.5f) * 0.3f).coerceIn(0.05f, 1f), 0.85f + rnd.nextFloat() * 0.35f, rnd.nextFloat(),
        )
        f.yaw = if (rnd.nextBoolean()) 0f else PI.toFloat()
        f.vx = cos(f.yaw) * unit * kind.cruise * 0.6f
        f.near = rnd.nextFloat(); f.nearGoal = f.near
        f.hunger = 0.2f + rnd.nextFloat() * 0.5f
        f.energy = 0.5f + rnd.nextFloat() * 0.5f
        fish.add(f)
        return f
    }

    /** One of each first; then more of those that like company. */
    private fun nextKind(): Kind {
        val order = START
        return if (fish.size < order.size) order[fish.size] else Kind.values()[rnd.nextInt(Kind.values().size)]
    }

    fun clear() { fish.clear(); food.clear(); finger = false }

    // The finger ------------------------------------------------------------------------------------------------------

    fun fishAt(x: Float, y: Float): Fish? = fish.filter { hypot(it.x - x, (it.y - y) * 1.3f) < it.size * 1.05f }.maxByOrNull { it.near }

    fun tap(x: Float, y: Float) {
        val touched = fishAt(x, y)
        if (touched == null) return feed(x, y)
        for (f in fish) {
            val d = hypot(f.x - x, f.y - y)
            if (f !== touched && d > unit * 0.22f) continue
            // The one touched darts at once; those near it find out from its movement, a moment later.
            f.startle = if (f === touched) 0f else 0.06f + d / unit * 0.7f + rnd.nextFloat() * 0.08f
            f.fleeX = x; f.fleeY = y
            f.trust = (f.trust - if (f === touched) 0.18f else 0.05f).coerceIn(0f, 1f)
        }
    }

    private fun feed(x: Float, y: Float) {
        repeat(6) {
            if (food.size >= MAX_FOOD) food.removeAt(0)
            food.add(Food(
                (x + (rnd.nextFloat() - 0.5f) * unit * 0.07f).coerceIn(unit * 0.03f, max(unit * 0.03f, w - unit * 0.03f)),
                (y + (rnd.nextFloat() - 0.5f) * unit * 0.03f).coerceIn(h * 0.02f, h * 0.8f),
                (rnd.nextFloat() - 0.5f) * unit * 0.018f, rnd.nextFloat() * 6.28f, 0.35f + rnd.nextFloat() * 0.6f,
            ))
        }
    }

    /** A finger resting on the glass: the bold and those that trust it come to look; the shy keep away. */
    fun hold(x: Float, y: Float, on: Boolean) { fingerX = x; fingerY = y; finger = on }

    // The clock -------------------------------------------------------------------------------------------------------

    fun step(dt: Float) {
        if (w <= 0f || h <= 0f) return
        time += dt
        val i = food.iterator()
        while (i.hasNext()) {
            val p = i.next()
            p.age += dt
            val floor = sand(p.x) + h * 0.03f * p.near
            if (p.y < floor) {
                p.y += h * (0.030f + 0.014f * sin(p.seed + p.age * 2.2f)) * dt
                p.x = (p.x + (p.drift + sin(p.age * 1.7f + p.seed) * unit * 0.012f) * dt).coerceIn(0f, w)
            } else p.rest += dt
            if (p.rest > 9f) i.remove()
        }
        for (f in fish) live(f, dt)
    }

    private fun live(f: Fish, dt: Float) {
        f.hunger = (f.hunger + dt * 0.010f).coerceAtMost(1f)
        f.energy = (f.energy + dt * if (f.mood == Mood.REST) 0.07f else -0.006f - 0.02f * f.effort).coerceIn(0f, 1f)
        f.mouth = max(0f, f.mouth - dt * 3f)
        if (f.startle >= 0f) {
            f.startle -= dt
            if (f.startle < 0f) flee(f)
        }
        decide(f)
        steer(f, dt)
    }

    private fun flee(f: Fish) {
        f.mood = Mood.FLEE
        f.until = time + 0.7f + (1f - f.bold) * 1.6f
        f.prey = null
        val away = atan2(f.y - f.fleeY, f.x - f.fleeX) + (rnd.nextFloat() - 0.5f) * 0.9f
        f.vx += cos(away) * unit * 0.42f; f.vy += sin(away) * unit * 0.20f
        if (f.kind == Kind.GRAMMA) goal(f, caveX, caveY) else if (f.kind == Kind.CLOWN) goal(f, anemoneX, anemoneY - f.size)
        else goal(f, f.x + cos(away) * unit * 0.6f, f.y + sin(away) * unit * 0.3f)
    }

    private fun goal(f: Fish, x: Float, y: Float) {
        f.gx = x.coerceIn(f.size * 1.2f, max(f.size * 1.2f, w - f.size * 1.2f))
        f.gy = y.coerceIn(h * 0.09f, max(h * 0.09f, sand(f.gx) - f.size * 0.45f))
    }

    /** What it would eat: only what it sees, and never the flake another one is about to reach. */
    private fun bite(f: Fish): Food? {
        if (f.hunger < 0.12f) return null
        val sight = unit * (0.30f + 0.55f * f.hunger + 0.25f * f.trust)
        return food.filter { hypot(it.x - f.x, it.y - f.y) < sight }.minByOrNull { p ->
            val mine = hypot(p.x - f.x, p.y - f.y)
            val rivals = fish.count { it !== f && it.mood == Mood.EAT && hypot(p.x - it.x, p.y - it.y) < mine }
            mine + rivals * unit * 0.16f
        }
    }

    private fun decide(f: Fish) {
        if (f.mood == Mood.FLEE && time < f.until) return
        val p = bite(f)
        if (p != null) {
            f.mood = Mood.EAT
            f.gx = p.x; f.gy = p.y; f.nearGoal = p.near
            f.until = time + 0.4f
            if (hypot(p.x - (f.x + cos(f.yaw) * f.size * 0.45f), p.y - f.y) < f.size * 0.34f) {
                food.remove(p)
                f.hunger = max(0f, f.hunger - 0.17f); f.trust = min(1f, f.trust + 0.035f); f.mouth = 1f
                f.until = 0f
            }
            return
        }
        if (finger) {
            val d = hypot(fingerX - f.x, fingerY - f.y)
            if (f.bold * 0.5f + f.trust > 0.62f && d < unit * 0.9f) {
                // It comes, but keeps its distance and looks from its own side.
                val a = f.seed * 6.28f + sin(time * 0.5f + f.seed * 9f) * 0.5f
                f.mood = Mood.CURIOUS; f.until = time + 0.6f; f.nearGoal = 1f
                val r = f.size * (1.5f + f.seed * 1.4f)
                return goal(f, fingerX + cos(a) * r * 1.5f, fingerY + sin(a) * r)
            }
            if (d < unit * 0.16f && f.bold < 0.4f && f.startle < 0f) { f.fleeX = fingerX; f.fleeY = fingerY; f.startle = 0.1f }
        }
        val prey = f.prey
        if (f.mood == Mood.CHASE && prey != null && time < f.until && hypot(prey.x - anemoneX, prey.y - anemoneY) < unit * 0.42f) {
            return goal(f, prey.x, prey.y)
        }
        // The clownfish throws out of its anemone whoever gets too close.
        if (f.kind == Kind.CLOWN && f.mood != Mood.REST && rnd.nextFloat() < 0.03f) {
            fish.firstOrNull { it.kind != Kind.CLOWN && it.mood != Mood.FLEE && hypot(it.x - anemoneX, it.y - anemoneY) < unit * 0.17f }?.let {
                f.mood = Mood.CHASE; f.prey = it; f.until = time + 1.4f
                it.fleeX = f.x; it.fleeY = f.y; if (it.startle < 0f) it.startle = 0.25f + it.bold * 0.4f
                return
            }
        }
        val there = hypot(f.gx - f.x, f.gy - f.y) < f.size * 0.7f
        if (time < f.until && !(there && (f.mood == Mood.CRUISE || f.mood == Mood.SCHOOL))) return
        plan(f)
    }

    /** With nothing urgent, each does what its kind and its mood ask for. */
    private fun plan(f: Fish) {
        f.prey = null
        val tired = f.energy < 0.18f || (f.mood != Mood.REST && rnd.nextFloat() < 0.07f)
        f.nearGoal = (f.nearGoal + (rnd.nextFloat() - 0.5f) * 0.9f).coerceIn(0f, 1f)
        val home = f.y / h
        when {
            tired -> { f.mood = Mood.REST; f.until = time + 3f + rnd.nextFloat() * 5f; goal(f, f.x + cos(f.yaw) * f.size, h * max(home, f.kind.deep) + f.size * 0.2f) }
            f.kind == Kind.CLOWN -> {
                f.mood = if (rnd.nextFloat() < 0.6f) Mood.SHELTER else Mood.CRUISE
                val r = if (f.mood == Mood.SHELTER) 0.05f else 0.19f
                f.until = time + 1f + rnd.nextFloat() * 2.5f
                goal(f, anemoneX + (rnd.nextFloat() - 0.5f) * 2f * unit * r, anemoneY - f.size * 0.9f - rnd.nextFloat() * unit * r)
            }
            f.kind == Kind.GRAMMA -> {
                f.mood = if (rnd.nextFloat() < 0.65f - f.trust * 0.4f) Mood.SHELTER else Mood.CRUISE
                val r = if (f.mood == Mood.SHELTER) 0.04f else 0.20f
                f.until = time + 2f + rnd.nextFloat() * 4f
                goal(f, caveX + (rnd.nextFloat() - 0.5f) * 2f * unit * r, caveY - rnd.nextFloat() * unit * r)
            }
            f.kind == Kind.YELLOW_TANG && rnd.nextFloat() < 0.6f && rocks.size >= 2 -> {
                f.mood = Mood.GRAZE; f.until = time + 3.5f + rnd.nextFloat() * 4f
                val i = rnd.nextInt(rocks.size / 2) * 2
                goal(f, rocks[i] + (rnd.nextFloat() - 0.5f) * unit * 0.10f, rocks[i + 1] - f.size * 0.2f)
            }
            f.kind.social > 0.5f && fish.any { it !== f && it.kind == f.kind } -> {
                f.mood = Mood.SCHOOL; f.until = time + 1.2f + rnd.nextFloat() * 1.6f
                // One goes ahead, and it is not always the same one: the most rested.
                val lead = fish.filter { it.kind == f.kind }.maxByOrNull { it.energy + it.seed * 0.2f }!!
                if (lead === f) far(f) else goal(f, lead.gx + (f.seed - 0.5f) * unit * 0.16f, lead.gy + (rnd.nextFloat() - 0.5f) * unit * 0.09f)
            }
            else -> { f.mood = Mood.CRUISE; far(f) }
        }
    }

    private fun far(f: Fish) {
        f.until = time + 3.5f + rnd.nextFloat() * 4f
        // It usually goes on the way it was going, and turns when it has run out of tank.
        val ahead = if (rnd.nextFloat() < 0.72f) cos(f.yaw) else -cos(f.yaw)
        var x = f.x + (if (ahead >= 0) 1f else -1f) * w * (0.25f + rnd.nextFloat() * 0.45f)
        if (x < w * 0.06f || x > w * 0.94f) x = w * (0.1f + rnd.nextFloat() * 0.8f)
        goal(f, x, h * (f.kind.deep + (rnd.nextFloat() - 0.5f) * 0.42f))
    }

    private fun steer(f: Fish, dt: Float) {
        val dx = f.gx - f.x; val dy = f.gy - f.y
        val d = max(1f, hypot(dx, dy))
        val pace = f.kind.cruise * f.pace * unit
        val want = when (f.mood) {
            Mood.FLEE -> pace * 3.6f
            Mood.CHASE -> pace * 3.0f
            Mood.EAT -> pace * (1.5f + f.hunger * 1.3f)
            Mood.CURIOUS -> pace * 1.1f
            Mood.REST -> pace * 0.12f
            Mood.GRAZE, Mood.SHELTER -> pace * 0.75f
            // Strokes and glides: nobody swims at a constant speed.
            else -> pace * (0.78f + 0.42f * sin(time * (0.5f + f.seed) + f.seed * 20f))
        } * (d / (f.size * 1.6f)).coerceAtMost(1f)
        var ax = dx / d * want; var ay = dy / d * want * 0.8f
        // Room for the others, more or less depending on how sociable it is and on how deep each one is.
        for (o in fish) {
            if (o === f) continue
            val ox = f.x - o.x; val oy = f.y - o.y
            val dist = max(1f, hypot(ox, oy))
            val room = (f.size + o.size) * if (f.kind == o.kind && f.kind.social > 0.5f) 0.85f else 1.15f
            if (dist < room && abs(f.near - o.near) < 0.45f && f.mood != Mood.CHASE) {
                val push = (1f - dist / room) * pace * 1.5f
                ax += ox / dist * push * 0.6f; ay += oy / dist * push
            }
            // And in the school, the same way as the one beside it.
            if (f.mood == Mood.SCHOOL && o.kind == f.kind && dist < unit * 0.24f) { ax += (o.vx - f.vx) * 0.22f; ay += (o.vy - f.vy) * 0.22f }
        }
        val grip = 1f - exp(-dt * when (f.mood) { Mood.FLEE -> 1.6f; Mood.CHASE, Mood.EAT -> 3.4f; else -> 1.5f })
        f.vx += (ax - f.vx) * grip; f.vy += (ay - f.vy) * grip
        f.x += f.vx * dt; f.y += f.vy * dt + sin(time * 1.1f + f.seed * 12f) * f.size * 0.035f * dt
        val edge = f.size * 0.9f
        if (f.x < edge) { f.x = edge; f.vx = abs(f.vx) * 0.4f; if (f.gx < edge * 1.5f) f.until = 0f }
        if (f.x > w - edge) { f.x = w - edge; f.vx = -abs(f.vx) * 0.4f; if (f.gx > w - edge * 1.5f) f.until = 0f }
        val top = h * 0.05f + f.size * 0.4f; val floor = sand(f.x) - f.size * 0.36f
        if (f.y < top) { f.y = top; f.vy = abs(f.vy) * 0.3f }
        if (f.y > floor) { f.y = floor; f.vy = -abs(f.vy) * 0.3f }

        // It turns the way it is going, but not with every trifle.
        val side = when { f.vx > f.size * 0.22f -> 0f; f.vx < -f.size * 0.22f -> PI.toFloat(); cos(f.yaw) >= 0f -> 0f; else -> PI.toFloat() }
        val haste = if (f.mood == Mood.FLEE || f.mood == Mood.CHASE) 11f else 4.2f
        val before = f.yaw
        f.yaw += (side - f.yaw).coerceIn(-haste * dt, haste * dt)
        val turning = (f.yaw - before) / max(0.001f, dt)
        f.bend += (turning * 0.16f - f.bend) * (1f - exp(-dt * 9f))
        val speed = f.speed
        val tilt = if (f.mood == Mood.GRAZE && d < f.size * 2f) 0.55f else atan2(f.vy, max(abs(f.vx), pace * 0.5f)) * 0.75f
        f.pitch += (tilt.coerceIn(-0.7f, 0.7f) - f.pitch) * (1f - exp(-dt * 3.5f))
        val push = (speed / (pace * 2.4f) + abs(f.bend) * 0.5f).coerceIn(0.10f, 1f)
        f.effort += (push - f.effort) * (1f - exp(-dt * 4f))
        f.beat += dt * (3.2f + 17f * f.effort) / (0.7f + f.kind.scale * 0.3f)
        f.near += (f.nearGoal - f.near) * (1f - exp(-dt * 0.5f))
    }

    companion object {
        const val MAX_FOOD = 40
        /** Those of the start: a school, a pair and the characters. */
        val START = listOf(Kind.CLOWN, Kind.BLUE_TANG, Kind.CHROMIS, Kind.YELLOW_TANG, Kind.CHROMIS, Kind.BUTTERFLY, Kind.CHROMIS, Kind.GRAMMA, Kind.CHROMIS, Kind.BUTTERFLY, Kind.CLOWN, Kind.CHROMIS)
    }
}
