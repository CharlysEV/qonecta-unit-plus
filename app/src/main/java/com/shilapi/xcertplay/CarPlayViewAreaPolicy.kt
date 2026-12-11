package com.shilapi.xcertplay

/**
 * Whether CarPlay's main screen gets the second, split-screen-sized view area (#111, #136).
 *
 * Since 0.6.102 that area is on by default, and from then on the iPhone stopped opening the instrument cluster map
 * (Telegram, 11/12/2026: it showed in earlier releases). Nothing in the cluster code changed, only this. Until both
 * are proven to work together, the cluster map wins: the main screen goes back to a single area, as before.
 */
internal object CarPlayViewAreaPolicy {
    fun splitAreas(
        splitSettingOn: Boolean,
        extendedSplitActive: Boolean,
        hasExtendedHost: Boolean,
        clusterMapOn: Boolean,
    ): Boolean = splitSettingOn && !extendedSplitActive && hasExtendedHost && !clusterMapOn
}
