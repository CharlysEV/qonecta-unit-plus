package com.andrerinas.openheadunit.decoder

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class PeakLimiterTest {

    private val rate = 48000

    private fun sine(hz: Double, peak: Double, seconds: Double = 1.0): ByteArray {
        val n = (rate * seconds).toInt()
        val b = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (sin(2 * PI * hz * i / rate) * peak * 32767).toInt()
            b[i * 2] = v.toByte(); b[i * 2 + 1] = (v shr 8).toByte()
        }
        return b
    }

    private fun samples(b: ByteArray) = DoubleArray(b.size / 2) { ((b[it * 2 + 1].toInt() shl 8) or (b[it * 2].toInt() and 0xFF)).toDouble() }

    /** Energy left after removing the fundamental, relative to the whole, in dB (last half second). */
    private fun distortionDb(b: ByteArray, hz: Double): Double {
        val s = samples(b)
        val from = s.size / 2
        var re = 0.0; var im = 0.0; var total = 0.0
        for (i in from until s.size) {
            val w = 2 * PI * hz * i / rate
            re += s[i] * cos(w); im += s[i] * sin(w); total += s[i] * s[i]
        }
        val n = s.size - from
        val fundamental = 2 * (re * re + im * im) / n
        return 10 * log10(((total - fundamental).coerceAtLeast(1e-9)) / total)
    }

    /** The per-sample soft knee used until 20/12. */
    private fun knee(b: ByteArray, gain: Double): ByteArray {
        val out = b.copyOf()
        for (i in 0 until out.size - 1 step 2) {
            val sample = (out[i + 1].toInt() shl 8) or (out[i].toInt() and 0xFF)
            val c = (sample * gain).toInt().coerceIn(-163840, 163840)
            val m = when {
                c > 22528 -> 22528 + ((c - 22528) * 10239) / ((c - 22528) + 20478)
                c < -22528 -> -(22528 + ((-c - 22528) * 10239) / ((-c - 22528) + 20478))
                else -> c
            }
            out[i] = m.toByte(); out[i + 1] = (m shr 8).toByte()
        }
        return out
    }

    private fun limit(b: ByteArray, gain: Double): ByteArray {
        val out = b.copyOf()
        val lim = PeakLimiter(rate, 1)
        var off = 0
        while (off < out.size) {
            val len = minOf(1920, out.size - off)
            lim.process(out, off, len, gain)
            off += len
        }
        return out
    }

    @Test
    fun at300PercentTheLimiterIsFarCleanerThanTheOldKnee() {
        // A normal song level (−10 dBFS) at 300 %: the case that hissed in the B10.
        val input = sine(1000.0, 0.32)
        val old = distortionDb(knee(input, 3.0), 1000.0)
        val new = distortionDb(limit(input, 3.0), 1000.0)
        assertTrue("old ${"%.1f".format(old)} dB, new ${"%.1f".format(new)} dB", new < old - 20)
        assertTrue("new ${"%.1f".format(new)} dB", new < -40)
    }

    @Test
    fun itNeverPassesTheCeiling() {
        for (g in doubleArrayOf(1.5, 3.0, 5.0)) {
            val peak = samples(limit(sine(80.0, 0.9), g)).maxOf { abs(it) }
            assertTrue("gain $g peak $peak", peak <= PeakLimiter.CEILING * 1.002)
        }
    }

    @Test
    fun quietMusicIsJustMadeLouder() {
        // −30 dBFS at 300 % stays under the ceiling: exactly 3× louder, untouched.
        val input = sine(440.0, 0.03)
        val inRms = sqrt(samples(input).let { s -> s.sumOf { it * it } / s.size })
        val outRms = sqrt(samples(limit(input, 3.0)).let { s -> s.sumOf { it * it } / s.size })
        assertTrue(abs(20 * log10(outRms / inRms) - 20 * log10(3.0)) < 0.2)
        assertTrue(distortionDb(limit(input, 3.0), 440.0) < -60)
    }
}
