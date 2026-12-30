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
        val splitFromPanel: Boolean = false,
    )

    @Volatile
    var hostLayout: HostLayout? = null
        private set

    @Volatile
    var carSubTab: CarHubView.SubTab? = null

    /** #109: the rail tab of the Unit+ screen without projection (CarStatusActivity), e.g. Web. */
    @Volatile
    var panelTab: DriverSideRailView.Tab? = null

    /** #109: the page open in the Web tab (ABRP…), null when the driver left it on the portal. */
    @Volatile
    var webPage: String? = null

    fun rememberHost(layout: HostLayout) {
        hostLayout = layout
    }

    /** Test hook. */
    internal fun clear() {
        hostLayout = null
        carSubTab = null
        panelTab = null
        webPage = null
    }
}
