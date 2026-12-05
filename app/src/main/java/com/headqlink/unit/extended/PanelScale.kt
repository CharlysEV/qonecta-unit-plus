package com.headqlink.unit.extended

import android.content.Context
import android.util.TypedValue
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Escala visual unificada en píxeles físicos para pantallas automotrices de gran formato.
 *
 * En el Leapmotor C10 (pantalla 14,6" 2560×1600, área útil ~2560×1176), LeapOS declara una
 * densidad lógica baja (~160–200 dpi / `density` 1.0–1.25), por lo que los tamaños en `dp`/`sp`
 * convencionales se ven diminutos a distancia de conducción.
 *
 * Esta utilidad calcula el factor efectivo combinando la densidad del sistema con la resolución
 * real de la pantalla (`1280×640` como referencia 1x):
 *  - Leapmotor C10 2560×1176 @ 160 dpi → ~1.84–2.00 px/u (textos y gráficos ~2× más legibles).
 *  - Emulador / 1920×1080 @ 200 dpi    → 1.50 px/u (proporción idéntica y nítida).
 *  - Pantallas compactas 1280×720      → 1.00 px/u (sin desbordes).
 */
object PanelScale {

    private const val REF_LONG_PX = 1280f
    private const val REF_SHORT_PX = 640f
    private const val MIN_FACTOR = 1.0f
    private const val MAX_FACTOR = 2.25f

    fun computeFactor(widthPx: Int, heightPx: Int, systemDensity: Float): Float {
        if (widthPx <= 0 || heightPx <= 0) return systemDensity.coerceIn(MIN_FACTOR, MAX_FACTOR)
        val longSide = max(widthPx, heightPx).toFloat()
        val shortSide = min(widthPx, heightPx).toFloat()
        val resScale = min(longSide / REF_LONG_PX, shortSide / REF_SHORT_PX)
        return max(systemDensity, resScale).coerceIn(MIN_FACTOR, MAX_FACTOR)
    }

    fun factor(context: Context): Float {
        val dm = context.resources.displayMetrics
        PanelLook.ensureLoaded(context)
        // «Tamaño de la interfaz» in Personalización (92–120 %).
        return computeFactor(dm.widthPixels, dm.heightPixels, dm.density) * PanelLook.uiScale
    }

    fun px(factor: Float, units: Int): Int = (units * factor).roundToInt()
    fun px(factor: Float, units: Float): Int = (units * factor).roundToInt()
    fun pxF(factor: Float, units: Float): Float = units * factor

    /** Small text gets bigger on the car screen (labels and rows were hard to read at arm's length). */
    private const val SMALL_TEXT_BOOST = 1.15f
    private const val SMALL_TEXT_UPTO = 15f
    private const val BIG_TEXT_FROM = 24f

    /** 1.15 up to 15 u, easing to 1.0 at 24 u, so big numbers keep their size and cards do not overflow. */
    fun textBoost(units: Float): Float = when {
        units <= SMALL_TEXT_UPTO -> SMALL_TEXT_BOOST
        units >= BIG_TEXT_FROM -> 1f
        else -> SMALL_TEXT_BOOST - (SMALL_TEXT_BOOST - 1f) * (units - SMALL_TEXT_UPTO) / (BIG_TEXT_FROM - SMALL_TEXT_UPTO)
    }

    fun TextView.setScaledTextSize(factor: Float, units: Float) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, units * factor * textBoost(units))
    }
}
