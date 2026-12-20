package com.headqlink.unit.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * «Mejoras de sonido» done in our own code on the music PCM, instead of Android's audio effects.
 *
 * Android's stock effects turned the music DOWN when switched on (C10 19/12, B10 20/12: «half the
 * volume»), because each car's effect bundle pays for its boosts by lowering everything, and that
 * cannot be measured or undone from the app. Here nothing is ever lowered: the equalizer, bass and
 * extra volume only add, the stereo width keeps the centre, and the result goes through the same
 * look-ahead limiter ([com.andrerinas.openheadunit.decoder.PeakLimiter]) that the volume above
 * 100 % uses with the improvements off, so both paths are measured the same way. (A per-sample soft
 * knee was used for a few hours on 20/12: louder on paper, but at 300 % it hissed in the B10.) The
 * driver's own Android Auto volume (up to 500 %) is applied here too, before the limiter, so there
 * is a single limiting stage in the chain.
 *
 * One instance per music track (it keeps filter state); 16-bit little-endian interleaved PCM,
 * mono or stereo. Pure: unit-tested on the PC.
 */
class SoundDsp(private val sampleRate: Int, private val channels: Int) {

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        // Per-channel state (direct form I).
        val x1 = DoubleArray(2); val x2 = DoubleArray(2); val y1 = DoubleArray(2); val y2 = DoubleArray(2)

        fun run(ch: Int, x: Double): Double {
            val y = b0 * x + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
            x2[ch] = x1[ch]; x1[ch] = x; y2[ch] = y1[ch]; y1[ch] = y
            return y
        }
    }

    private var filters: List<Biquad> = emptyList()
    private var width = 1.0
    private var makeup = 1.0
    private var active = false
    private var tune: SoundFxTuning.Tune? = null


    /** The style to play, or null to pass the music through untouched (apart from the volume). */
    fun configure(newTune: SoundFxTuning.Tune?) {
        if (newTune == tune) return
        tune = newTune
        if (newTune == null) {
            active = false
            filters = emptyList()
            width = 1.0
            makeup = 1.0
            return
        }
        val t = newTune.clamped()
        val list = ArrayList<Biquad>(7)
        // The five curve points: shelves at the ends, bells in the middle. Only boosts are used for
        // the bells and shelves; a point below 0 dB is a gentle cut that never lowers the overall level
        // much, and the extra volume below makes up for it.
        shelf(low = true, hz = 80.0, db = t.curveMb[0] / 100.0)?.let(list::add)
        bell(hz = 230.0, q = 0.9, db = t.curveMb[1] / 100.0)?.let(list::add)
        bell(hz = 910.0, q = 0.9, db = t.curveMb[2] / 100.0)?.let(list::add)
        bell(hz = 3600.0, q = 0.9, db = t.curveMb[3] / 100.0)?.let(list::add)
        shelf(low = false, hz = 10000.0, db = t.curveMb[4] / 100.0)?.let(list::add)
        // Bass boost: up to +8 dB below ~100 Hz.
        shelf(low = true, hz = 100.0, db = t.bass / SoundFxTuning.STRENGTH_MAX.toDouble() * 8.0)?.let(list::add)
        filters = list
        width = 1.0 + 0.8 * t.wide / SoundFxTuning.STRENGTH_MAX.toDouble()
        makeup = 10.0.pow(t.loudMb / 2000.0)
        active = true
    }

    /**
     * Processes [length] bytes of [buf] from [offset] in place. [volume] is the driver's Android
     * Auto volume (1.0 = 100 %, up to 5.0).
     */
    fun process(buf: ByteArray, offset: Int, length: Int, volume: Float) {
        val frameBytes = 2 * channels
        val frames = length / frameBytes
        val pre = (if (active) makeup else 1.0) * volume
        val shaping = pre > 1.0001 || (active && (filters.isNotEmpty() || width != 1.0))
        var p = offset
        val n = channels.coerceAtMost(2)
        val s = DoubleArray(n)
        for (f in 0 until frames) {
            for (c in 0 until channels.coerceAtMost(2)) {
                val i = p + c * 2
                s[c] = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toDouble()
            }
            if (active) {
                for (c in 0 until channels.coerceAtMost(2)) {
                    var v = s[c]
                    for (bq in filters) v = bq.run(c, v)
                    s[c] = v
                }
                if (channels == 2 && width != 1.0) {
                    val mid = (s[0] + s[1]) * 0.5
                    val side = (s[0] - s[1]) * 0.5 * width
                    s[0] = mid + side
                    s[1] = mid - side
                }
            }
            for (c in 0 until n) s[c] *= pre
            // Untouched music (natural style at 100 %) is not limited, as with the improvements off.
            if (shaping) limiter.frame(s)
            for (c in 0 until n) {
                val out = s[c].toInt().coerceIn(-32768, 32767)
                val i = p + c * 2
                buf[i] = (out and 0xFF).toByte()
                buf[i + 1] = (out shr 8).toByte()
            }
            p += frameBytes
        }
    }

    /** The same look-ahead limiter as the plain volume above 100 % (AudioTrackWrapper). */
    private val limiter = com.andrerinas.openheadunit.decoder.PeakLimiter(sampleRate, channels.coerceIn(1, 2))

    private fun bell(hz: Double, q: Double, db: Double): Biquad? {
        if (abs(db) < 0.05 || hz >= sampleRate * 0.45) return null
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * hz / sampleRate
        val alpha = sin(w0) / (2 * q)
        val cosw = cos(w0)
        val a0 = 1 + alpha / a
        return Biquad(
            (1 + alpha * a) / a0, (-2 * cosw) / a0, (1 - alpha * a) / a0,
            (-2 * cosw) / a0, (1 - alpha / a) / a0,
        )
    }

    private fun shelf(low: Boolean, hz: Double, db: Double): Biquad? {
        if (abs(db) < 0.05 || hz >= sampleRate * 0.45) return null
        val a = 10.0.pow(db / 40.0)
        val w0 = 2 * PI * hz / sampleRate
        val cosw = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0)
        val sa = 2 * sqrt(a) * alpha
        return if (low) {
            val a0 = (a + 1) + (a - 1) * cosw + sa
            Biquad(
                a * ((a + 1) - (a - 1) * cosw + sa) / a0,
                2 * a * ((a - 1) - (a + 1) * cosw) / a0,
                a * ((a + 1) - (a - 1) * cosw - sa) / a0,
                -2 * ((a - 1) + (a + 1) * cosw) / a0,
                ((a + 1) + (a - 1) * cosw - sa) / a0,
            )
        } else {
            val a0 = (a + 1) - (a - 1) * cosw + sa
            Biquad(
                a * ((a + 1) + (a - 1) * cosw + sa) / a0,
                -2 * a * ((a - 1) + (a + 1) * cosw) / a0,
                a * ((a + 1) + (a - 1) * cosw - sa) / a0,
                2 * ((a - 1) - (a + 1) * cosw) / a0,
                ((a + 1) - (a - 1) * cosw - sa) / a0,
            )
        }
    }

    companion object {
        /** Highest sample the limiter lets through. */
        const val CEILING = com.andrerinas.openheadunit.decoder.PeakLimiter.CEILING
    }
}
