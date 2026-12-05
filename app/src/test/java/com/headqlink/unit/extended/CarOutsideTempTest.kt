package com.headqlink.unit.extended

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The panel shows the car's own outside temperature, not the internet forecast, once the car gave it. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
class CarOutsideTempTest {

    private val t0 = 1_796_328_000_000L
    private val forecast = 7.2

    @Test
    fun theCarReadingSurvivesThePollThatAnswersZero() {
        val t = CarOutsideTemp()
        assertTrue(t.offer(4.0, t0, forecast))
        // Next polls: tx 43 answers 0.0 (all climate probes at zero -> NaN, or cabin set -> 0.0).
        assertFalse(t.offer(Double.NaN, t0 + 5_000, forecast, pushedByCar = false))
        assertFalse(t.offer(0.0, t0 + 10_000, forecast, pushedByCar = false))
        assertEquals(4.0, t.current(t0 + 10 * 60_000), 0.0)
        assertEquals(10 * 60_000L, t.ageMs(t0 + 10 * 60_000))
    }

    @Test
    fun noMoreJumpingBetweenTheCarAndTheForecast() {
        // 04/12 driving: the rail went 8, 3, 8, 3… (forecast 8, car push 3, poll wiping it).
        val t = CarOutsideTemp()
        val forecastNow = 8.0
        val shown = mutableListOf<Double>()
        for (i in 0 until 12) {
            val now = t0 + i * 5_000L
            if (i % 4 == 0) t.offer(3.0, now, forecastNow, pushedByCar = true)
            t.offer(Double.NaN, now + 1, forecastNow, pushedByCar = false)
            shown += t.current(now + 1).takeIf { !it.isNaN() } ?: forecastNow
        }
        assertTrue(shown.toString(), shown.all { it == 3.0 })
    }

    @Test
    fun zeroOnlyCountsWhenItIsReallyNearFreezing() {
        assertFalse("7 °C forecast: a bare 0.0 is the empty answer", CarOutsideTemp().offer(0.0, t0, forecast))
        assertFalse("nothing to compare with", CarOutsideTemp().offer(0.0, t0))
        assertTrue(CarOutsideTemp().offer(0.0, t0, 1.5))
        val nearZero = CarOutsideTemp().apply { offer(1.0, t0, forecast) }
        assertFalse("from the poll 0.0 is always the empty answer", nearZero.offer(0.0, t0 + 30_000, 1.0, pushedByCar = false))
        assertTrue("the car itself was at 1 °C", nearZero.offer(0.0, t0 + 60_000, forecast))
        assertEquals(0.0, nearZero.current(t0 + 60_000), 0.0)
    }

    @Test
    fun anOldReadingGivesWayToTheForecast() {
        val t = CarOutsideTemp()
        t.offer(4.0, t0, forecast)
        val later = t0 + CarOutsideTemp.MAX_AGE_MS + 1
        assertTrue(t.current(later).isNaN())
        assertEquals(-1L, t.ageMs(later))
        assertTrue("a clock going backwards is not trusted", t.current(t0 - 1).isNaN())
    }

    @Test
    fun theReadingIsKeptAcrossARestart() {
        val context = RuntimeEnvironment.getApplication()
        CarOutsideTemp().apply { offer(4.5, t0, forecast); save(context) }
        val restarted = CarOutsideTemp().apply { restore(context) }
        assertEquals(4.5, restarted.current(t0 + 30 * 60_000), 0.0)
    }

    @Test
    fun thePanelUsesTheCarValueBeforeTheForecast() {
        val snap = SafeLeapBatteryProbe.VehicleSnapshot(tempExteriorC = 4.0)
        assertEquals(4.0, snap.effectiveExteriorTempC, 0.0)
    }
}
