package com.headqlink.unit.extended

import android.content.Context
import kotlin.math.abs

/**
 * The car's own outside temperature, remembered between the moments the C10 reports it.
 *
 * On the European C10 the AutoSDK pushes the real reading now and then (callback 21, 0.5 °C steps),
 * but the 5-second poll of tx 43 answers 0.0 ("not populated") and wiped it out within seconds, so
 * the panel fell back to the internet forecast (03/12: car 4 °C, panel 7 °C from Open-Meteo).
 *
 * A real reading is kept for [maxAgeMs]. A bare 0.0 never counts from the poll (that is its empty
 * answer); pushed by the car it counts only when believable: the last car reading, or the forecast
 * when there is none, is already near zero.
 */
class CarOutsideTemp(private val maxAgeMs: Long = MAX_AGE_MS) {

    @Volatile
    var lastC: Double = Double.NaN
        private set

    @Volatile
    var lastWallMs: Long = 0L
        private set

    /**
     * Offers a normalised reading from the car. [pushedByCar] is true for the car's own callback and
     * false for the poll. Returns true when it was taken as a real value.
     */
    @Synchronized
    fun offer(readingC: Double, wallMs: Long, forecastC: Double = Double.NaN, pushedByCar: Boolean = true): Boolean {
        if (readingC.isNaN() || readingC !in -45.0..60.0) return false
        if (readingC == 0.0 && (!pushedByCar || !zeroIsBelievable(wallMs, forecastC))) return false
        lastC = readingC
        lastWallMs = wallMs
        return true
    }

    /** The car's last real reading while it is recent enough, otherwise NaN. */
    fun current(wallMs: Long): Double {
        val c = lastC
        return if (!c.isNaN() && wallMs - lastWallMs in 0..maxAgeMs) c else Double.NaN
    }

    /** Milliseconds since the car last reported it, or -1 when there is no usable reading. */
    fun ageMs(wallMs: Long): Long = if (current(wallMs).isNaN()) -1L else wallMs - lastWallMs

    @Synchronized
    fun restore(context: Context) {
        val p = prefs(context)
        if (!p.contains(KEY_C)) return
        val c = p.getFloat(KEY_C, Float.NaN).toDouble()
        val at = p.getLong(KEY_AT, 0L)
        if (!c.isNaN() && at > lastWallMs) {
            lastC = c
            lastWallMs = at
        }
    }

    /** Saves the reading so a restart shortly after (car off and on) still shows the car's value. */
    fun save(context: Context) {
        val c = lastC
        if (c.isNaN()) return
        prefs(context).edit().putFloat(KEY_C, c.toFloat()).putLong(KEY_AT, lastWallMs).apply()
    }

    private fun zeroIsBelievable(wallMs: Long, forecastC: Double): Boolean {
        val known = current(wallMs)
        val hint = if (!known.isNaN()) known else forecastC
        return !hint.isNaN() && abs(hint) <= ZERO_HINT_C
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    companion object {
        /** Long enough to bridge the car's silences while driving, short enough not to show yesterday's. */
        const val MAX_AGE_MS = 2 * 60 * 60 * 1000L
        const val ZERO_HINT_C = 3.0
        /** Saving on every 5-second poll is pointless: once a minute is enough. */
        const val SAVE_EVERY_MS = 60_000L
        private const val PREFS = "qu_car_outside_temp"
        private const val KEY_C = "c"
        private const val KEY_AT = "at"
    }
}
