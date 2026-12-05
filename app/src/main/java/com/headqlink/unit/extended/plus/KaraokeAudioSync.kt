package com.headqlink.unit.extended.plus

import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.protocol.Channel
import android.content.Context
import kotlin.math.roundToLong

/**
 * Keeps the karaoke in step with what is actually heard. The phone reports where the song is,
 * but the head unit plays it later: everything still waiting in the audio buffer (about 4 s on
 * Wi-Fi, a few hundred ms on USB). That backlog is measured live and subtracted, so the lyrics
 * follow the speakers whatever buffer is in use.
 */
class KaraokeAudioSync(private val context: Context) {

    /** Smoothed backlog in ms; -1 until the first reading. */
    var delayMs: Float = -1f
        private set

    /** Samples the media buffer; call on every tick while following Android Auto. */
    fun sample(): Long {
        val raw = runCatching {
            App.provide(context).audioDecoder.getTrack(Channel.ID_AUD)?.pendingPlaybackMs() ?: -1
        }.getOrDefault(-1)
        delayMs = smooth(delayMs, raw)
        return currentDelayMs()
    }

    fun currentDelayMs(): Long = if (delayMs < 0f) 0L else delayMs.roundToLong()

    companion object {
        /** Share of each new reading: the buffer jitters as Wi-Fi packets arrive, so ~2 s of averaging. */
        internal const val SMOOTHING = 0.05f

        /** No media track (nothing playing through the car) means nothing to wait for. */
        internal fun smooth(prev: Float, raw: Int): Float = when {
            raw < 0 -> if (prev < 0f) -1f else prev
            prev < 0f -> raw.toFloat()
            else -> prev + (raw - prev) * SMOOTHING
        }

        /** Offset applied to the phone position: minus the backlog, plus the user's fine tuning. */
        fun offsetMs(delayMs: Long, fineTuneMs: Long): Long = -delayMs + fineTuneMs
    }
}
