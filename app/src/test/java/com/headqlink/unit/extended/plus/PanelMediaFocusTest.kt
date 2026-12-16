package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.plus.PanelMediaFocus.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #191: Android Auto's music had no sound after a video of the Web tab. */
class PanelMediaFocusTest {

    private fun step(quiet: Int, heard: Int = 5, front: Boolean = true, call: Boolean = false, lost: Long = 10_000L) =
        PanelMediaFocus.step(quiet, heard, front, call, lost)

    @Test
    fun `the sound goes back once our video has been quiet for a while`() {
        assertEquals(Step.WAIT, step(quiet = 0))
        assertEquals(Step.WAIT, step(quiet = PanelMediaFocus.QUIET_LOOKS - 1))
        assertEquals(Step.GIVE_BACK, step(quiet = PanelMediaFocus.QUIET_LOOKS))
    }

    /** The car's radio can be silent for Android: never resume the phone on top of it. */
    @Test
    fun `silence from the start is not our video finishing`() {
        assertEquals(Step.WAIT, step(quiet = 60, heard = 0))
        assertEquals(Step.WAIT, step(quiet = 60, heard = 1))
    }

    @Test
    fun `another app in front or a call keeps the phone quiet`() {
        assertEquals(Step.STOP, step(quiet = 60, front = false))
        assertEquals(Step.WAIT, step(quiet = 60, call = true))
        assertEquals(Step.STOP, step(quiet = 0, lost = PanelMediaFocus.MAX_WAIT_MS + 1))
    }

    @Test
    fun `open players are tracked one by one`() {
        PanelMediaFocus.set("web", true)
        PanelMediaFocus.set("tv", true)
        PanelMediaFocus.set("web", false)
        assertTrue(PanelMediaFocus.anyOpen())
        PanelMediaFocus.set("tv", false)
        assertFalse(PanelMediaFocus.anyOpen())
    }
}
