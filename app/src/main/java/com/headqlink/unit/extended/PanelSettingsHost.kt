package com.headqlink.unit.extended

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.navigation.fragment.NavHostFragment
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.QonectaSettingsFragment
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import com.headqlink.unit.extended.plus.PlusSettingsView

/**
 * The panel's ⚙️ tab: the very same «Ajustes Qonecta» as the home screen (QonectaSettingsFragment, with its
 * sub-screens), not a second set of settings. There used to be two (plus «Quick settings»), with different
 * sections, names and options, and drivers could not find things (19/12: «tenemos ajustes por todas partes»).
 *
 * The fragment runs in the projection's own activity (Android Auto's or CarPlay's), in a NavHostFragment put
 * into this frame while it is on screen. It knows it is in the panel ([QonectaSettingsFragment.ARG_IN_PANEL]):
 * no back/home/disconnect buttons, nothing that would close or restart the projection, and every change is
 * passed on ([PanelSettingsBridge]) so the panel applies it at once.
 */
class PanelSettingsHost(
    context: Context,
    private val settings: Settings,
    /** The panel's own reactions to a change (the same ones its old settings screen used). */
    private val panelCallbacks: PlusSettingsView.Callbacks,
) : FrameLayout(context) {

    private val activity: FragmentActivity? = findActivity(context) as? FragmentActivity
    private var navHost: NavHostFragment? = null

    init {
        id = generateViewId()
        setBackgroundColor(0xFF070B11.toInt())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PanelSettingsBridge.attach(settings, panelCallbacks)
        show()
    }

    override fun onDetachedFromWindow() {
        hide()
        PanelSettingsBridge.detach(panelCallbacks)
        super.onDetachedFromWindow()
    }

    private fun show() {
        val act = activity ?: return
        if (navHost != null || act.isFinishing || act.supportFragmentManager.isStateSaved) return
        // The fragment gives itself the home screen's theme and size (QonectaSettingsFragment.getContext).
        val host = NavHostFragment()
        navHost = host
        runCatching {
            val fm = act.supportFragmentManager
            val tx = fm.beginTransaction()
            // One left from before the projection's screen was re-created by Android (it has no frame to go to).
            fm.findFragmentByTag(TAG)?.let { tx.remove(it) }
            tx.add(id, host, TAG)
                .setPrimaryNavigationFragment(host)
                .commitNow()
            val nav = host.navController
            val graph = nav.navInflater.inflate(R.navigation.nav_graph)
            graph.setStartDestination(R.id.qonectaSettingsFragment)
            nav.setGraph(graph, Bundle().apply { putBoolean(QonectaSettingsFragment.ARG_IN_PANEL, true)
                putBoolean(QonectaSettingsFragment.ARG_BRISA, PanelLook.brisa) })
            AppLog.i("[QU-Panel] settings: home-screen settings shown in the panel")
        }.onFailure {
            AppLog.e("[QU-Panel] settings: could not show the home-screen settings in the panel", it)
            navHost = null
        }
    }

    private fun hide() {
        val act = activity ?: return
        val host = navHost ?: return
        navHost = null
        if (act.isFinishing || act.isDestroyed || act.supportFragmentManager.isStateSaved) return
        runCatching { act.supportFragmentManager.beginTransaction().remove(host).commitNowAllowingStateLoss() }
    }

    /** Back inside the settings' own sub-screens (key map, DPI...); false when already on the main list. */
    fun handleBack(): Boolean = navHost?.navController?.popBackStack() == true

    companion object {
        private const val TAG = "qonecta-panel-settings"

        /** Whether the panel can show the home-screen settings here (the projection is a FragmentActivity). */
        fun canHost(context: Context): Boolean = findActivity(context) is FragmentActivity

        private fun findActivity(context: Context): Activity? {
            var c: Context? = context
            while (c != null) {
                if (c is Activity) return c
                c = (c as? ContextWrapper)?.baseContext
            }
            return null
        }
    }
}

/**
 * From the settings shown in the panel to the panel: after every saved change (bar sections, colours, Night Panel,
 * «bar always visible», Personalización...) the panel applies it at once, as its own settings screen did.
 */
object PanelSettingsBridge {
    @Volatile
    private var callbacks: PlusSettingsView.Callbacks? = null

    @Volatile
    private var settings: Settings? = null

    @Volatile
    private var lookSignature: String? = null

    fun attach(settings: Settings, callbacks: PlusSettingsView.Callbacks) {
        this.settings = settings
        this.callbacks = callbacks
        lookSignature = signature(settings)
    }

    fun detach(callbacks: PlusSettingsView.Callbacks) {
        if (this.callbacks === callbacks) {
            this.callbacks = null
            this.settings = null
        }
    }

    /** Any saved change. The panel is repainted only when its colours or day/night choice changed. */
    fun notifyChanged() {
        val cb = callbacks ?: return
        val st = settings ?: return
        runCatching {
            cb.onRailConfigChanged()
            cb.onExtendedSettingsChanged()
            cb.onNightPanelChanged()
            val sig = signature(st)
            if (sig != lookSignature) {
                lookSignature = sig
                cb.onThemeChanged()
            }
        }.onFailure { AppLog.e("[QU-Panel] settings: applying a change to the panel failed", it) }
    }

    private fun signature(s: Settings): String =
        listOf(
            s.extendedRailColorHex, s.extendedRailAccentHex, s.extendedThemeMode,
            PanelLook.presetId, PanelLook.customHue, PanelLook.oledBlack, PanelLook.panelColor, PanelLook.darkenPct,
            PanelLook.uiScalePct, PanelLook.borderStyle, PanelLook.cornerStyle, PanelLook.fontId, PanelLook.themeId,
        ).joinToString("|")
}
