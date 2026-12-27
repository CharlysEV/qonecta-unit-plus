package com.andrerinas.openheadunit.decoder

/**
 * Holds back the frames that follow a codec rebuild until a keyframe comes.
 *
 * A codec rebuilt mid-stream can draw nothing before a keyframe, so the frames in between are lost either way. On
 * the C10's Qualcomm decoder feeding them does harm too: it keeps the time stamp of every frame it discards and puts
 * those old stamps on the pictures it draws later. Seen on 23/12: 1.3 s of such frames and from then on a third of
 * the good pictures were taken for late and skipped; 2.5 s and nearly all of them were; 30 s and the pacing had no
 * usable time at all.
 *
 * Only once this stream has shown a keyframe we recognise, so a phone or codec whose keyframes the scanner misses
 * keeps the old behaviour, and never for longer than [PATIENCE_MS].
 */
class KeyframeGate {
    private var recognised = false
    private var closedSinceMs = 0L
    private var closed = false

    /** The codec was (re)built. */
    @Synchronized
    fun onCodecStarted(nowMs: Long) {
        closed = recognised
        closedSinceMs = nowMs
    }

    @Synchronized
    fun onKeyframeFed() {
        recognised = true
        closed = false
    }

    /** A new phone session: its keyframes have still to be recognised. */
    @Synchronized
    fun onSessionStarted() {
        recognised = false
        closed = false
    }

    @Synchronized
    fun shouldHold(isKeyframe: () -> Boolean, isConfigOnly: () -> Boolean, nowMs: Long): Boolean {
        if (!closed) return false
        if (nowMs - closedSinceMs > PATIENCE_MS) { closed = false; return false }
        return !isConfigOnly() && !isKeyframe()
    }

    /** Whether frames are being held right now. */
    @Synchronized
    fun isHolding(nowMs: Long): Boolean = closed && nowMs - closedSinceMs <= PATIENCE_MS

    companion object {
        const val PATIENCE_MS = 20_000L
    }
}
