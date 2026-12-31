package com.headqlink.unit.extended

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.plus.PlusGamesView
import com.headqlink.unit.extended.plus.PlusGuideView
import com.headqlink.unit.extended.plus.PlusHomeAssistantView
import com.headqlink.unit.extended.plus.PlusKaraokeView
import com.headqlink.unit.extended.plus.PlusRadioView
import com.headqlink.unit.extended.plus.PlusSettingsView
import com.headqlink.unit.extended.plus.PlusTvView
import com.headqlink.unit.extended.plus.PlusWebView

/**
 * Contenedor unificado de todas las pantallas de **Qonecta Unit+** (Coche · Radio · TV · Web ·
 * Juegos · Karaoke · Guía · Casa · Ajustes Qonecta).
 *
 * - Crea cada pantalla bajo demanda (lazy) y propaga automáticamente [setCompactMode] para que
 *   tanto pantalla completa como Pantalla Dividida 50/50 se vean nítidas y sin recortes.
 * - Gestiona el ciclo de vida estricto (`onShown` / `onHidden` / `destroy`) de cada WebView,
 *   ExoPlayer de TV y bucle de juegos/karaoke.
 */
class ExtendedShellView(
    context: Context,
    private val settings: Settings,
    private val settingsCallbacks: PlusSettingsView.Callbacks,
    private val onTvTrueFullscreenChanged: (Boolean) -> Unit = {},
    private val onPickEmuRomFolder: ((android.net.Uri?) -> Unit) -> Unit = { it(null) },
) : FrameLayout(context) {

    private var carHubView: CarHubView? = null
    private var radioView: PlusRadioView? = null
    private var tvView: PlusTvView? = null
    private var webView: PlusWebView? = null
    private var gamesView: PlusGamesView? = null
    private var karaokeView: PlusKaraokeView? = null
    private var guideView: PlusGuideView? = null
    private var homeView: PlusHomeAssistantView? = null
    /** The ⚙ tab: the home screen's «Ajustes Qonecta» ([PanelSettingsHost]), or the panel's own screen as a fallback. */
    private var settingsView: View? = null

    var activeTab: DriverSideRailView.Tab = DriverSideRailView.Tab.CAR
        private set

    private var hostVisible: Boolean = false
    private var compactMode: Boolean = false
    private var lastSnapshot: SafeLeapBatteryProbe.VehicleSnapshot? = null

    // Night Panel (manual from Personalización / long press on ⚙, or automatic at night while driving)
    private var nightPanelView: NightPanelView? = null
    private var nightAutoActive = false
    private var nightAutoDismissed = false

    /** A panel of the «lab» build shown over the content (its apps run inside Unit+). */
    interface LabApps {
        /** An app is open: a change of theme must not close it. */
        val busy: Boolean
        fun handleBack(): Boolean
        fun onShown()
        fun onHidden()
    }

    /** Tab «Mis apps». */
    private var appsView: View? = null

    /** Set by the projection's host: go to «Mis apps» (true) or back to the projection (false). */
    var onAppsTab: ((Boolean) -> Unit)? = null

    /** #244: the optional lock on TV and web videos while driving, and what covers them meanwhile. */
    private var videoLocked = false
    private var videoLockView: VideoLockView? = null

    init {
        setBackgroundColor(PanelFormat.BG)
        isClickable = true
        isFocusable = false
    }

    fun setCompactMode(compact: Boolean) {
        if (compactMode == compact) return
        compactMode = compact
        carHubView?.setCompactMode(compact)
        radioView?.setCompactMode(compact)
        tvView?.setCompactMode(compact)
        webView?.setCompactMode(compact)
        karaokeView?.setCompactMode(compact)
        guideView?.setCompactMode(compact)
        homeView?.setCompactMode(compact)
        (settingsView as? PlusSettingsView)?.setCompactMode(compact)
    }

    fun selectTab(tab: DriverSideRailView.Tab) {
        val target = if (tab == DriverSideRailView.Tab.AUTO) DriverSideRailView.Tab.CAR else tab
        if (activeTab == target && viewFor(target) != null) {
            syncVisibilityAndLifecycle()
            return
        }
        pauseCurrentIfNeeded()
        if (themeStaleTab != null && themeStaleTab != target) rebuildStaleTab()
        activeTab = target
        ensureCreated(target)
        syncVisibilityAndLifecycle()
        lastSnapshot?.let { bind(it) }
    }

    fun selectCarSubTab(subTab: CarHubView.SubTab) {
        selectTab(DriverSideRailView.Tab.CAR)
        carHubView?.selectTab(subTab)
    }

    fun selectGame(kind: PlusGamesView.GameKind) {
        selectTab(DriverSideRailView.Tab.GAMES)
        gamesView?.selectGame(kind)
    }

    fun setHostVisible(visible: Boolean) {
        hostVisible = visible
        syncVisibilityAndLifecycle()
    }

    fun bind(snap: SafeLeapBatteryProbe.VehicleSnapshot, nowMs: Long = System.currentTimeMillis()) {
        lastSnapshot = snap
        updateVideoLock(snap)
        updateNightAuto(snap)
        nightPanelView?.bind(snap)
        when (activeTab) {
            DriverSideRailView.Tab.CAR -> carHubView?.bind(snap, nowMs)
            DriverSideRailView.Tab.TV -> tvView?.bindTelemetry(snap)
            DriverSideRailView.Tab.GAMES -> gamesView?.bindTelemetry(snap)
            DriverSideRailView.Tab.KARAOKE -> karaokeView?.bindTelemetry(snap)
            DriverSideRailView.Tab.GUIDE -> guideView?.bindTelemetry(snap)
            else -> Unit
        }
    }

    /** The panel is not on screen: it still follows the car, so that it knows the drive goes on at a red light. */
    fun followDriving(snap: SafeLeapBatteryProbe.VehicleSnapshot) = updateVideoLock(snap)

    fun refreshFreshness(nowMs: Long = System.currentTimeMillis()) {
        if (activeTab == DriverSideRailView.Tab.CAR) {
            carHubView?.refreshFreshness(nowMs)
        }
    }

    fun handleBack(): Boolean {
        if (activeTab == DriverSideRailView.Tab.APPS) return (appsView as? LabApps)?.handleBack() == true
        if (videoLockView != null) return false
        if (activeTab == DriverSideRailView.Tab.WEB) {
            return webView?.handleBack() == true
        }
        if (activeTab == DriverSideRailView.Tab.TV) {
            return tvView?.handleBack() == true
        }
        if (activeTab == DriverSideRailView.Tab.GAMES) {
            return gamesView?.handleBack() == true
        }
        if (activeTab == DriverSideRailView.Tab.SETTINGS) {
            return (settingsView as? PanelSettingsHost)?.handleBack() == true
        }
        return false
    }

    /** Night Panel on/off from the rail (long press on ⚙) or from Personalización. */
    fun toggleNightPanel() {
        if (nightPanelShowing()) {
            dismissNightPanel()
        } else {
            PanelLook.setNightPanel(context, true)
            refreshNightPanel()
        }
    }

    fun refreshNightPanel() {
        val show = PanelLook.nightPanelOn || nightAutoActive
        if (show) {
            val v = nightPanelView ?: NightPanelView(context) { dismissNightPanel() }.also {
                nightPanelView = it
                addView(it, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                it.flashHint()
            }
            v.bringToFront()
            v.visibility = View.VISIBLE
            lastSnapshot?.let { v.bind(it) }
        } else {
            nightPanelView?.let { removeView(it) }
            nightPanelView = null
        }
    }

    private fun nightPanelShowing(): Boolean = nightPanelView != null

    private fun dismissNightPanel() {
        if (nightAutoActive) {
            nightAutoActive = false
            nightAutoDismissed = true
        }
        if (PanelLook.nightPanelOn) PanelLook.setNightPanel(context, false)
        refreshNightPanel()
    }

    /** Automatic mode: goes dark at night once driving (≥ 20 km/h) and comes back when the car stops. */
    private fun updateNightAuto(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        if (!PanelLook.nightPanelAuto || snap.isDemo || snap.speedKmh.isNaN()) {
            if (nightAutoActive) {
                nightAutoActive = false
                refreshNightPanel()
            }
            return
        }
        val speed = snap.speedKmh
        if (speed < NIGHT_STOP_KMH) {
            nightAutoDismissed = false
            if (nightAutoActive) {
                nightAutoActive = false
                refreshNightPanel()
            }
        } else if (!nightAutoActive && !nightAutoDismissed && PanelFormat.isNight && speed >= NIGHT_START_KMH &&
            activeTab != DriverSideRailView.Tab.TV
        ) {
            nightAutoActive = true
            refreshNightPanel()
        }
    }

    /**
     * The tab whose view still has the colours of the previous theme: it had a page, a channel or a
     * game on screen when the theme changed, and is rebuilt once the driver leaves it (#189).
     */
    private var themeStaleTab: DriverSideRailView.Tab? = null

    /**
     * The view on screen that must survive a change of theme: an open web page, a TV channel or a
     * game. Rebuilding it reloaded the page (a video started again each time the car went from day to
     * night, forum #189) and lost the game. Null when nothing of that kind is showing.
     */
    private fun liveViewOnScreen(): View? {
        if (!hostVisible) return null
        return when (activeTab) {
            DriverSideRailView.Tab.WEB -> webView?.takeIf { it.hasOpenPage }
            DriverSideRailView.Tab.TV -> tvView?.takeIf { it.hasActiveChannel }
            DriverSideRailView.Tab.GAMES -> gamesView
            else -> null
        }
    }

    /** Rebuilds the view kept through a change of theme, now that it can be thrown away. */
    private fun rebuildStaleTab() {
        val tab = themeStaleTab ?: return
        themeStaleTab = null
        when (tab) {
            DriverSideRailView.Tab.WEB -> webView?.let { removeView(it); it.destroy(); webView = null }
            DriverSideRailView.Tab.TV -> tvView?.let { removeView(it); it.destroy(); tvView = null }
            DriverSideRailView.Tab.GAMES -> gamesView?.let { removeView(it); it.destroy(); gamesView = null }
            else -> Unit
        }
    }

    /** Reconstruye las vistas activas tras un cambio entre tema Oscuro y Día. */
    fun rebuildForTheme() {
        val wasVisible = hostVisible
        val tab = activeTab
        val carSub = carHubView?.currentTab
        val keep = liveViewOnScreen()
        // The settings stay as they are (tab, scroll, sub-screen): a change made in them is what repaints.
        val keepSettings = settingsView as? PanelSettingsHost
        setBackgroundColor(PanelFormat.BG)
        destroyViews(keep)
        for (i in childCount - 1 downTo 0) {
            val child = getChildAt(i)
            if (child !== keep && child !== keepSettings && child !== appsView) removeViewAt(i)
        }
        settingsView = keepSettings
        videoLockView = null
        themeStaleTab = if (keep != null) tab else null
        nightPanelView = null
        hostVisible = wasVisible
        activeTab = tab
        ensureCreated(tab)
        if (tab == DriverSideRailView.Tab.CAR && carSub != null) {
            carHubView?.selectTab(carSub)
        }
        syncVisibilityAndLifecycle()
        lastSnapshot?.let { bind(it) }
        refreshNightPanel()
    }

    fun destroy() {
        themeStaleTab = null
        destroyViews(keep = null, all = true)
    }

    private fun destroyViews(keep: View?, all: Boolean = false) {
        hostVisible = false
        if (all || (appsView as? LabApps)?.busy != true) {
            appsView?.let { removeView(it) }
            appsView = null
        }
        carHubView?.destroy(); carHubView = null
        radioView?.destroy(); radioView = null
        if (tvView !== keep) { tvView?.destroy(); tvView = null }
        if (webView !== keep) { webView?.destroy(); webView = null }
        if (gamesView !== keep) { gamesView?.destroy(); gamesView = null }
        karaokeView?.destroy(); karaokeView = null
        guideView?.destroy(); guideView = null
        homeView?.destroy(); homeView = null
        settingsView = null
    }

    private fun ensureCreated(tab: DriverSideRailView.Tab): View {
        val match = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        return when (tab) {
            DriverSideRailView.Tab.CAR, DriverSideRailView.Tab.AUTO -> {
                carHubView ?: CarHubView(
                    context = context,
                    settings = settings,
                    onVariantChanged = { settingsCallbacks.onExtendedSettingsChanged() },
                ).also {
                    it.setCompactMode(compactMode)
                    carHubView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.RADIO -> {
                radioView ?: PlusRadioView(context, settings).also {
                    it.setCompactMode(compactMode)
                    radioView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.TV -> {
                tvView ?: PlusTvView(context, settings, onTvTrueFullscreenChanged).also {
                    it.setCompactMode(compactMode)
                    tvView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.WEB -> {
                webView ?: PlusWebView(context, settings, onTvTrueFullscreenChanged).also {
                    it.setCompactMode(compactMode)
                    it.onReturnedHome = {
                        // The page kept through a change of theme is closed: repaint the tab now (#189).
                        if (themeStaleTab == DriverSideRailView.Tab.WEB && activeTab == DriverSideRailView.Tab.WEB) {
                            rebuildStaleTab()
                            syncVisibilityAndLifecycle()
                        }
                    }
                    webView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.GAMES -> {
                gamesView ?: PlusGamesView(
                    context = context,
                    settings = settings,
                    onPickEmuRomFolder = onPickEmuRomFolder,
                    onFullscreenChanged = onTvTrueFullscreenChanged,
                ).also {
                    gamesView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.KARAOKE -> {
                karaokeView ?: PlusKaraokeView(context, settings, onTvTrueFullscreenChanged).also {
                    it.setCompactMode(compactMode)
                    karaokeView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.GUIDE -> {
                guideView ?: PlusGuideView(context, settings).also {
                    it.setCompactMode(compactMode)
                    guideView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.HOME -> {
                homeView ?: PlusHomeAssistantView(context, settings).also {
                    it.setCompactMode(compactMode)
                    homeView = it
                    addView(it, match)
                }
            }
            DriverSideRailView.Tab.SETTINGS -> {
                settingsView ?: run {
                    val v: View = if (PanelSettingsHost.canHost(context)) {
                        PanelSettingsHost(context, settings, settingsCallbacks)
                    } else {
                        PlusSettingsView(context, settings, settingsCallbacks).also { it.setCompactMode(compactMode) }
                    }
                    settingsView = v
                    addView(v, match)
                    v
                }
            }
            DriverSideRailView.Tab.APPS -> {
                appsView ?: (createApps() ?: return ensureCreated(DriverSideRailView.Tab.CAR)).also {
                    appsView = it
                    addView(it, match)
                }
            }
        }
    }

    private fun createApps(): View? = runCatching { com.headqlink.unit.guest.GuestPanel.create(this) }
        .onFailure { com.andrerinas.openheadunit.utils.AppLog.e("My apps: the tab did not open", it) }.getOrNull()

    private fun viewFor(tab: DriverSideRailView.Tab): View? = when (tab) {
        DriverSideRailView.Tab.CAR, DriverSideRailView.Tab.AUTO -> carHubView
        DriverSideRailView.Tab.RADIO -> radioView
        DriverSideRailView.Tab.TV -> tvView
        DriverSideRailView.Tab.WEB -> webView
        DriverSideRailView.Tab.GAMES -> gamesView
        DriverSideRailView.Tab.KARAOKE -> karaokeView
        DriverSideRailView.Tab.GUIDE -> guideView
        DriverSideRailView.Tab.HOME -> homeView
        DriverSideRailView.Tab.SETTINGS -> settingsView
        DriverSideRailView.Tab.APPS -> appsView
    }

    private fun pauseCurrentIfNeeded() {
        carHubView?.setHostVisible(false)
        radioView?.onHidden()
        tvView?.onHidden()
        webView?.onHidden()
        gamesView?.onHidden()
        karaokeView?.onHidden()
        guideView?.onHidden()
        homeView?.onHidden()
    }

    private fun syncVisibilityAndLifecycle() {
        val activeView = ensureCreated(activeTab)
        val allViews = listOfNotNull(carHubView, radioView, tvView, webView, gamesView, karaokeView, guideView, homeView, settingsView, appsView)
        for (v in allViews) {
            v.visibility = if (v === activeView) View.VISIBLE else View.GONE
        }

        carHubView?.setHostVisible(hostVisible && activeTab == DriverSideRailView.Tab.CAR)
        if (hostVisible && activeTab == DriverSideRailView.Tab.RADIO) radioView?.onShown() else radioView?.onHidden()
        val covered = coveredByVideoLock()
        if (hostVisible && !covered && activeTab == DriverSideRailView.Tab.TV) tvView?.onShown() else tvView?.onHidden()
        if (hostVisible && !covered && activeTab == DriverSideRailView.Tab.WEB) webView?.onShown() else webView?.onHidden()
        showVideoLock(covered)
        if (hostVisible && activeTab == DriverSideRailView.Tab.GAMES) gamesView?.onShown() else gamesView?.onHidden()
        if (hostVisible && activeTab == DriverSideRailView.Tab.KARAOKE) karaokeView?.onShown() else karaokeView?.onHidden()
        if (hostVisible && activeTab == DriverSideRailView.Tab.GUIDE) guideView?.onShown() else guideView?.onHidden()
        if (hostVisible && activeTab == DriverSideRailView.Tab.SETTINGS) (settingsView as? PlusSettingsView)?.onShown()
        if (hostVisible && activeTab == DriverSideRailView.Tab.HOME) homeView?.onShown() else homeView?.onHidden()
        (appsView as? LabApps)?.let { if (hostVisible && activeTab == DriverSideRailView.Tab.APPS) it.onShown() else it.onHidden() }
        if (hostVisible && activeTab == DriverSideRailView.Tab.SETTINGS) (settingsView as? PlusSettingsView)?.onShown()
    }

    private fun updateVideoLock(snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val was = videoLocked
        videoLocked = VideoLock.next(was, settings.blockVideoWhileDriving, snap.isDemo, snap.speedKmh, snap.gear)
        if (was != videoLocked) AppLog.i("VideoLock: ${if (videoLocked) "closed" else "open"} (speed=${snap.speedKmh} gear=${snap.gear})")
        // Also looked at with no change of the lock: the page on screen may have gone from a map to a video.
        if (hostVisible && coveredByVideoLock() != (videoLockView != null)) syncVisibilityAndLifecycle()
    }

    /** The tab on screen is the TV, or a web page that is not a map, and the lock is closed. */
    private fun coveredByVideoLock(): Boolean = videoLocked && when (activeTab) {
        DriverSideRailView.Tab.TV -> true
        DriverSideRailView.Tab.WEB -> webView?.let { it.hasOpenPage && !VideoLock.isMapPage(it.pageUrl) } == true
        else -> false
    }

    private fun showVideoLock(covered: Boolean) {
        if (!covered) {
            videoLockView?.let { removeView(it) }
            videoLockView = null
            return
        }
        val cover = videoLockView ?: VideoLockView(context) {
            webView?.goHome()
            syncVisibilityAndLifecycle()
        }.also {
            // The keyboard of the page behind would stay up over the cover.
            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
            videoLockView = it
            addView(it, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        cover.setForWeb(activeTab == DriverSideRailView.Tab.WEB)
        cover.bringToFront()
        nightPanelView?.bringToFront()
    }

    private companion object {
        const val NIGHT_START_KMH = 20.0
        const val NIGHT_STOP_KMH = 3.0
    }
}
