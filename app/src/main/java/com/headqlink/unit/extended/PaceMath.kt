package com.headqlink.unit.extended

import kotlin.math.roundToInt

/**
 * Pace ("ritmómetro", #119): time per km (or mile) instead of distance per hour. It shows how little each extra
 * 10 km/h saves at speed: 3:00 min/km at 20 km/h but 0:30 at 120, and +10 at 120 only gains 2 s per km.
 */
object PaceMath {
    /** Below this the pace is minutes long and jumps around: shown as a dash. */
    private const val MIN_SPEED = 3.0

    /** Seconds per distance unit at [speed] (distance units per hour), or null when (nearly) stopped. */
    fun secondsPerUnit(speed: Double): Double? =
        if (speed.isNaN() || speed < MIN_SPEED) null else 3600.0 / speed

    /** Seconds per distance unit saved by going [extra] faster than [speed], or null when (nearly) stopped. */
    fun gainSecondsPerUnit(speed: Double, extra: Double): Double? {
        val now = secondsPerUnit(speed) ?: return null
        return now - 3600.0 / (speed + extra)
    }

    /** "m:ss", or "—" with no pace. */
    fun format(seconds: Double?): String {
        if (seconds == null) return "—"
        val total = seconds.roundToInt()
        return "%d:%02d".format(total / 60, total % 60)
    }
}
