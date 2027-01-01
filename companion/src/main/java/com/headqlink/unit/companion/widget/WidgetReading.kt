package com.headqlink.unit.companion.widget

/** When what the widget shows is old enough to read the car again. */
internal object WidgetReading {
    const val MAX_AGE_MS = 3 * 60_000L

    /** [lastTryMs] keeps a failing account from being asked at every unlock. */
    fun isOld(wallMs: Long, fetchedAtMs: Long, nowMs: Long, lastTryMs: Long): Boolean {
        if (lastTryMs > 0L && nowMs - lastTryMs < MAX_AGE_MS) return false
        val age = wallMs - fetchedAtMs
        return fetchedAtMs <= 0L || age < 0L || age >= MAX_AGE_MS
    }
}
