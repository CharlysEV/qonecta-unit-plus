package com.headqlink.unit.extended.plus

import android.content.Context
import android.view.View

/**
 * A second page engine for the browser tab, instead of the car's own WebView.
 *
 * Only the «-firefox» APK (built with -Pgecko, beta since 0.6.100) ships one: Firefox's GeckoView.
 * The normal APK has none, so [factory] returns null and the browser stays exactly as it was.
 */
interface AltWebEngine {
    /** The view that shows the pages; the browser tab places it where the WebView would be. */
    val view: View

    fun load(url: String)
    fun reload()
    fun canGoBack(): Boolean
    fun goBack()
    fun canGoForward(): Boolean
    fun goForward()

    /** Ask sites for their computer version (takes effect on the next load). */
    fun setDesktop(desktop: Boolean)

    /** Size of the page's letters, in percent (100 = as the site sends them) (#109). */
    fun setTextZoom(percent: Int) {}

    /** False while the tab is hidden or on its home page: media and timers stop. */
    fun setActive(active: Boolean)

    /** Leave the page's own full screen (a video's ⛶), if it is in it. */
    fun exitFullscreen()

    fun destroy()

    /** What the engine tells the browser tab. Always called on the main thread. */
    interface Host {
        fun onUrl(url: String)
        fun onProgress(percent: Int)
        fun onFullscreen(full: Boolean)

        /** A page asks for the car's location (ABRP, maps…): [answer] true lets it have it (#109). */
        fun askLocation(origin: String, answer: (Boolean) -> Unit) = answer(false)
    }

    interface Factory {
        /** Short name for the toolbar button, e.g. «🦊». */
        val label: String
        fun create(context: Context, host: Host): AltWebEngine
    }

    companion object {
        private const val FACTORY_CLASS = "com.headqlink.unit.extended.plus.gecko.GeckoEngineFactory"

        /** The lab's engine, or null in every build that does not carry one. */
        fun factory(): Factory? = runCatching {
            Class.forName(FACTORY_CLASS).getDeclaredConstructor().newInstance() as Factory
        }.getOrNull()
    }
}
