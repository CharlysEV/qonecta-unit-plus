package com.headqlink.unit.extended

/**
 * How the split view shares the screen between Android Auto and the Qonecta panel (#163).
 * Android Auto always keeps the bigger part: 50:50, 60:40 or 70:30.
 */
object SplitShare {
    const val EVEN = 50
    // #163: also the panel bigger (40:60, 30:70), for drivers who only use Android Auto to navigate.
    val STEPS = listOf(50, 60, 70, 40, 30)

    /** Any stored value back to one of [STEPS]. */
    fun valid(pct: Int): Int = if (pct in STEPS) pct else EVEN

    /** The next one, round again after the last: what the rail button does. */
    fun next(pct: Int): Int = STEPS[(STEPS.indexOf(valid(pct)) + 1) % STEPS.size]

    /**
     * The panel's part of the width next to the rail. 50:50 keeps the 48 % it always had (a little
     * under half, so Android Auto never ends up narrower than the panel).
     */
    fun panelFraction(aaPct: Int): Float = when (valid(aaPct)) {
        EVEN -> 0.48f
        else -> (100 - valid(aaPct)) / 100f
    }

    /** "70:30", as on the rail. */
    fun label(aaPct: Int): String = "${valid(aaPct)}:${100 - valid(aaPct)}"
}
