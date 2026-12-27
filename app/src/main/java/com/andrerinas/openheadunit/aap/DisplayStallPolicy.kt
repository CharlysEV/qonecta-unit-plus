package com.andrerinas.openheadunit.aap

/**
 * Whether the view has stopped showing a stream that is really flowing (issue #650).
 *
 * Android Auto sends nothing while its screen does not change: with a web page on top of it the
 * stream is a few frames every ten or fifteen seconds. Those pauses look like "long frames" to the
 * view, and the first frame after one arrives with the last drawing already many seconds old. Both
 * used to be taken for a frozen display on a healthy car (forum #228): the view was rebuilt, then
 * switched to another renderer, and the driver got a question over the page they were reading.
 *
 * So the stream must have been flowing without a pause for the whole period that is judged.
 */
object DisplayStallPolicy {

    const val FREEZE_MS = 5000L
    const val WINDOW_MS = 10000L

    /** Long frames last over 1.2 s each, so no more than eight fit in the window. */
    const val COLLAPSE_LONG_FRAMES = 4L

    fun isFrozen(sinceDrawnMs: Long, inputFlowingMs: Long): Boolean =
        sinceDrawnMs >= FREEZE_MS && inputFlowingMs >= FREEZE_MS

    fun isCollapsed(longFramesInWindow: Long, inputFlowingMs: Long): Boolean =
        longFramesInWindow >= COLLAPSE_LONG_FRAMES && inputFlowingMs >= WINDOW_MS
}
