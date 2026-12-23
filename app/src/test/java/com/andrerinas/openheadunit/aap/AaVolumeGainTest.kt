package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Test

class AaVolumeGainTest {

    @Test
    fun theLabGoesUpTo500Percent() {
        val lab = AaVolumeGain.LAB_MAX_PCT
        assertEquals(1.0f, AaVolumeGain.gain(0, lab), 0.0001f)
        assertEquals(2.0f, AaVolumeGain.gain(100, lab), 0.0001f)
        assertEquals(3.0f, AaVolumeGain.gain(200, lab), 0.0001f)
        assertEquals(5.0f, AaVolumeGain.gain(400, lab), 0.0001f)
        assertEquals(5.0f, AaVolumeGain.gain(900, lab), 0.0001f)
        assertEquals(0.0f, AaVolumeGain.gain(-150, lab), 0.0001f)
    }

    @Test
    fun publicBuildsStayAt200Percent() {
        // The lab build goes to LAB_MAX_PCT on purpose (0.6.161); only the public one must stop at 200 %.
        val expected = if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) AaVolumeGain.LAB_MAX_PCT else AaVolumeGain.PUBLIC_MAX_PCT
        assertEquals(expected, AaVolumeGain.MAX_PCT)
        assertEquals(2.0f, AaVolumeGain.gain(400, AaVolumeGain.PUBLIC_MAX_PCT), 0.0001f)
        assertEquals(200, AaVolumeGain.pct(400, AaVolumeGain.PUBLIC_MAX_PCT))
    }

    @Test
    fun theScreenShowsThePercentWithinRange() {
        val lab = AaVolumeGain.LAB_MAX_PCT
        assertEquals(100, AaVolumeGain.pct(0, lab))
        assertEquals(300, AaVolumeGain.pct(200, lab))
        assertEquals(500, AaVolumeGain.pct(400, lab))
        assertEquals(500, AaVolumeGain.pct(700, lab))
        assertEquals(0, AaVolumeGain.pct(-120, lab))
    }
}
