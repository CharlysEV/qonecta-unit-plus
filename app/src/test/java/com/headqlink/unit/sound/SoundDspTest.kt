package com.headqlink.unit.sound

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class SoundDspTest {

    private val rate = 48000

    /** One second of a music-like stereo mix (bass, mids, highs) at the given peak level. */
    private fun music(peak: Double): ByteArray {
        val freqs = doubleArrayOf(55.0, 110.0, 230.0, 910.0, 2500.0, 3600.0, 9000.0)
        val n = rate
        val out = ByteArray(n * 4)
        for (i in 0 until n) {
            var l = 0.0
            var r = 0.0
            freqs.forEachIndexed { k, f ->
                val w = 2 * PI * f * i / rate
                l += sin(w + k) / freqs.size
                r += sin(w + 2 * k) / freqs.size
            }
            val ls = (l * peak * 32767 * 2).toInt().coerceIn(-32768, 32767)
            val rs = (r * peak * 32767 * 2).toInt().coerceIn(-32768, 32767)
            out[i * 4] = ls.toByte(); out[i * 4 + 1] = (ls shr 8).toByte()
            out[i * 4 + 2] = rs.toByte(); out[i * 4 + 3] = (rs shr 8).toByte()
        }
        return out
    }

    private fun samples(b: ByteArray) = IntArray(b.size / 2) { (b[it * 2 + 1].toInt() shl 8) or (b[it * 2].toInt() and 0xFF) }

    /** RMS in dB of the last half second (after the filters and the limiter have settled). */
    private fun rmsDb(b: ByteArray): Double {
        val s = samples(b)
        val from = s.size / 2
        var sum = 0.0
        for (i in from until s.size) sum += s[i].toDouble() * s[i]
        return 20 * log10(sqrt(sum / (s.size - from)) + 1e-9)
    }

    /** The volume above 100 % as it is applied with the improvements off (AudioTrackWrapper.applyGain). */
    private fun oldGain(b: ByteArray, gain: Float): ByteArray {
        val out = b.copyOf()
        val lim = com.andrerinas.openheadunit.decoder.PeakLimiter(rate, 2)
        var off = 0
        while (off < out.size) {
            val len = minOf(3840, out.size - off)
            lim.process(out, off, len, gain.toDouble())
            off += len
        }
        return out
    }

    private fun run(tune: SoundFxTuning.Tune?, input: ByteArray, volume: Float): ByteArray {
        val dsp = SoundDsp(rate, 2)
        dsp.configure(tune)
        val b = input.copyOf()
        // In chunks, as the tracks write them.
        var off = 0
        while (off < b.size) {
            val len = minOf(3840, b.size - off)
            dsp.process(b, off, len, volume)
            off += len
        }
        return b
    }

    private val presets = SoundFxTuning.Preset.values().filter { it != SoundFxTuning.Preset.CUSTOM }
    private fun tune(p: SoundFxTuning.Preset) = SoundFxTuning.tuneFor(p, SoundFxTuning.Tune(IntArray(5), 0, 0, 0))

    @Test
    fun offItPassesTheMusicThroughUntouched() {
        val input = music(0.3)
        val out = run(null, input, 1.0f)
        assertTrue(input.contentEquals(out))
    }

    @Test
    fun noStyleEverTurnsTheMusicDown() {
        for (level in doubleArrayOf(0.1, 0.3, 0.9)) {
            val input = music(level)
            val before = rmsDb(input)
            for (p in presets) {
                val after = rmsDb(run(tune(p), input, 1.0f))
                // A song already at the top (peak 0.9) with a bass-heavy style: the limiter has to make room
                // for the boosted bass, so the average level may drop up to 2.5 dB while the bass goes up.
                val allowed = if (level >= 0.9) 2.5 else 0.5
                assertTrue("$p at peak $level: ${"%.1f".format(after - before)} dB", after >= before - allowed)
            }
        }
    }

    @Test
    fun withTheVolumeAt200PercentTurningItOnIsNotQuieter() {
        for (level in doubleArrayOf(0.2, 0.5, 0.95)) {
            val input = music(level)
            val off = rmsDb(oldGain(input, 2.0f))
            for (p in presets) {
                val on = rmsDb(run(tune(p), input, 2.0f))
                val allowed = if (level >= 0.9) 2.5 else 1.0
                assertTrue("$p at peak $level: on ${"%.1f".format(on)} dB vs off ${"%.1f".format(off)} dB", on >= off - allowed)
            }
        }
    }

    @Test
    fun theLimiterKeepsEveryStyleInsideSixteenBits() {
        val input = music(0.95)
        for (p in presets) {
            val peak = samples(run(tune(p), input, 5.0f)).maxOf { abs(it) }
            assertTrue("$p peak $peak", peak <= SoundDsp.CEILING * 1.002)
        }
    }

    @Test
    fun monoWorksToo() {
        val dsp = SoundDsp(44100, 1)
        dsp.configure(tune(SoundFxTuning.Preset.ROAD))
        val b = ByteArray(4410 * 2) { (it % 7).toByte() }
        dsp.process(b, 0, b.size, 1.0f)
    }
}
