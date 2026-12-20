package com.headqlink.unit.extended

import android.content.Context
import com.andrerinas.openheadunit.utils.CarSystemNight
import com.andrerinas.openheadunit.utils.NightMode
import com.andrerinas.openheadunit.utils.NightModeManager
import com.andrerinas.openheadunit.utils.Settings
import java.util.Calendar

/**
 * Motor de tema **Día / Noche** de **Qonecta Unit+** (portado de Qonecta+ `CarTheme.java`):
 * - `MODE_AUTO (0)`: igual que Android Auto si está conectado; si no, el modo noche del coche o la puesta de sol ([autoIsNight]).
 * - `MODE_DARK (1)`: paleta oscura «Eléctrico» clásica (por defecto).
 * - `MODE_LIGHT (2)`: paleta clara de alto contraste anti-reflejos para conducción a pleno sol.
 */
object PanelTheme {

    const val MODE_AUTO = 0
    const val MODE_DARK = 1
    const val MODE_LIGHT = 2

    fun resolveIsNight(mode: Int, systemNight: Boolean? = null, hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): Boolean {
        return when (mode) {
            MODE_DARK -> true
            MODE_LIGHT -> false
            else -> systemNight ?: (hourOfDay < 8 || hourOfDay >= 20)
        }
    }

    /**
     * Día/noche del modo Automático, igual que lo ve el conductor:
     * 1. Con Android Auto conectado, lo mismo que Android Auto (así el panel y la proyección siempre coinciden).
     * 2. Si no, el modo noche del propio coche (faros, túnel, garaje: LeapOS cambia su interfaz solo).
     * 3. Si el coche está de día, la puesta y salida del sol reales con la última ubicación conocida.
     * 4. Sin ninguna ubicación todavía, el horario fijo de [resolveIsNight].
     */
    fun autoIsNight(settings: Settings, androidAutoNight: Boolean? = NightModeManager.lastAndroidAutoNight,
                    carNight: Boolean = CarSystemNight.isNight()): Boolean {
        androidAutoNight?.let { return it }
        if (carNight) return true
        return if (settings.hasSunriseLocation) {
            runCatching { NightMode(settings, false).isSunriseSunsetNight }.getOrElse { resolveIsNight(MODE_AUTO) }
        } else {
            resolveIsNight(MODE_AUTO)
        }
    }

    fun desiredIsNight(settings: Settings): Boolean = when (settings.extendedThemeMode) {
        MODE_DARK -> true
        MODE_LIGHT -> false
        else -> autoIsNight(settings)
    }

    fun syncFromSettings(context: Context, settings: Settings): Boolean {
        PanelLook.ensureLoaded(context)
        return apply(desiredIsNight(settings))
    }

    /** Aplica la paleta completa sobre [PanelFormat]. Devuelve `true` si el tema cambió. */
    @Synchronized
    fun apply(isNight: Boolean): Boolean {
        val changed = PanelFormat.isNight != isNight
        PanelFormat.isNight = isNight
        if (isNight) {
            PanelFormat.BG = 0xFF0A0E14.toInt()
            PanelFormat.RAIL_BG = 0xFF111316.toInt()
            PanelFormat.RAIL_DIVIDER = 0x1FFFFFFF
            PanelFormat.SURFACE = 0xFF121821.toInt()
            PanelFormat.SURFACE_HI = 0xFF182230.toInt()
            PanelFormat.SURFACE_TOP = 0xFF1E2935.toInt()
            PanelFormat.OUTLINE = 0xFF223040.toInt()
            PanelFormat.EDGE = 0xFF2E4256.toInt()
            PanelFormat.TEXT = 0xFFEAF2F7.toInt()
            PanelFormat.DIM = 0xFF9EB0C2.toInt()
            PanelFormat.FAINT = 0xFF708295.toInt()
            PanelFormat.MUTED = 0xFF5B6B7C.toInt()
            PanelFormat.ACCENT = 0xFF00E5C7.toInt()
            PanelFormat.TAB_ACTIVE_BG = 0xFF20E89A.toInt()
            PanelFormat.TAB_ACTIVE_TEXT = 0xFF071612.toInt()
            PanelFormat.AMBER = 0xFFFFB547.toInt()
            PanelFormat.RED = 0xFFFF6B7A.toInt()
        } else {
            PanelFormat.BG = 0xFFEDF2F7.toInt()
            PanelFormat.RAIL_BG = 0xFFE3E9F0.toInt()
            PanelFormat.RAIL_DIVIDER = 0x22000000
            PanelFormat.SURFACE = 0xFFFFFFFF.toInt()
            PanelFormat.SURFACE_HI = 0xFFF3F6FA.toInt()
            PanelFormat.SURFACE_TOP = 0xFFDCE4ED.toInt()
            PanelFormat.OUTLINE = 0xFFC5D0DC.toInt()
            PanelFormat.EDGE = 0xFFA5B4C4.toInt()
            PanelFormat.TEXT = 0xFF0F1A24.toInt()
            PanelFormat.DIM = 0xFF435364.toInt()
            PanelFormat.FAINT = 0xFF5F7082.toInt()
            PanelFormat.MUTED = 0xFF8C9AA8.toInt()
            PanelFormat.ACCENT = 0xFF00897B.toInt()
            PanelFormat.TAB_ACTIVE_BG = 0xFF00A86B.toInt()
            PanelFormat.TAB_ACTIVE_TEXT = 0xFFFFFFFF.toInt()
            PanelFormat.AMBER = 0xFFB85D00.toInt()
            PanelFormat.RED = 0xFFC62837.toInt()
        }
        PanelLook.applyTo(isNight)
        return changed
    }

    /** Fondo tintado sutil para píldoras activas/selección en barra lateral y categorías. */
    fun activeRowBg(): Int = when {
        PanelLook.customAccentActive -> if (PanelFormat.isNight) PanelLook.accentBg else PanelLook.withAlpha(PanelFormat.ACCENT, 0x33)
        PanelFormat.isNight -> 0xFF10302A.toInt()
        else -> 0xFFD5F2EA.toInt()
    }

    /** Fondo de píldora inactiva en barra superior de pestañas. */
    fun inactiveTabBg(): Int = if (PanelLook.interfaceStyle) PanelFormat.SURFACE else if (PanelFormat.isNight) 0xFF151D28.toInt() else 0xFFE1E8F0.toInt()
}
