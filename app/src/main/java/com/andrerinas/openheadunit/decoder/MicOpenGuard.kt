package com.andrerinas.openheadunit.decoder

/**
 * Stops asking for the car's microphone for a while when the car's audio service struggles with it.
 *
 * Opening it again and again while that service hangs or dies can keep the service down, and the car's
 * screen suffers with it. One slow or failed opening is enough to wait. Android Auto and CarPlay share it:
 * it is the same microphone.
 */
object MicOpenGuard {
    const val SLOW_OPEN_MS = 2_000L
    const val PAUSE_MS = 60_000L

    private var pausedUntilMs = Long.MIN_VALUE
    private var lastReason = ""

    private fun clockMs() = System.nanoTime() / 1_000_000L

    /** Why not to open it now, or null when it is fine. */
    @Synchronized
    fun blockedReason(nowMs: Long = clockMs()): String? =
        if (nowMs < pausedUntilMs) "$lastReason; again in ${(pausedUntilMs - nowMs + 999) / 1000}s" else null

    /** After each opening. Returns the reason when it starts a pause, for the log. */
    @Synchronized
    fun opened(ok: Boolean, tookMs: Long, nowMs: Long = clockMs()): String? = when {
        !ok -> pause("it did not open", nowMs)
        tookMs > SLOW_OPEN_MS -> pause("it took $tookMs ms to open", nowMs)
        else -> null
    }

    /** The audio service died with the microphone open. */
    @Synchronized
    fun serviceDied(nowMs: Long = clockMs()): String = pause("the car's audio service died", nowMs)

    private fun pause(reason: String, nowMs: Long): String {
        lastReason = reason
        pausedUntilMs = nowMs + PAUSE_MS
        return "$reason; the microphone rests ${PAUSE_MS / 1000}s"
    }

    @Synchronized
    internal fun resetForTest() {
        pausedUntilMs = Long.MIN_VALUE
        lastReason = ""
    }
}
