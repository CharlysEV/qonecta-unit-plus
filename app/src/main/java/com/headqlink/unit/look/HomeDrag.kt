package com.headqlink.unit.look

import kotlin.math.abs
import kotlin.math.min

/**
 * The arithmetic of dragging things on the home screen, apart from any view so it can be tested.
 *
 * Two things went wrong when it lived inside the editor: a touch inside the connection card always
 * took the whole card (it is listed after its two halves), so the halves showed a handle and never
 * moved; and a big block had to be carried to the middle of its neighbour, which for the two
 * sections of the home is off the screen.
 */
internal object HomeDrag {

    /** Where an item lies along the line its group is laid on (left..right or top..bottom). */
    class Box(val key: String, val start: Float, val end: Float) {
        val center: Float get() = (start + end) / 2f
    }

    /**
     * Which of the items under the finger a drag takes. Sideways it takes the one that moves
     * sideways, up and down the one that moves up and down; with only one kind, the smallest.
     */
    fun <T> pick(candidates: List<T>, area: (T) -> Float, horizontal: (T) -> Boolean, dx: Float, dy: Float): T? {
        if (candidates.isEmpty()) return null
        val sideways = abs(dx) >= abs(dy)
        val along = candidates.filter { horizontal(it) == sideways }
        return along.ifEmpty { candidates }.minByOrNull(area)
    }

    /**
     * The slot (0..others.size) the dragged item would land in with the finger at [pos]. A
     * neighbour gives way once the finger is [reach] inside it (or half of it, if it is small),
     * not at its middle. [others] go in the order they are on screen, without the dragged item.
     */
    fun slot(dragged: Box, others: List<Box>, pos: Float, reach: Float): Int = others.count { o ->
        val r = min((o.end - o.start) / 2f, reach)
        if (o.center < dragged.center) pos > o.end - r else pos > o.start + r
    }
}
