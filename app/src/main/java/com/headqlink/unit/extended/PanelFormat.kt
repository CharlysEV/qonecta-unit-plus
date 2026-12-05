package com.headqlink.unit.extended

import android.content.res.Resources
import com.andrerinas.openheadunit.R
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Paleta dinámica (Oscuro / Día estilo Qonecta+) y formatos puros de Qonecta Unit+.
 * [PanelTheme.apply] actualiza los colores activos; el modo oscuro sigue siendo el valor inicial.
 */
object PanelFormat {
    @Volatile var isNight: Boolean = true
    @Volatile var BG: Int = 0xFF0A0E14.toInt()
    @Volatile var RAIL_BG: Int = 0xFF111316.toInt()
    @Volatile var RAIL_DIVIDER: Int = 0x1FFFFFFF
    @Volatile var SURFACE: Int = 0xFF121821.toInt()
    @Volatile var SURFACE_HI: Int = 0xFF182230.toInt()
    @Volatile var SURFACE_TOP: Int = 0xFF1E2935.toInt()
    @Volatile var OUTLINE: Int = 0xFF223040.toInt()
    @Volatile var EDGE: Int = 0xFF2E4256.toInt()
    @Volatile var TEXT: Int = 0xFFEAF2F7.toInt()
    @Volatile var DIM: Int = 0xFF9EB0C2.toInt()
    @Volatile var FAINT: Int = 0xFF708295.toInt()
    @Volatile var MUTED: Int = 0xFF5B6B7C.toInt()
    @Volatile var ACCENT: Int = 0xFF00E5C7.toInt()
    @Volatile var TAB_ACTIVE_BG: Int = 0xFF20E89A.toInt()
    @Volatile var TAB_ACTIVE_TEXT: Int = 0xFF071612.toInt()
    @Volatile var AMBER: Int = 0xFFFFB547.toInt()
    @Volatile var RED: Int = 0xFFFF6B7A.toInt()

    /** Por debajo de este %, el nivel de batería pasa a ámbar (Qonecta+ CarStatusTab). */
    const val LOW_PCT = 20.0

    /** Por debajo de este %, pasa a rojo. */
    const val CRITICAL_PCT = 8.0

    /** Dato viejo: a partir de 15 min la edad va en ámbar. */
    const val OLD_MS = 15 * 60_000L

    /** Menos que esto: «ahora». */
    const val NOW_MS = 10_000L

    /** Tolerancia ante ligero desfase de reloj. */
    const val FUTURE_TOLERANCE_MS = 60_000L

    const val NONE = "—"

    fun levelColor(pct: Double): Int = when {
        pct.isNaN() -> MUTED
        pct >= LOW_PCT -> ACCENT
        pct >= CRITICAL_PCT -> AMBER
        else -> RED
    }

    fun ageColor(ageMs: Long?): Int = when {
        ageMs == null -> FAINT
        ageMs >= OLD_MS -> AMBER
        else -> ACCENT
    }

    fun ageMs(dataTimeMs: Long, nowMs: Long): Long? {
        if (dataTimeMs <= 0L) return null
        val age = nowMs - dataTimeMs
        if (age < -FUTURE_TOLERANCE_MS) return null
        return max(0L, age)
    }

    enum class AgeUnit { NOW, SECONDS, MINUTES, HOURS, DAYS }

    data class Age(val unit: AgeUnit, val value: Long)

    fun age(ageMs: Long): Age {
        val ms = max(0L, ageMs)
        if (ms < NOW_MS) return Age(AgeUnit.NOW, 0)
        val s = ms / 1000
        if (s < 60) return Age(AgeUnit.SECONDS, s)
        val m = s / 60
        if (m < 60) return Age(AgeUnit.MINUTES, m)
        val h = m / 60
        if (h < 48) return Age(AgeUnit.HOURS, h)
        return Age(AgeUnit.DAYS, h / 24)
    }

    fun number(v: Double, locale: Locale = Locale.getDefault()): String {
        if (v.isNaN() || v.isInfinite()) return NONE
        return String.format(locale, "%d", v.roundToLong())
    }

    /** Power that Qonecta calculated (the car does not send it): «≈ +18,4 kW · estimado». */
    fun estimatedKw(context: android.content.Context, kw: Double, locale: Locale = Locale.getDefault()): String {
        val sign = if (kw >= 0.0) "+" else ""
        return String.format(locale, "≈ %s%.1f kW · %s", sign, kw, context.getString(R.string.qu_ext_estimated))
    }

    fun decimal1(v: Double, locale: Locale = Locale.getDefault()): String {
        if (v.isNaN() || v.isInfinite()) return NONE
        return String.format(locale, "%.1f", v)
    }

    fun ringFraction(pct: Double): Float =
        if (pct.isNaN()) 0f else (pct / 100.0).coerceIn(0.0, 1.0).toFloat()

    fun ageText(res: Resources, ageMs: Long?): String {
        if (ageMs == null) return NONE
        val a = age(ageMs)
        return when (a.unit) {
            AgeUnit.NOW -> res.getString(R.string.qu_ago_now)
            AgeUnit.SECONDS -> res.getString(R.string.qu_ago_s, a.value)
            AgeUnit.MINUTES -> res.getString(R.string.qu_ago_min, a.value)
            AgeUnit.HOURS -> res.getString(R.string.qu_ago_h, a.value)
            AgeUnit.DAYS -> res.getString(R.string.qu_ago_d, a.value)
        }
    }
}
