package com.shilapi.xcertplay.media

import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import java.io.Closeable

/**
 * Takes the caller's own voice out of what the car's microphone sends back on a CarPlay call: compares it
 * with what the speakers are playing ([EchoReference]) and cancels it ([SpeexEchoCanceller]).
 *
 * Android's own canceller is switched off while this one runs, since two in a row eat the voice, and
 * comes back if this one stops working. The capture clock and the order of the steps follow DiPlay
 * (GPL-3.0). Used from the capture thread only, except [close].
 */
internal class CallEchoPath private constructor(
    private val reference: EchoReference,
    private val canceller: CallEchoCanceller,
    private val sampleRate: Int,
    private val note: (String) -> Unit,
) : Closeable {
    private val played = ShortArray(canceller.frameSamples)
    private val timestamp = AudioTimestamp()
    private var samplesRead = 0L
    private var lastReadSamples = 0
    private var lastReadEndNs = 0L
    private var platform: List<AudioEffect> = emptyList()
    @Volatile private var active = true

    /** Call for every recorder before it starts recording. False: leave the car's own processing alone. */
    @Synchronized
    fun attach(sessionId: Int): Boolean {
        if (!active) return false
        releasePlatform()
        samplesRead = 0L
        val aecThere = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(true)
        val aec = if (aecThere) switchedOff { AcousticEchoCanceler.create(sessionId) } else null
        if (aecThere && aec == null) {
            note("echo canceller skipped: Android's own could not be switched off")
            stop()
            return false
        }
        val noise = switchedOff { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(sessionId) else null }
        platform = listOfNotNull(aec, noise)
        note("echo canceller on rate=$sampleRate androidAec=${aecThere}")
        return true
    }

    fun onRead(recorder: AudioRecord, samples: Int) {
        samplesRead += samples
        lastReadSamples = samples
        val stamped = runCatching {
            recorder.getTimestamp(timestamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
        }.getOrDefault(false)
        lastReadEndNs = if (stamped && timestamp.nanoTime > 0) {
            timestamp.nanoTime + (samplesRead - timestamp.framePosition) * NS_PER_SECOND / sampleRate
        } else {
            System.nanoTime() - FALLBACK_LATENCY_NS
        }
    }

    /** Cleans [frame] in place; it ends [samplesIntoRead] samples into the latest read. */
    @Synchronized
    fun process(frame: ByteArray, samplesIntoRead: Int) {
        if (!active) return
        val endNs = lastReadEndNs - (lastReadSamples - samplesIntoRead).coerceAtLeast(0) * NS_PER_SECOND / sampleRate
        // Slightly ahead, so the speaker latency the clock misses stays inside the filter's tail.
        reference.read(played, endNs + REFERENCE_LEAD_NS)
        val done = try {
            canceller.process(frame, played)
        } catch (error: RuntimeException) {
            false
        } catch (error: LinkageError) {
            false
        }
        if (!done) {
            note("echo canceller stopped working; back to Android's own")
            stop()
            platform.forEach { runCatching { it.setEnabled(true) } }
        }
    }

    private fun stop() {
        active = false
        canceller.close()
    }

    private fun switchedOff(create: () -> AudioEffect?): AudioEffect? {
        val effect = runCatching(create).getOrNull() ?: return null
        val off = runCatching { effect.setEnabled(false) == AudioEffect.SUCCESS && !effect.enabled }.getOrDefault(false)
        if (!off) runCatching { effect.release() }
        return effect.takeIf { off }
    }

    private fun releasePlatform() {
        platform.forEach { runCatching { it.release() } }
        platform = emptyList()
    }

    @Synchronized
    override fun close() {
        stop()
        releasePlatform()
    }

    companion object {
        const val CALL_AUDIO_TYPE = "telephony"
        private const val TAIL_MILLIS = 250
        private const val REFERENCE_LEAD_NS = 30_000_000L
        private const val FALLBACK_LATENCY_NS = 20_000_000L
        private const val NS_PER_SECOND = 1_000_000_000L

        fun create(
            reference: EchoReference?,
            audioType: String?,
            sampleRate: Int,
            channels: Int,
            frameBytes: Int,
            note: (String) -> Unit,
            cancellers: (Int, Int, Int) -> CallEchoCanceller? = { frame, rate, tail -> SpeexEchoCanceller.create(frame, rate, tail) },
        ): CallEchoPath? {
            if (reference == null || audioType != CALL_AUDIO_TYPE) return null
            if (channels != 1 || sampleRate != reference.sampleRate) {
                note("echo canceller skipped rate=$sampleRate speaker=${reference.sampleRate} channels=$channels")
                return null
            }
            val canceller = cancellers(frameBytes / 2, sampleRate, TAIL_MILLIS)
            if (canceller == null) note("echo canceller unavailable")
            return canceller?.let { CallEchoPath(reference, it, sampleRate, note) }
        }
    }
}
