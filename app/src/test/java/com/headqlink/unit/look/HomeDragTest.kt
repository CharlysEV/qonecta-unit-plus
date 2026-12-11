package com.headqlink.unit.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeDragTest {

    private class Item(val key: String, val area: Float, val horizontal: Boolean)

    private val card = Item("hero", 2_000_000f, horizontal = false)      // a section: moves up and down
    private val left = Item("heroMain", 1_400_000f, horizontal = true)   // a half of the card: moves sideways
    private val button = Item("files", 5_000f, horizontal = true)

    private fun pick(list: List<Item>, dx: Float, dy: Float) = HomeDrag.pick(list, { it.area }, { it.horizontal }, dx, dy)?.key

    @Test
    fun aSidewaysDragInsideTheCardTakesTheHalfAndNotTheWholeCard() {
        assertEquals("heroMain", pick(listOf(left, card), dx = 40f, dy = 6f))
        assertEquals("heroMain", pick(listOf(card, left), dx = -40f, dy = 6f))
    }

    @Test
    fun anUpOrDownDragInsideTheCardTakesTheWholeSection() {
        assertEquals("hero", pick(listOf(left, card), dx = 5f, dy = 40f))
    }

    @Test
    fun withOnlyOneKindUnderTheFingerTheDirectionDoesNotMatter() {
        assertEquals("files", pick(listOf(button), dx = 0f, dy = 40f))
        assertEquals("hero", pick(listOf(card), dx = 40f, dy = 0f))
        assertNull(pick(emptyList(), dx = 40f, dy = 0f))
    }

    @Test
    fun aTallSectionSwapsOnceTheFingerIsALittleInsideItsNeighbour() {
        // hero 150..950, the linked phones 980..1500 (its middle, 1240, is off a 1176 px screen).
        val hero = HomeDrag.Box("hero", 150f, 950f)
        val paired = HomeDrag.Box("paired", 980f, 1500f)
        assertEquals(0, HomeDrag.slot(hero, listOf(paired), pos = 900f, reach = 100f))
        assertEquals(1, HomeDrag.slot(hero, listOf(paired), pos = 1090f, reach = 100f))
        // And back up: the phones are dragged from below into the last stretch of the hero.
        assertEquals(1, HomeDrag.slot(paired, listOf(hero), pos = 1000f, reach = 100f))
        assertEquals(0, HomeDrag.slot(paired, listOf(hero), pos = 840f, reach = 100f))
    }

    @Test
    fun smallButtonsStillSwapAtTheirMiddle() {
        val a = HomeDrag.Box("a", 0f, 100f)
        val b = HomeDrag.Box("b", 110f, 210f)
        val c = HomeDrag.Box("c", 220f, 320f)
        assertEquals(0, HomeDrag.slot(b, listOf(a, c), pos = 40f, reach = 100f))
        assertEquals(1, HomeDrag.slot(b, listOf(a, c), pos = 160f, reach = 100f))
        assertEquals(1, HomeDrag.slot(b, listOf(a, c), pos = 260f, reach = 100f))
        assertEquals(2, HomeDrag.slot(b, listOf(a, c), pos = 280f, reach = 100f))
    }
}
