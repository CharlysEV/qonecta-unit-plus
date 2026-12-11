package com.headqlink.unit.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFitTest {

    @Test
    fun aCoverThatFitsIsLeftAsItIs() {
        assertEquals(1f, HomeFit.scale(room = 1176) { 1100 }, 0f)
        assertEquals(1f, HomeFit.scale(room = 1176) { 1176 }, 0f)
    }

    @Test
    fun aTallerCoverShrinksJustEnoughToShowWhole() {
        // The same height on any canvas: the answer is room / height.
        val k = HomeFit.scale(room = 1000) { 1250 }
        assertEquals(0.8f, k, 0.001f)
        assertTrue(1250 * k <= 1000.5f)
    }

    @Test
    fun aCoverThatGetsShorterOnAWiderCanvasShrinksLess() {
        // A line that wraps at full width and not on a canvas 5 % wider.
        val height = { k: Float -> if (k > 0.95f) 1250 else 1180 }
        val k = HomeFit.scale(room = 1100, heightAt = height)
        assertTrue("fits", height(k) * k <= 1100.5f)
        assertTrue("and uses the room it has: $k", k > 1100f / 1250f)
    }

    @Test
    fun withTheCarBarsOnThereIsLessRoomAndItShrinksMore() {
        val full = HomeFit.scale(room = 1176) { 1300 }
        val bars = HomeFit.scale(room = 1040) { 1300 }
        assertTrue(bars < full)
        assertTrue(1300 * bars <= 1040.5f)
    }

    @Test
    fun aWindowFarTooSmallScrollsInsteadOfTurningTiny() {
        assertEquals(1f, HomeFit.scale(room = 500) { 1300 }, 0f)
    }
}

class HomeFitSettleTest {

    private val never = { throw AssertionError("should not need to measure") }

    @org.junit.Test
    fun theScaleFollowsDownAtOnce() {
        org.junit.Assert.assertEquals(0.80f, HomeFit.settle(previous = 0.90f, computed = 0.80f, mayGrow = false, fitsAtPrevious = never), 0f)
        org.junit.Assert.assertEquals(0.80f, HomeFit.settle(previous = 1f, computed = 0.80f, mayGrow = false, fitsAtPrevious = never), 0f)
    }

    @org.junit.Test
    fun itDoesNotBounceBackUpOnItsOwn() {
        // The title was shrunk after the layout: the cover could be a little bigger now. It stays.
        org.junit.Assert.assertEquals(0.80f, HomeFit.settle(previous = 0.80f, computed = 0.86f, mayGrow = false) { true }, 0f)
        org.junit.Assert.assertEquals(0.80f, HomeFit.settle(previous = 0.80f, computed = 1f, mayGrow = false) { true }, 0f)
    }

    @org.junit.Test
    fun itGrowsWhenTheFrameOrTheContentChanged() {
        org.junit.Assert.assertEquals(0.86f, HomeFit.settle(previous = 0.80f, computed = 0.86f, mayGrow = true, fitsAtPrevious = never), 0f)
    }

    @org.junit.Test
    fun aScaleThatNoLongerFitsIsNotKept() {
        org.junit.Assert.assertEquals(0.86f, HomeFit.settle(previous = 0.80f, computed = 0.86f, mayGrow = false) { false }, 0f)
    }
}
