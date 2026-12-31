package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.plus.AquariumLife.Kind
import com.headqlink.unit.extended.plus.AquariumLife.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class AquariumLifeTest {
    private fun tank(seed: Int, n: Int = 12) = AquariumLife(Random(seed)).apply { size(2300f, 1200f); repeat(n) { add() } }
    private fun AquariumLife.run(seconds: Float, each: () -> Unit = {}) { repeat((seconds * 60).toInt()) { step(1f / 60f); each() } }

    @Test fun nobodyLeavesTheTankNorGoesMad() {
        for (seed in 1..6) {
            val life = tank(seed)
            life.run(120f) { life.fish.forEach { f ->
                assertTrue(f.x in 0f..life.w && f.y in 0f..life.sand(f.x))
                assertTrue(f.speed < life.unit)
            } }
        }
    }

    @Test fun eachOneDoesItsOwnThing() {
        val life = tank(3)
        val moods = HashSet<Mood>(); var alike = 0; var n = 0
        life.run(90f) { moods += life.fish.map { it.mood }; n++; if (life.fish.map { it.mood }.toSet().size == 1) alike++ }
        assertTrue("$moods", moods.containsAll(listOf(Mood.CRUISE, Mood.SCHOOL, Mood.GRAZE, Mood.SHELTER, Mood.REST)))
        assertTrue("$alike of $n", alike < n / 20)
    }

    @Test fun theHungryOnesNearEatAndLearn() {
        val life = tank(5)
        life.fish.forEach { it.hunger = 0.8f }
        val trust = life.fish.map { it.trust }.sum()
        life.tap(life.w * 0.5f, life.h * 0.25f)
        val flakes = life.food.size
        life.run(12f)
        assertTrue(life.food.size < flakes)
        assertTrue(life.fish.map { it.trust }.sum() > trust)
    }

    @Test fun aTouchFrightensThatOneFirstAndThenThoseNearIt() {
        val life = tank(8); life.run(5f)
        val f = life.fish.maxByOrNull { it.near }!!
        val x = f.x; val y = f.y
        val touched = life.fishAt(x, y)!!
        life.tap(x, y); life.step(1f / 60f)
        assertEquals(Mood.FLEE, touched.mood)
        assertTrue(life.food.isEmpty())
        life.run(0.6f)
        assertTrue(hypot(touched.x - x, touched.y - y) > touched.size)
    }

    @Test fun theClownfishStaysByItsAnemoneAndTheSchoolTogether() {
        val life = tank(11); var home = 0f; var spread = 0f; var n = 0
        life.run(15f)
        life.run(90f) {
            n++
            home += life.fish.filter { it.kind == Kind.CLOWN }.map { hypot(it.x - life.anemoneX, it.y - life.anemoneY) }.average().toFloat()
            val s = life.fish.filter { it.kind == Kind.CHROMIS }; val cx = s.map { it.x }.average().toFloat(); val cy = s.map { it.y }.average().toFloat()
            spread += s.map { hypot(it.x - cx, it.y - cy) }.average().toFloat()
        }
        assertTrue("${home / n / life.unit}", home / n < life.unit * 0.30f)
        assertTrue("${spread / n / life.unit}", spread / n < life.unit * 0.30f)
    }
}
