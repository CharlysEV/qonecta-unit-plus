package com.andrerinas.openheadunit.utils

import android.os.SystemClock

/**
 * What the wireless link really delivers, in quarter-second steps.
 *
 * The C10 scans for Wi-Fi networks every 10.0 s and the main picture drops from ~29 to ~14 fps in the
 * 5 s before each scan ends (22-23/12, every C10 log we have). The 5 s throughput windows cannot say
 * whether the link goes silent or only narrows, and the cure is different: silence needs a deeper
 * cushion, a narrow link needs a wider receive window or fewer bits. [onBytes] runs on the reader
 * thread for every read, so it only adds to a slot of a fixed ring.
 */
object LinkMeter {
    const val SLOT_MS = 250L
    private const val SLOTS = 80 // 20 s

    private val bytes = IntArray(SLOTS)
    private val slotId = LongArray(SLOTS)
    private var lastReadMs = 0L
    private var maxGapMs = 0L

    /** Music dropouts of this wireless session; see [musicReserveMs]. */
    @Volatile var musicDropouts = 0

    @Synchronized
    fun reset() {
        bytes.fill(0); slotId.fill(0L); lastReadMs = 0L; maxGapMs = 0L; musicDropouts = 0
    }

    @Synchronized
    fun onBytes(count: Int, nowMs: Long = SystemClock.elapsedRealtime()) {
        if (lastReadMs > 0L) maxGapMs = maxOf(maxGapMs, nowMs - lastReadMs)
        lastReadMs = nowMs
        val id = nowMs / SLOT_MS
        val i = (id % SLOTS).toInt()
        if (slotId[i] != id) { slotId[i] = id; bytes[i] = 0 }
        bytes[i] += count
    }

    /**
     * The last [slots] quarter seconds in KB, oldest first, and the longest silence since the last call.
     * Null when nothing came in, so an idle or cabled car logs nothing.
     */
    @Synchronized
    fun snapshot(slots: Int = 40, nowMs: Long = SystemClock.elapsedRealtime()): String? {
        val last = nowMs / SLOT_MS
        val kb = IntArray(slots) { n ->
            val id = last - slots + n
            val i = (id % SLOTS).toInt()
            if (id >= 0 && slotId[i] == id) (bytes[i] + 512) / 1024 else 0
        }
        val gap = maxGapMs
        maxGapMs = 0L
        if (kb.all { it == 0 }) return null
        return "KB/250ms=${kb.joinToString(",")} total=${kb.sum()}KB longestSilence=${gap}ms"
    }

    /**
     * Reserve of music for the next track. The driver's own choice stands until it costs a dropout: with 0 s the
     * music broke 8 times in 15 min of wireless, with 1 s none in 9 (23/12), so after the first dropout of the
     * session the next track starts with at least 1 s. Auto (-1) already keeps more than that.
     */
    fun musicReserveMs(chosenMs: Int, dropouts: Int = musicDropouts): Int =
        if (chosenMs in 0 until SAFE_RESERVE_MS && dropouts > 0) SAFE_RESERVE_MS else chosenMs

    const val SAFE_RESERVE_MS = 1000
}
