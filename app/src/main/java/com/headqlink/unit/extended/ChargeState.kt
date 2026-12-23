package com.headqlink.unit.extended

/**
 * What the car's charging signal (AutoSDK 38) means. Read on a real C10 (22/12): a fast charge sends 7 on
 * plugging in and then 3 until the end (26 → 46 % in 7 min), a home charge sends 2, driving sends 5 when
 * energy goes back to the battery, and 0 is unplugged. Before, 3 was taken as «charge complete», so fast
 * charges were never recorded, and home charges (2) were labelled as fast.
 */
object ChargeState {
    const val UNPLUGGED = 0
    const val PLUGGED = 7

    fun isDc(code: Int): Boolean = code == 3
    fun isAc(code: Int): Boolean = code == 1 || code == 2
    fun isCharging(code: Int): Boolean = isAc(code) || isDc(code)

    /**
     * The cloud repeats its last value for minutes (it kept 9.7 kW from the drive during a 140 kW charge), so
     * its power only counts when it fits the kind of charge.
     */
    fun plausibleCloudKw(code: Int, kw: Double): Boolean = when {
        kw.isNaN() -> false
        isDc(code) -> kw in 20.0..400.0
        isAc(code) -> kw in 1.2..23.0
        else -> false
    }
}

/**
 * Charging power measured by the car itself: energy gained between two battery level steps. Only the moments
 * the level changes count, so its coarse steps (0.5–1 %) do not make the figure jump.
 */
class ChargePowerMeter(private val windowMs: Long = 120_000L) {
    private val steps = ArrayDeque<Pair<Long, Double>>()
    private var lastKwh = Double.NaN

    fun reset() {
        steps.clear()
        lastKwh = Double.NaN
    }

    /** Adds a reading and returns the measured kW, or NaN until two steps have been seen. */
    fun add(nowMs: Long, kwh: Double): Double {
        if (kwh.isNaN()) return current(nowMs)
        if (lastKwh.isNaN()) {
            lastKwh = kwh
        } else if (kwh > lastKwh + 0.02) {
            lastKwh = kwh
            steps.addLast(nowMs to kwh)
            while (steps.size > 2 && steps.first().first < nowMs - windowMs) steps.removeFirst()
        }
        return current(nowMs)
    }

    private fun current(nowMs: Long): Double {
        if (steps.size < 2) return Double.NaN
        val (t0, k0) = steps.first()
        val (t1, k1) = steps.last()
        val stepMs = (t1 - t0) / (steps.size - 1)
        // The level has stopped rising at the pace seen: let the figure fall instead of freezing it.
        val end = if (nowMs - t1 > stepMs * 3 / 2) nowMs else t1
        val hours = (end - t0) / 3_600_000.0
        return if (hours <= 0.0) Double.NaN else ((k1 - k0) / hours).coerceIn(0.0, 400.0)
    }
}
