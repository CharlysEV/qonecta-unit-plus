package com.headqlink.unit.extended

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Márgenes por lado que se anuncian a Android Auto (`UpdateUiConfigRequest`), en px del vídeo negociado.
 */
data class AaMargins(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    override fun toString(): String = "L$left T$top R$right B$bottom"
}

/**
 * Geometría pura de la barra lateral del conductor y del modo Pantalla Dividida 50/50 (Qonecta Unit+):
 *
 * - En modo normal Extendido: AA recibe margen derecho `extraR` equivalente a `compactRailPx` y la
 *   vista se desplaza `aaShiftX = +compactRailPx` (en LHD) para 1:1 táctil exacto.
 * - En modo Dividido 50/50 (disponible en pantallas panorámicas como el C10 2560×1176 o 1920×1080):
 *   se reserva la barra compacta + un panel lateral (45–50% del área útil), se envía a AA el margen
 *   correspondiente (`splitMargins`) y el botón «Intercambiar» (⇄) cambia AA entre izquierda y derecha
 *   sin perder precisión táctil.
 */
object DriverRailLayout {
    const val COMPACT_RAIL_BASE_PX = 96
    const val EXPANDED_RAIL_BASE_PX = 296
    const val BASE_HEIGHT_PX = 882f

    const val MIN_COMPACT_PX = 76
    const val MAX_COMPACT_PX = 112
    const val MIN_EXPANDED_PX = 236
    const val MAX_EXPANDED_PX = 380

    const val MIN_AA_DP = 800
    const val MIN_AA_ASPECT_PCT = 115

    /** Ancho mínimo en px de vista para habilitar Pantalla Dividida 50/50 junto a AA. */
    const val MIN_SPLIT_VIEW_PX = 1400
    const val MIN_SPLIT_PANEL_PX = 520

    private const val FALLBACK_DPI = 160

    data class Input(
        val viewW: Int,
        val viewH: Int,
        val negW: Int,
        val negH: Int,
        val full: AaMargins,
        val dpi: Int,
        val rightHandDrive: Boolean = false,
    )

    data class SplitLayout(
        val available: Boolean,
        /** Ancho del panel Qonecta+ en px de vista. */
        val panelWidthPx: Int,
        /** Margen izquierdo del panel Qonecta+ en el contenedor raíz. */
        val panelLeftMarginPx: Int,
        /** Margen derecho del panel Qonecta+ en el contenedor raíz. */
        val panelRightMarginPx: Int,
        /** Desplazamiento horizontal de la vista de Android Auto (`translationX` y toque). */
        val aaShiftX: Int,
        /** Márgenes anunciados a Android Auto para encajar en su mitad. */
        val aaMargins: AaMargins,
        /** Ancho efectivo de Android Auto en px del vídeo negociado. */
        val aaVideoW: Int,
    )

