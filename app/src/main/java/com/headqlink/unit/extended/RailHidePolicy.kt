package com.headqlink.unit.extended

/**
 * "Bar always visible" turned off in Settings: the side bar keeps out of the way of Android Auto and
 * CarPlay. Pure, so the rules can be tested.
 */
object RailHidePolicy {

    /**
     * Whether the projection gets the whole width, with no margin for the bar. Not in the split
     * view, whose halves are laid out around the bar. It does not depend on the tab: behind a
     * panel tab the projection is covered anyway, and this way it is never told to redraw when
     * the driver opens and closes the panel.
     */
    fun fullWidth(extendedActive: Boolean, alwaysVisible: Boolean, splitActive: Boolean): Boolean =
        extendedActive && !alwaysVisible && !splitActive

    /**
     * Whether the bar is away, leaving only the tab that brings it back: on the projection in
     * full screen ([onProjection]). A panel tab and the split view show the bar as always.
     */
    fun hidden(extendedActive: Boolean, alwaysVisible: Boolean, splitActive: Boolean, onProjection: Boolean): Boolean =
        fullWidth(extendedActive, alwaysVisible, splitActive) && onProjection
}
