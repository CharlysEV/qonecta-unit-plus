package com.andrerinas.openheadunit.cluster

/**
 * Where the Android Auto cluster map sits on the car's second screen.
 *
 * C10: Display 2 is 1920×720 and the map window is the right-hand part; the "Position of the map"
 * arrows move the whole picture and Maps' content together (calibrated on the C10, unchanged).
 *
 * B10: Display 2 is 1920×480. Moving the picture there leaves the uncovered strip of our window
 * visible as a dark shadow at the right edge (seen in the car 20/12), so on short screens the
 * picture stays flush right and only Maps' content (car arrow, route, banner) moves inside it.
 */
object ClusterGeometry {

    /** Content insets in 1280×720 video pixels. */
    data class Insets(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private const val STEP_X = 40
    private const val STEP_Y = 25
    private const val SHORT_CONTENT_WIDTH = 432

    /**
     * On short screens only Maps' content moves, so each arrow press moves it further (100 video px,
     * about 67 px on the B10's screen): with the C10's 40 the driver saw no change from 0 to −3 (20/12).
     */
    private const val SHORT_STEP_X = 100

    /**
     * Centre of the content window on short screens, in 1280-wide video pixels. It matches what
     * the C10 layout looked like on a B10 with the arrows at −3 (the user found that centred).
     */
    private const val SHORT_CENTRE_LEFT = 520

    /** The B10's second screen is 1920×480; the C10's is 1920×720. */
    fun isShortCluster(displayShortSidePx: Int): Boolean = displayShortSidePx in 1..600

    fun insets720(markerX: Int, markerY: Int, shortCluster: Boolean): Insets {
        val shiftY = markerY * STEP_Y
        val top = (138 + shiftY).coerceIn(20, 280)
        val bottom = (108 - shiftY).coerceIn(20, 240)
        if (!shortCluster) {
            val shiftX = markerX * STEP_X
            return Insets(
                left = (820 + shiftX).coerceIn(560, 960),
                top = top,
                right = (28 - shiftX).coerceIn(16, 260),
                bottom = bottom,
            )
        }
        val left = (SHORT_CENTRE_LEFT + markerX * SHORT_STEP_X).coerceIn(16, 1280 - SHORT_CONTENT_WIDTH - 16)
        return Insets(left = left, top = top, right = 1280 - SHORT_CONTENT_WIDTH - left, bottom = bottom)
    }

    /** Same insets scaled to the 800×480 stream. */
    fun insets480(markerX: Int, markerY: Int, shortCluster: Boolean): Insets {
        val i = insets720(markerX, markerY, shortCluster)
        return Insets(
            left = i.left * 800 / 1280,
            top = i.top * 480 / 720,
            right = i.right * 800 / 1280,
            bottom = i.bottom * 480 / 720,
        )
    }

    /** Horizontal shift of the Android Auto / CarPlay picture on the second screen, in pixels. */
    fun surfaceShiftX(markerX: Int, shortCluster: Boolean, carPlay: Boolean): Float = when {
        carPlay -> 80f + markerX * STEP_X
        shortCluster -> 0f
        else -> markerX * STEP_X.toFloat()
    }

    /** Vertical shift of the picture; on short screens only Maps' content moves. */
    fun surfaceShiftY(markerY: Int, shortCluster: Boolean, carPlay: Boolean): Float =
        if (shortCluster && !carPlay) 0f else markerY * STEP_Y.toFloat()
}
