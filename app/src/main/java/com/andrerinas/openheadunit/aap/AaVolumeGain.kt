package com.andrerinas.openheadunit.aap

/**
 * Android Auto volume per channel, as the driver sets it: 100 % is the phone's own level.
 *
 * Up to 300 % since 20/12 (on the B10 the apps sound much quieter than the car's radio and 200 %
 * was still short) and 500 % the same day, at the driver's request, after 300 % sounded better. Anything above 100 % is applied in software ([com.andrerinas.openheadunit.decoder.AudioTrackWrapper])
 * through a soft limiter whose input range covers five times full scale, so it does not
 * clip harshly; loud passages are compressed instead.
 */
object AaVolumeGain {
    /** Lab builds: up to 500 %, through the look-ahead limiter (PeakLimiter). */
    const val LAB_MAX_PCT = 500

    /** Public builds: 300 % since 0.6.188, at the driver's request; same soft knee the lab has been driven with. */
    const val PUBLIC_MAX_PCT = 300

    val MAX_PCT: Int get() = if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) LAB_MAX_PCT else PUBLIC_MAX_PCT

    /** Stored offset (percent − 100) to the multiplier applied to the samples. */
    fun gain(offset: Int, maxPct: Int = MAX_PCT): Float = (1.0f + offset / 100.0f).coerceIn(0.0f, maxPct / 100.0f)

    /** Stored offset to the percent shown on screen. */
    fun pct(offset: Int, maxPct: Int = MAX_PCT): Int = (offset + 100).coerceIn(0, maxPct)
}
