package com.headqlink.unit.extended

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.main.SettingsActivity
import com.andrerinas.openheadunit.utils.LocaleHelper
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SystemUI
import com.headqlink.unit.bridgehost.CompanionBridgeHost
import com.headqlink.unit.extended.plus.PlusGamesView
import com.headqlink.unit.extended.plus.PlusRadioController
import com.headqlink.unit.extended.plus.PlusSettingsView
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Pantalla completa directa de **Qonecta Unit+** accesible desde la portada sin necesidad de tener
 * un móvil conectado a Android Auto: barra lateral personalizable (Coche · Radio · TV · Web ·
 * Juegos · Karaoke · Guía · Casa · Ajustes Qonecta) + [ExtendedShellView], con
 * [SafeLeapBatteryProbe] vinculado estrictamente entre [onStart] y [onStop].
 */
class CarStatusActivity : AppCompatActivity(), DriverSideRailView.Callbacks, PlusSettingsView.Callbacks {

    private val app get() = App.provide(this)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var rootFrame: FrameLayout
    private lateinit var railView: DriverSideRailView
    private lateinit var shellView: ExtendedShellView
    private var activeTab: DriverSideRailView.Tab = DriverSideRailView.Tab.CAR
    private var probeAcquired = false
    private var bridgeAcquired = false
    private var themeWatcher: PanelThemeWatcher? = null
    private var pendingCertPickCallback: ((List<Uri>) -> Unit)? = null
    private var pendingEmuRomFolderCallback: ((Uri?) -> Unit)? = null

