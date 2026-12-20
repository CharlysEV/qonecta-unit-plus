package com.headqlink.unit.sound

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import com.andrerinas.openheadunit.utils.AppLog
import java.util.concurrent.ConcurrentHashMap

/**
 * «Mejoras de sonido»: equalizer, bass, stereo width and extra loudness on the MUSIC that Qonecta
 * plays (Android Auto media channel and CarPlay media), never on navigation prompts or calls.
 *
 * Every music AudioTrack registers its session with [attach] and leaves with [release]; settings
 * changes call [apply] and take effect at once, without reconnecting. Off by default: while off no
 * effect is created. Effects the head unit does not have are skipped one by one (logged), so the
 * rest still work. Shared as is by Unit+ and Core.
 */
object SoundFx {
    private const val PREFS = "qu_sound_fx"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PRESET = "preset"
    private const val KEY_CURVE = "curve"
    private const val KEY_BASS = "bass"
    private const val KEY_WIDE = "wide"
    private const val KEY_LOUD = "loud"
    private const val PRIORITY = 1

    @Volatile private var prefs: SharedPreferences? = null

    private class Chain(val session: Int, val tag: String) {
        var eq: Equalizer? = null
        var bass: BassBoost? = null
        var wide: Virtualizer? = null
        var loud: LoudnessEnhancer? = null

        fun releaseEffects() {
            listOf(eq, bass, wide, loud).forEach { e -> runCatching { e?.release() } }
            eq = null; bass = null; wide = null; loud = null
        }
    }

    private val chains = ConcurrentHashMap<Int, Chain>()

    /** Call once from Application.onCreate. */
    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    // ---- settings --------------------------------------------------------------------------

    /**
     * Only in the lab builds for now (19/12): turning it on lowered the volume from 200 % to 100 % in the car, and it
     * stays out of the public versions until it is proven there. Off here also means off for anyone who turned it on
     * in a lab and then installed a public version.
     */
    val available: Boolean get() = com.andrerinas.openheadunit.BuildConfig.CAR_LAB

    var enabled: Boolean
        get() = available && (prefs?.getBoolean(KEY_ENABLED, false) ?: false)
        set(value) { prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply(); apply() }

    var preset: SoundFxTuning.Preset
        get() = SoundFxTuning.Preset.of(prefs?.getString(KEY_PRESET, null))
        set(value) { prefs?.edit()?.putString(KEY_PRESET, value.key)?.apply(); apply() }

    /** The hand-made sound (preset «Custom»); starts as a copy of «Road». */
    var custom: SoundFxTuning.Tune
        get() {
            val p = prefs ?: return SoundFxTuning.tuneFor(SoundFxTuning.Preset.ROAD, SoundFxTuning.Tune(IntArray(5), 0, 0, 0))
            val curve = p.getString(KEY_CURVE, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
            if (curve == null || curve.size != SoundFxTuning.CURVE_HZ.size) {
                return SoundFxTuning.tuneFor(SoundFxTuning.Preset.ROAD, SoundFxTuning.Tune(IntArray(5), 0, 0, 0))
            }
            return SoundFxTuning.Tune(curve.toIntArray(), p.getInt(KEY_BASS, 0), p.getInt(KEY_WIDE, 0), p.getInt(KEY_LOUD, 0)).clamped()
        }
        set(value) {
            val t = value.clamped()
            prefs?.edit()
                ?.putString(KEY_CURVE, t.curveMb.joinToString(","))
                ?.putInt(KEY_BASS, t.bass)?.putInt(KEY_WIDE, t.wide)?.putInt(KEY_LOUD, t.loudMb)
                ?.apply()
            apply()
        }

    /** What is playing now: the chosen preset (or the custom sound). */
    fun currentTune(): SoundFxTuning.Tune = SoundFxTuning.tuneFor(preset, custom)

    // ---- sessions --------------------------------------------------------------------------

    /** A music AudioTrack started; [tag] says which one in the log («AA media», «CarPlay media»). */
    fun attach(sessionId: Int, tag: String) {
        if (sessionId <= 0) return
        val chain = Chain(sessionId, tag)
        chains.put(sessionId, chain)?.releaseEffects()
        applyTo(chain)
    }

    /** The AudioTrack of [sessionId] is going away: free its effects first. */
    fun release(sessionId: Int) {
        if (sessionId <= 0) return
        chains.remove(sessionId)?.releaseEffects()
    }

    /** Settings changed: re-tune every live music track (or remove the effects when turned off). */
    fun apply() {
        versionCounter.incrementAndGet()
        chains.values.forEach(::applyTo)
    }

    /** Whether the dummy HW-DSP equalizer should stay away: ours already holds the session. */
    fun ownsEqualizer(): Boolean = false

    /**
     * Since 20/12 the sound is shaped by our own [SoundDsp] inside each music track, not by Android's
     * effects (they turned the music down in the C10 and the B10). Any effect a previous version left
     * on a session is released here; the tracks pick up the new tune through [tuneOrNull]/[version].
     */
    @Synchronized
    private fun applyTo(chain: Chain) {
        chain.releaseEffects()
        AppLog.i("[SoundFx] ${chain.tag} session=${chain.session} preset=${preset.key}: ${if (enabled) "own DSP on" else "off"}")
    }

    private val versionCounter = java.util.concurrent.atomic.AtomicInteger()

    /** Changes every time the settings change, so a track knows when to re-read [tuneOrNull]. */
    val version: Int get() = versionCounter.get()

    /** The style to play now, or null when the improvements are off. */
    fun tuneOrNull(): SoundFxTuning.Tune? = if (enabled) currentTune() else null

    /** For the diagnostic report: which audio effects this head unit offers. */
    fun availableEffectsLine(): String = runCatching {
        val names = AudioEffect.queryEffects().orEmpty().map { it.name }.distinct().sorted()
        "Audio effects (${names.size}): ${names.joinToString("; ").ifBlank { "none" }}; Qonecta sound improvements=${if (enabled) preset.key else "off"}"
    }.getOrElse { "Audio effects: unavailable (${it.javaClass.simpleName})" }
}
