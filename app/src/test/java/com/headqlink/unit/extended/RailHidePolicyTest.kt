package com.headqlink.unit.extended

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RailHidePolicyTest {

    @Test
    fun `the bar stays where it always was unless the driver turns it off`() {
        assertFalse(RailHidePolicy.hidden(extendedActive = true, alwaysVisible = true, splitActive = false, onProjection = true))
        assertFalse(RailHidePolicy.fullWidth(extendedActive = true, alwaysVisible = true, splitActive = false))
    }

    @Test
    fun `turned off it hides over full-screen Android Auto or CarPlay`() {
        assertTrue(RailHidePolicy.hidden(extendedActive = true, alwaysVisible = false, splitActive = false, onProjection = true))
        assertTrue(RailHidePolicy.fullWidth(extendedActive = true, alwaysVisible = false, splitActive = false))
    }

    @Test
    fun `a panel tab shows the bar but the projection keeps its width behind it`() {
        assertFalse(RailHidePolicy.hidden(extendedActive = true, alwaysVisible = false, splitActive = false, onProjection = false))
        assertTrue(RailHidePolicy.fullWidth(extendedActive = true, alwaysVisible = false, splitActive = false))
    }

    @Test
    fun `the split view keeps the bar and its margins`() {
        assertFalse(RailHidePolicy.hidden(extendedActive = true, alwaysVisible = false, splitActive = true, onProjection = true))
        assertFalse(RailHidePolicy.fullWidth(extendedActive = true, alwaysVisible = false, splitActive = true))
    }

    @Test
    fun `without the Extended panel there is nothing to hide`() {
        assertFalse(RailHidePolicy.hidden(extendedActive = false, alwaysVisible = false, splitActive = false, onProjection = true))
        assertFalse(RailHidePolicy.fullWidth(extendedActive = false, alwaysVisible = false, splitActive = false))
    }
}