    private val leapCloudCertPicker =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            com.headqlink.unit.files.CarReturnPillOverlay.dismiss()
            val cb = pendingCertPickCallback
            pendingCertPickCallback = null
            cb?.invoke(uris.orEmpty())
        }

    private val emuRomTreePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            com.headqlink.unit.files.CarReturnPillOverlay.dismiss()
            val uri = result.data?.data
            if (uri != null) {
                val flags = result.data?.flags ?: 0
                val takeFlags = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        if (takeFlags != 0) takeFlags else Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            val cb = pendingEmuRomFolderCallback
            pendingEmuRomFolderCallback = null
            cb?.invoke(uri)
        }

    private fun demoSnap(): SafeLeapBatteryProbe.VehicleSnapshot = SafeLeapBatteryProbe.demoSnapshot(
        profile = ChargeLogEngine.resolveProfile(app.settings.c10Variant, Double.NaN, isReev = false),
    )

    private val freshnessTick = object : Runnable {
        override fun run() {
            if (app.settings.panelDemo) {
                val demo = demoSnap()
                railView.updateTelemetry(demo)
                shellView.bind(demo)
            } else {
                shellView.refreshFreshness()
            }
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Sincronizar tema Día/Noche antes de construir vistas (acepta override opcional de preview)
        when (intent?.getStringExtra(EXTRA_THEME_PREVIEW)?.lowercase()) {
            "light", "day" -> PanelTheme.apply(isNight = false)
            "dark", "night" -> PanelTheme.apply(isNight = true)
            else -> PanelTheme.syncFromSettings(this, app.settings)
        }
        com.headqlink.unit.extended.plus.PlusWeatherBus.refreshIfStale(app.settings)

        val rightSide = app.settings.rightHandDrive
        val railPx = currentRailWidthPx()

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(PanelFormat.BG)
        }

        shellView = ExtendedShellView(
            context = this,
            settings = app.settings,
            settingsCallbacks = this,
            onTvTrueFullscreenChanged = { enter -> setTvTrueFullscreen(enter) },
            onPickEmuRomFolder = { cb ->
                pendingEmuRomFolderCallback = cb
                com.headqlink.unit.files.CarReturnPillOverlay.showIfPermitted(this, CarStatusActivity::class.java)
                emuRomTreePicker.launch(com.headqlink.unit.files.CarFiles.openUsbTreeIntent(this))
            },
        )
        val statusLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ).apply {
            if (rightSide) rightMargin = railPx else leftMargin = railPx
        }
        rootFrame.addView(shellView, statusLp)

        railView = DriverSideRailView(this, panelRight = rightSide).apply {
            callbacks = this@CarStatusActivity
            applyVisibilityFromSettings(app.settings)
            setState(tab = activeTab, expanded = !railCollapsed, rightSide = rightSide, splitSupported = false, splitActive = false)
            setExpandVisible(true)
        }
        rootFrame.addView(
            railView,
            FrameLayout.LayoutParams(
                railPx,
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (rightSide) Gravity.END else Gravity.START,
            ),
        )

        setContentView(rootFrame)
        SystemUI.apply(window, rootFrame, app.settings.fullscreenMode) {}
        installThemeFonts(rootFrame)

        // #109: Android recreated this screen (the driver went to the car's navigator and came back):
        // open the tab that was showing, e.g. Web with ABRP, instead of the car panel.
        if (savedInstanceState == null && !isThemePreview()) {
            ExtendedLayoutMemory.panelTab?.takeIf { it != DriverSideRailView.Tab.AUTO }?.let { activeTab = it }
        }
        applyIntentRoute(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    SafeLeapBatteryProbe.snapshot.collect { snap ->
                        if (!app.settings.panelDemo && snap.nmeaFix != null) {
                            com.headqlink.unit.extended.plus.PlusWeatherBus.refreshIfStale(app.settings, snap.nmeaFix)
                        }
                        val effective = if (app.settings.panelDemo) demoSnap() else snap
                        railView.updateTelemetry(effective)
                        shellView.bind(effective)
                        ActiveEvRouteBus.updateFromSnapshot(effective)
                        CompanionBridgeHost.onVehicleSnapshot(this@CarStatusActivity, effective)
                    }
                }
                launch {
                    PlusRadioController.state.collect { st ->
                        railView.setRadioPlaying(st.isPlaying || st.isBuffering)
                    }
                }
                launch {
                    CompanionBridgeHost.configSyncVersion.collect { ver ->
                        if (ver > 0L) railView.applyVisibilityFromSettings(app.settings)
                    }
                }
                launch {
                    CompanionBridgeHost.incomingDestination.collect { dest ->
                        if (dest != null) {
                            activeTab = DriverSideRailView.Tab.CAR
                            shellView.selectCarSubTab(CarHubView.SubTab.ROUTE)
                            railView.setState(tab = activeTab, expanded = !railCollapsed, rightSide = app.settings.rightHandDrive, splitSupported = false, splitActive = false)
                            val snap = if (app.settings.panelDemo) demoSnap() else SafeLeapBatteryProbe.snapshot.value
                            shellView.bind(snap)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val previewTheme = intent.getStringExtra(EXTRA_THEME_PREVIEW)?.lowercase()
        val themeChanged = when (previewTheme) {
            "light", "day" -> PanelTheme.apply(isNight = false)
            "dark", "night" -> PanelTheme.apply(isNight = true)
            else -> false
        }
        if (themeChanged) {
            repaintTheme()
        }
        if (isThemePreview()) {
            // A forced preview wins over the Automatic day/night until the panel is shown again.
            themeWatcher?.stop()
            themeWatcher?.noteShown()
        }
        applyIntentRoute(intent)
    }

    private fun isThemePreview(): Boolean =
        intent?.getStringExtra(EXTRA_THEME_PREVIEW)?.lowercase() in setOf("light", "day", "dark", "night")

    private fun repaintTheme() {
        rootFrame.setBackgroundColor(PanelFormat.BG)
        railView.applyTheme()
        shellView.rebuildForTheme()
    }

    private fun applyIntentRoute(i: Intent?) {
        val tabName = i?.getStringExtra(EXTRA_TAB)
        val parsedTab = tabName?.let { runCatching { DriverSideRailView.Tab.valueOf(it.uppercase()) }.getOrNull() }
        if (parsedTab != null && parsedTab != DriverSideRailView.Tab.AUTO) {
            activeTab = parsedTab
        }
        val compactPreview = i?.getBooleanExtra(EXTRA_COMPACT_PREVIEW, false) == true
        if (!compactPreview && !isThemePreview()) ExtendedLayoutMemory.panelTab = activeTab
        val lp = shellView.layoutParams as FrameLayout.LayoutParams
        val railPx = currentRailWidthPx()
        val rightSide = app.settings.rightHandDrive
        if (compactPreview) {
            val halfLeft = (resources.displayMetrics.widthPixels * 0.50f).roundToInt()
            lp.leftMargin = halfLeft
            lp.rightMargin = 0
            shellView.setCompactMode(true)
        } else {
            lp.leftMargin = if (rightSide) 0 else railPx
            lp.rightMargin = if (rightSide) railPx else 0
            shellView.setCompactMode(false)
        }
        shellView.layoutParams = lp

        shellView.selectTab(activeTab)
        val subName = i?.getStringExtra(EXTRA_CAR_SUBTAB)
        if (subName != null && activeTab == DriverSideRailView.Tab.CAR) {
            runCatching { CarHubView.SubTab.valueOf(subName.uppercase()) }.getOrNull()?.let {
                shellView.selectCarSubTab(it)
            }
        }
        val gameName = i?.getStringExtra(EXTRA_GAME)
        if (gameName != null && activeTab == DriverSideRailView.Tab.GAMES) {
            runCatching { PlusGamesView.GameKind.valueOf(gameName.uppercase()) }.getOrNull()?.let {
                shellView.selectGame(it)
            }
        }
        railView.setState(
            tab = activeTab,
            expanded = !railCollapsed,
            rightSide = app.settings.rightHandDrive,
            splitSupported = false,
            splitActive = false,
        )
    }

    override fun onResume() {
        super.onResume()
        com.headqlink.unit.files.CarReturnPillOverlay.dismiss()
    }

    /**
     * The theme lettering for texts that never set a typeface. Panels add views as data arrives,
     * so it runs again after layout changes, at most a few times a second.
     */
    private fun installThemeFonts(root: View) {
        var pending = false
        val pass = Runnable {
            pending = false
            com.headqlink.unit.look.LookApplier.applyFonts(root)
        }
        root.viewTreeObserver.addOnGlobalLayoutListener {
            if (!pending && com.headqlink.unit.look.QFonts.isCustom(com.headqlink.unit.look.QFonts.panelFontId(this))) {
                pending = true
                root.postDelayed(pass, 250)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        com.headqlink.unit.extended.plus.PlusWeatherBus.refreshIfStale(app.settings)
        railView.applyVisibilityFromSettings(app.settings)
        if (!app.settings.panelDemo && !probeAcquired) {
            probeAcquired = true
            SafeLeapBatteryProbe.acquire(this)
        }
        if (!bridgeAcquired) {
            bridgeAcquired = true
            CompanionBridgeHost.acquire(this)
        }
        val initial = if (app.settings.panelDemo) {
            demoSnap()
        } else {
            SafeLeapBatteryProbe.snapshot.value
        }
        railView.updateTelemetry(initial)
        shellView.bind(initial)
        shellView.setHostVisible(true)
        mainHandler.removeCallbacks(freshnessTick)
        mainHandler.postDelayed(freshnessTick, 1_000L)
        // Automatic day/night: catch up with changes made while hidden and follow them while shown.
        if (!isThemePreview()) {
            val watcher = themeWatcher ?: PanelThemeWatcher(this, app.settings) { repaintTheme() }.also { themeWatcher = it }
            watcher.start()
        }
    }

    override fun onStop() {
        themeWatcher?.stop()
        mainHandler.removeCallbacks(freshnessTick)
        shellView.setHostVisible(false)
        if (probeAcquired) {
            probeAcquired = false
            SafeLeapBatteryProbe.release()
        }
        // The Companion link stays up while this screen exists, not only while it is visible
        // (#106): in Extended-only mode nothing else holds it, so the car's Home key used to cut
        // the phone off and reopening Qonecta had to pair it again.
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        com.headqlink.unit.files.CarReturnPillOverlay.showAfterLeaving(this, CarStatusActivity::class.java)
    }

    override fun onDestroy() {
        if (bridgeAcquired) {
            bridgeAcquired = false
            CompanionBridgeHost.release()
        }
        shellView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (shellView.handleBack()) return
        // The driver closed this screen himself: the next one opens on the car panel again (#109).
        ExtendedLayoutMemory.panelTab = null
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (com.headqlink.unit.extended.emu.EmuInput.key(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (com.headqlink.unit.extended.emu.EmuInput.motion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    private var tvTrueFullscreen: Boolean = false

    private fun setTvTrueFullscreen(enter: Boolean) {
        if (tvTrueFullscreen == enter) return
        tvTrueFullscreen = enter
        val rightSide = app.settings.rightHandDrive
        val railPx = currentRailWidthPx()
        railView.visibility = if (enter) View.GONE else View.VISIBLE
        val slp = shellView.layoutParams as FrameLayout.LayoutParams
        slp.leftMargin = if (enter || rightSide) 0 else railPx
        slp.rightMargin = if (enter || !rightSide) 0 else railPx
        shellView.layoutParams = slp
        val mode = if (enter) Settings.FullscreenMode.IMMERSIVE else app.settings.fullscreenMode
        SystemUI.apply(window, rootFrame, mode) {}
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            val mode = if (tvTrueFullscreen) Settings.FullscreenMode.IMMERSIVE else app.settings.fullscreenMode
            SystemUI.apply(window, rootFrame, mode) {}
        }
    }

    // A personalisation change recreates the activity: come back to the same tab (Ajustes).
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, activeTab.name)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        val saved = savedInstanceState.getString(STATE_TAB)?.let { runCatching { DriverSideRailView.Tab.valueOf(it) }.getOrNull() }
        if (saved != null && saved != DriverSideRailView.Tab.AUTO && saved != activeTab) onSelectTab(saved)
    }

    override fun onSelectTab(tab: DriverSideRailView.Tab) {
        if (tab == DriverSideRailView.Tab.AUTO) {
            if (app.settings.playOnlyMode) return
            if (app.commManager.isConnected) {
                startActivity(AapProjectionActivity.intent(this))
            } else if (isTaskRoot) {
                startActivity(
                    Intent(this, com.andrerinas.openheadunit.main.MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
            ExtendedLayoutMemory.panelTab = null
            finish()
            return
        }
        if (tab == DriverSideRailView.Tab.APPS) {
            // Without a projection to share the screen with, the apps have all of it.
            openMyApps()
            return
        }
        activeTab = tab
        if (!isThemePreview()) ExtendedLayoutMemory.panelTab = tab
        shellView.selectTab(tab)
        railView.setState(
            tab = activeTab,
            expanded = !railCollapsed,
            rightSide = app.settings.rightHandDrive,
            splitSupported = false,
            splitActive = false,
        )
        val snap = if (app.settings.panelDemo) demoSnap() else SafeLeapBatteryProbe.snapshot.value
        shellView.bind(snap)
    }

    /** The driver made the rail narrow, for more room on the page (#163). */
    private var railCollapsed: Boolean = false

    override fun onToggleExpanded() {
        railCollapsed = !railCollapsed
        val rightSide = app.settings.rightHandDrive
        val railPx = currentRailWidthPx()
        val rlp = railView.layoutParams as FrameLayout.LayoutParams
        rlp.width = railPx
        railView.layoutParams = rlp
        val slp = shellView.layoutParams as FrameLayout.LayoutParams
        slp.leftMargin = if (tvTrueFullscreen || rightSide) 0 else railPx
        slp.rightMargin = if (tvTrueFullscreen || !rightSide) 0 else railPx
        shellView.layoutParams = slp
        railView.setState(tab = activeTab, expanded = !railCollapsed, rightSide = rightSide, splitSupported = false, splitActive = false)
    }

    override fun onToggleNightPanel() {
        shellView.toggleNightPanel()
    }

    override fun onOpenSettings() {
        onSelectTab(DriverSideRailView.Tab.SETTINGS)
    }

    private fun openMyApps() {
        com.headqlink.unit.guest.GuestDeskActivity.open(this)
    }

    override fun onRailConfigChanged() {
        railView.applyVisibilityFromSettings(app.settings)
    }

    override fun onExtendedSettingsChanged() {
        railView.applyVisibilityFromSettings(app.settings)
        if (app.settings.playOnlyMode) {
            runCatching { stopService(Intent(this, com.andrerinas.openheadunit.aap.AapService::class.java)) }
            runCatching { com.shilapi.xcertplay.CarPlayBackgroundSession.stop() }
            Settings.setUsbAttachedActivityEnabled(applicationContext, false)
        } else {
            Settings.setUsbAttachedActivityEnabled(applicationContext, app.settings.listenForUsbDevices)
        }
        val rightSide = app.settings.rightHandDrive
        val railPx = currentRailWidthPx()
        val rlp = railView.layoutParams as FrameLayout.LayoutParams
        rlp.gravity = if (rightSide) Gravity.END else Gravity.START
        rlp.width = railPx
        railView.layoutParams = rlp
        val slp = shellView.layoutParams as FrameLayout.LayoutParams
        slp.leftMargin = if (tvTrueFullscreen || rightSide) 0 else railPx
        slp.rightMargin = if (tvTrueFullscreen || !rightSide) 0 else railPx
        shellView.layoutParams = slp
        railView.setState(tab = activeTab, expanded = !railCollapsed, rightSide = rightSide, splitSupported = false, splitActive = false)
        val snap = if (app.settings.panelDemo) demoSnap() else SafeLeapBatteryProbe.snapshot.value
        railView.updateTelemetry(snap)
        shellView.bind(snap)
    }

    override fun onThemeChanged() {
        recreate()
    }

    override fun onNightPanelChanged() {
        shellView.refreshNightPanel()
    }

    override fun onOpenAdvancedSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onPickLeapCloudCertFiles(onResult: (List<Uri>) -> Unit) {
        pendingCertPickCallback = onResult
        com.headqlink.unit.files.CarReturnPillOverlay.showIfPermitted(this, CarStatusActivity::class.java)
        leapCloudCertPicker.launch(arrayOf("*/*"))
    }

    private fun currentRailWidthPx(): Int = if (railCollapsed) computeCompactRailWidthPx() else computeExpandedRailWidthPx()

    private fun computeCompactRailWidthPx(): Int {
        val h = resources.displayMetrics.heightPixels
        val scale = (h / DriverRailLayout.BASE_HEIGHT_PX).coerceIn(0.65f, 1.35f)
        return (DriverRailLayout.COMPACT_RAIL_BASE_PX * scale)
            .roundToInt()
            .coerceIn(DriverRailLayout.MIN_COMPACT_PX, DriverRailLayout.MAX_COMPACT_PX)
    }

    private fun computeExpandedRailWidthPx(): Int {
        val h = resources.displayMetrics.heightPixels
        val scale = (h / DriverRailLayout.BASE_HEIGHT_PX).coerceIn(0.65f, 1.35f)
        return (DriverRailLayout.EXPANDED_RAIL_BASE_PX * scale)
            .roundToInt()
            .coerceIn(DriverRailLayout.MIN_EXPANDED_PX, DriverRailLayout.MAX_EXPANDED_PX)
    }

    companion object {
        const val EXTRA_TAB = "qu_plus_tab"
        private const val STATE_TAB = "qu_plus_state_tab"
        const val EXTRA_CAR_SUBTAB = "qu_plus_car_subtab"
        const val EXTRA_GAME = "qu_plus_game"
        const val EXTRA_COMPACT_PREVIEW = "qu_plus_compact_preview"
        const val EXTRA_THEME_PREVIEW = "qu_plus_theme_preview"
    }
}
