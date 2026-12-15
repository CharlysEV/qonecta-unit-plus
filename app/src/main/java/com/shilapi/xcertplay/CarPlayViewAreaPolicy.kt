package com.shilapi.xcertplay

import com.headqlink.unit.extended.SplitShare
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Whether CarPlay's main screen gets the second, split-screen-sized view area (#111, #136), and how wide it is.
 *
 * 0.6.117 turned the area off whenever the instrument cluster map was on (to try to bring back the CarPlay cluster
 * map, Telegram 11/12). With one area only, the iPhone drew for the whole screen and the CarPlay half showed it shrunk,
 * with an empty band on top (Telegram 12/12, video from Portugal). The area stays on, as in 0.6.112; the cluster map
 * is looked at on its own with a log.
 */
internal object CarPlayViewAreaPolicy {
    const val MIN_PX = 520

    fun splitAreas(splitSettingOn: Boolean, extendedSplitActive: Boolean, hasExtendedHost: Boolean): Boolean =
        splitSettingOn && !extendedSplitActive && hasExtendedHost

    /** CarPlay's part of the surface in split view: the panel takes its share (see [SplitShare]), at least 520 px. */
    fun stageWidth(surfaceW: Int, aaSharePct: Int): Int =
        surfaceW - max((surfaceW * SplitShare.panelFraction(aaSharePct)).roundToInt(), MIN_PX)

    /**
     * The split area is declared to the iPhone once per session, for the share stored then. When the driver
     * changes the share, the stage is no longer that wide: a wider one left a black gap beside CarPlay and a
     * narrower one hid its right side under the panel (#136). The picture is scaled sideways by this, so the
     * area ends where the panel begins; the next connection declares the new share and is exact again.
     * 1 when there is nothing to correct (rounding included).
     */
    fun boxScaleX(stageW: Int, declaredAreaW: Int): Float =
        if (stageW <= 0 || declaredAreaW <= 0 || abs(stageW - declaredAreaW) <= 2) 1f
        else stageW.toFloat() / declaredAreaW
}
