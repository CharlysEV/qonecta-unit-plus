package com.headqlink.unit.extended

/**
 * Remembers how the driver left the Extended screen (rail tab, split view and the car sub-tab, e.g.
 * the speedometer) for as long as the app process lives.
 *
 * The projection activities are recreated when the driver leaves Qonecta (to change the climate,
 * for example) and comes back; without this every return started from the default layout (#112).
 * Process-scoped on purpose: a cold start of the app still opens the configured default.
 */
object ExtendedLayoutMemory {

    data class HostLayout(
        val activeTab: DriverSideRailView.Tab,
        val lastNonAutoTab: DriverSideRailView.Tab,
        val splitMode: Boolean,
        val splitSwapped: Boolean,
    )

    @Volatile
    var hostLayout: HostLayout? = null
        private set

    @Volatile
    var carSubTab: CarHubView.SubTab? = null

    fun rememberHost(layout: HostLayout) {
        hostLayout = layout
    }

    /** Test hook. */
    internal fun clear() {
        hostLayout = null
        carSubTab = null
    }
}
