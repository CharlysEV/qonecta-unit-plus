package com.headqlink.unit.extended.plus

/** Sizes the «A» button of the browser tab goes through (#109). Pure and unit-tested. */
object WebTextZoom {
    val STEPS = listOf(100, 125, 150, 175, 200)

    fun valid(percent: Int): Int = if (percent in STEPS) percent else STEPS.first()

    fun next(percent: Int): Int = STEPS[(STEPS.indexOf(valid(percent)) + 1) % STEPS.size]

    fun label(percent: Int): String = if (percent == 100) "A+" else "A $percent %"
}
