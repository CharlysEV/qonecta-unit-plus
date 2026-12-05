package com.headqlink.unit.extended

/**
 * coerceIn que nunca lanza excepción: si el espacio disponible es tan pequeño que el máximo
 * queda por debajo del mínimo (pantalla dividida, vista muy estrecha…), devuelve el mínimo.
 * El coerceIn normal cierra la app en ese caso (IllegalArgumentException).
 */
internal fun Float.coerceInSafe(min: Float, max: Float): Float =
    if (max < min) min else coerceIn(min, max)

internal fun Double.coerceInSafe(min: Double, max: Double): Double =
    if (max < min) min else coerceIn(min, max)

internal fun Int.coerceInSafe(min: Int, max: Int): Int =
    if (max < min) min else coerceIn(min, max)