    data class Result(
        val available: Boolean,
        val compactRailPx: Int,
        val expandedRailPx: Int,
        val scale: Float,
        val aaVideoW: Int,
        val extraR: Int,
        val aaShiftX: Int,
        val railOnRight: Boolean,
        val uiW: Int,
        val uiH: Int,
        val minAaW: Int,
        val full: AaMargins,
        val extended: AaMargins,
        val viewW: Int = 0,
    ) {
        fun margins(extendedMode: Boolean): AaMargins =
            if (extendedMode && available) extended else full

        /**
         * Calcula la geometría de pantalla dividida 50/50 (Android Auto + panel Qonecta+ a la vez).
         * `swapped = false` sitúa AA junto a la barra del conductor y Qonecta+ en el lado del copiloto;
         * `swapped = true` invierte ambos lados.
         */
        fun split(swapped: Boolean = false, aaSharePct: Int = SplitShare.EVEN): SplitLayout {
            if (!available || viewW < MIN_SPLIT_VIEW_PX || uiW <= 0) {
                return SplitLayout(
                    available = false,
                    panelWidthPx = 0,
                    panelLeftMarginPx = 0,
                    panelRightMarginPx = 0,
                    aaShiftX = aaShiftX,
                    aaMargins = extended,
                    aaVideoW = aaVideoW,
                )
            }
            val usableW = viewW - compactRailPx
            val panelW = (usableW * SplitShare.panelFraction(aaSharePct)).roundToInt().coerceAtLeast(MIN_SPLIT_PANEL_PX)
            val aaViewW = usableW - panelW
            if (aaViewW < MIN_SPLIT_PANEL_PX) {
                return SplitLayout(
                    available = false,
                    panelWidthPx = 0,
                    panelLeftMarginPx = 0,
                    panelRightMarginPx = 0,
                    aaShiftX = aaShiftX,
                    aaMargins = extended,
                    aaVideoW = aaVideoW,
                )
            }
            val splitAaVideoW = (aaViewW.toLong() * uiW / viewW).toInt().coerceAtLeast(1)
            val splitExtraR = max(0, uiW - splitAaVideoW)
            val splitMargins = AaMargins(full.left, full.top, full.right + splitExtraR, full.bottom)

            // Determina si AA está a la izquierda (después de la barra LHD) o a la derecha (tras el panel).
            val aaOnLeft = if (!railOnRight) !swapped else swapped
            val splitAaShiftX: Int
            val panelLeftM: Int
            val panelRightM: Int
            if (!railOnRight) {
                // Barra en el borde izquierdo [0 .. compactRailPx]
                if (aaOnLeft) {
                    // [Rail] [AA] [Panel]
                    splitAaShiftX = compactRailPx
                    panelLeftM = compactRailPx + aaViewW
                    panelRightM = 0
                } else {
                    // [Rail] [Panel] [AA]
                    splitAaShiftX = compactRailPx + panelW
                    panelLeftM = compactRailPx
                    panelRightM = aaViewW
                }
            } else {
                // Barra en el borde derecho [viewW - compactRailPx .. viewW]
                if (aaOnLeft) {
                    // [AA] [Panel] [Rail]
                    splitAaShiftX = 0
                    panelLeftM = aaViewW
                    panelRightM = compactRailPx
                } else {
                    // [Panel] [AA] [Rail]
                    splitAaShiftX = panelW
                    panelLeftM = 0
                    panelRightM = compactRailPx + aaViewW
                }
            }

            return SplitLayout(
                available = true,
                panelWidthPx = panelW,
                panelLeftMarginPx = panelLeftM,
                panelRightMarginPx = panelRightM,
                aaShiftX = splitAaShiftX,
                aaMargins = splitMargins,
                aaVideoW = splitAaVideoW,
            )
        }
    }

    fun compute(input: Input): Result {
        val full = input.full
        val viewW = input.viewW
        val viewH = input.viewH
        val uiW = input.negW - full.left - full.right
        val uiH = input.negH - full.top - full.bottom
        val dpi = if (input.dpi > 0) input.dpi else FALLBACK_DPI
        val minAaW = max(
            ceilDiv(MIN_AA_DP.toLong() * dpi, 160L),
            ceilDiv(MIN_AA_ASPECT_PCT.toLong() * max(uiH, 0), 100L),
        ).toInt()
        val scale = if (viewH > 0) (viewH / BASE_HEIGHT_PX).coerceIn(0.65f, 1.35f) else 1f
        val compactTarget = (COMPACT_RAIL_BASE_PX * scale).roundToInt().coerceIn(MIN_COMPACT_PX, MAX_COMPACT_PX)
        val expandedTarget = (EXPANDED_RAIL_BASE_PX * scale).roundToInt().coerceIn(MIN_EXPANDED_PX, MAX_EXPANDED_PX)

        fun unavailable() = Result(
            available = false,
            compactRailPx = 0,
            expandedRailPx = 0,
            scale = scale,
            aaVideoW = max(uiW, 0),
            extraR = 0,
            aaShiftX = 0,
            railOnRight = input.rightHandDrive,
            uiW = uiW,
            uiH = uiH,
            minAaW = minAaW,
            full = full,
            extended = full,
            viewW = viewW,
        )

        if (viewW <= 0 || viewH <= 0 || uiW <= 0 || uiH <= 0) return unavailable()

        val minAaView = ceilDiv(minAaW.toLong() * viewW, uiW.toLong()).toInt()
        val maxRoom = viewW - minAaView
        if (maxRoom < compactTarget) return unavailable()

        val aaVideoW = ((viewW - compactTarget).toLong() * uiW / viewW).toInt()
        val extraR = max(0, uiW - aaVideoW)
        val shiftX = if (input.rightHandDrive) 0 else compactTarget
        val safeExpanded = expandedTarget.coerceAtMost((viewW * 0.32f).roundToInt().coerceAtLeast(compactTarget))

        return Result(
            available = true,
            compactRailPx = compactTarget,
            expandedRailPx = safeExpanded,
            scale = scale,
            aaVideoW = aaVideoW,
            extraR = extraR,
            aaShiftX = shiftX,
            railOnRight = input.rightHandDrive,
            uiW = uiW,
            uiH = uiH,
            minAaW = minAaW,
            full = full,
            extended = AaMargins(full.left, full.top, full.right + extraR, full.bottom),
            viewW = viewW,
        )
    }

    private fun ceilDiv(a: Long, b: Long): Long = (a + b - 1L) / b
}
