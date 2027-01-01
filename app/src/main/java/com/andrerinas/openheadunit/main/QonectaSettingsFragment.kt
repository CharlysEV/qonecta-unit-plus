package com.andrerinas.openheadunit.main

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.text.InputType
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.navigation.fragment.findNavController
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.aap.MediaKeyRoutingPolicy
import com.andrerinas.openheadunit.aap.PlaybackFocusPolicy
import com.andrerinas.openheadunit.aap.SoftApState
import com.andrerinas.openheadunit.cluster.ClusterMapController
import com.andrerinas.openheadunit.utils.AppPermissions
import com.andrerinas.openheadunit.utils.BluetoothHelper
import com.andrerinas.openheadunit.utils.DiagnosticExportStore
import com.andrerinas.openheadunit.utils.DiagnosticReport
import com.andrerinas.openheadunit.utils.LocaleHelper
import com.andrerinas.openheadunit.utils.LogExporter
import com.andrerinas.openheadunit.utils.QrCodeGenerator
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SettingsBackupManager
import com.andrerinas.openheadunit.utils.SoftApStateReader
import com.andrerinas.openheadunit.utils.SystemUI
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.headqlink.unit.extended.PanelSettingsBridge
import com.headqlink.unit.extended.PanelTheme
import com.headqlink.unit.extended.plus.PlusSettingsView
import com.headqlink.unit.files.CarFiles
import com.headqlink.unit.files.CarReturnPillOverlay
import com.headqlink.unit.look.HomeLook
import com.headqlink.unit.look.LookApplier
import com.headqlink.unit.extended.PanelFormat
import com.shilapi.xcertplay.AirPlayPersistence
import com.shilapi.xcertplay.CarPlayHostActivity
import com.shilapi.xcertplay.CarPlayLoopbackSimulator
import com.shilapi.xcertplay.LeapCarPlayPreferences
import com.shilapi.xcertplay.airplay.CarPlaySize
import com.shilapi.xcertplay.media.MediaAudioBuffer
import com.shilapi.xcertplay.orchestration.ManualHotspotBand
import com.shilapi.xcertplay.orchestration.ManualHotspotValidation
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pantalla unificada de Ajustes de Qonecta Unit CORE en 2 paneles (estilo Cockpit Qonecta).
 * Unifica Android Auto y Apple CarPlay con guardado automático instantáneo, cero pantallas
 * heredadas azules/planas y cero opciones muertas.
 */
/** #161: how far the cluster map moves each way (steps of 40 px across, 25 px up/down). */
private const val CLUSTER_POS_MAX = 12

class QonectaSettingsFragment : Fragment() {

    private data class CategorySpec(val id: Int, val labelRes: Int, val iconRes: Int, val customLabel: String? = null)

    private val categories = listOf(
        CategorySpec(TAB_ESSENTIALS, R.string.qu_set_tab_essentials, R.drawable.ic_directions_car),
        CategorySpec(TAB_EXTENDED, R.string.qu_set_tab_extended, R.drawable.ic_da_display),
        CategorySpec(TAB_LOOK, R.string.qu_plus_set_sec_look, R.drawable.ic_image),
        CategorySpec(TAB_CONNECTION, R.string.qu_set_tab_connection, R.drawable.ic_network_wifi_white),
        CategorySpec(TAB_DISPLAY, R.string.qu_set_tab_display, R.drawable.ic_da_display),
        CategorySpec(TAB_AUDIO, R.string.qu_set_tab_audio, R.drawable.ic_settings_quick),
        CategorySpec(TAB_SERVICES, R.string.qu_plus_set_sec_services, R.drawable.ic_apps),
        CategorySpec(TAB_ADVANCED, R.string.qu_set_tab_advanced, R.drawable.ic_da_diagnostics),
        CategorySpec(TAB_ABOUT, R.string.qu_set_tab_about, R.drawable.ic_da_about),
    )

    private val settings get() = App.provide(requireContext()).settings

    /**
     * Shown in the Extended panel's ⚙ tab (PanelSettingsHost) instead of its own screen: same settings, but nothing
     * may close or restart the projection, and every change goes to the panel at once (PanelSettingsBridge).
     */
    private val inPanel: Boolean get() = arguments?.getBoolean(ARG_IN_PANEL) == true
    private var panelContext: Context? = null

    /**
     * In the panel the fragment lives in Android Auto's / CarPlay's activity: give it the same theme and size as
     * on the home screen (SettingsActivity: AppTheme + DiAutoSettings, density × «Escala de interfaz»).
     */
    override fun getContext(): Context? {
        val base = super.getContext() ?: return null
        if (!inPanel) return base
        panelContext?.let { return it }
        val cfg = Configuration(base.resources.configuration)
        val scale = Settings(base).uiScaleSettingsPercent / 100f
        cfg.densityDpi = (base.resources.displayMetrics.densityDpi * scale).toInt().coerceAtLeast(80)
        val themed = ContextThemeWrapper(base, R.style.AppTheme).apply {
            applyOverrideConfiguration(cfg)
            theme.applyStyle(R.style.ThemeOverlay_DiAutoSettings, true)
        }
        panelContext = themed
        return themed
    }

    override fun onGetLayoutInflater(savedInstanceState: Bundle?): LayoutInflater {
        val inflater = super.onGetLayoutInflater(savedInstanceState)
        return if (inPanel) inflater.cloneInContext(requireContext()) else inflater
    }

    override fun onDetach() {
        panelContext = null
        super.onDetach()
    }
    private var activeTab = TAB_ESSENTIALS
    private var expertExpanded = false
    private var exportingDiag = false
    private var savedBadgeJob: Job? = null

    private var savedBadge: TextView? = null
    private var sideRailScroll: View? = null
    private var sideRailContainer: LinearLayout? = null
    private var railDivider: View? = null
    private var topTabsScroll: View? = null
    private var topTabsContainer: LinearLayout? = null
    private var contentScroll: ScrollView? = null
    private var contentContainer: LinearLayout? = null

    private val carFilesPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        CarReturnPillOverlay.dismiss()
        if (result.resultCode == Activity.RESULT_OK && result.data?.data != null) {
            Toast.makeText(requireContext(), getString(R.string.qu_files_picker_tip), Toast.LENGTH_LONG).show()
        }
    }

    private val openUsbTreeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        CarReturnPillOverlay.dismiss()
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        if (uri != null) {
            runCatching {
                requireContext().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            settings.usbDiagTreeUri = uri.toString()
            flashSaved()
            exportUnifiedDiagnosticsToTree(uri)
        }
    }

    private val overlayPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        CarReturnPillOverlay.dismiss()
        if (isAdded) renderActiveTab(preserveScroll = true)
    }

    /** Only asks for RECORD_AUDIO; CarPlay also asks on its own at start if it is still missing. */
    private val carPlayMicPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        if (!granted) {
            Toast.makeText(requireContext(), getString(R.string.qx_mic_denied), Toast.LENGTH_SHORT).show()
        }
    }

    private val experimentalMicPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!isAdded) return@registerForActivityResult
        settings.experimentalCarMicEnabled = granted
        if (granted) {
            flashSaved(reconnectNeeded = true)
        } else {
            Toast.makeText(
                requireContext(),
                getString(R.string.qx_mic_denied),
                Toast.LENGTH_SHORT,
            ).show()
        }
        renderActiveTab(preserveScroll = true)
    }

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(SettingsBackupManager.MIME_TYPE)
    ) { uri ->
        CarReturnPillOverlay.dismiss()
        if (uri != null) exportBackupToUri(uri)
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        CarReturnPillOverlay.dismiss()
        if (uri != null) importBackupFromUri(uri)
    }

    private val createDiagDocLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        CarReturnPillOverlay.dismiss()
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        if (uri != null) exportUnifiedDiagnostics(uri)
    }

    private val onboardingLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (isAdded) renderActiveTab()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeTab = savedInstanceState?.getInt(KEY_ACTIVE_TAB)
            ?: (if (inPanel) lastPanelTab else null)
            ?: activity?.intent?.getIntExtra(SettingsActivity.EXTRA_INITIAL_TAB, TAB_ESSENTIALS)
            ?: TAB_ESSENTIALS
        expertExpanded = savedInstanceState?.getBoolean(KEY_EXPERT_EXPANDED) ?: false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_ACTIVE_TAB, activeTab)
        outState.putBoolean(KEY_EXPERT_EXPANDED, expertExpanded)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflater.inflate(R.layout.fragment_qonecta_settings, container, false)

    override fun onViewCreated(view: View, state: Bundle?) {
        savedBadge = view.findViewById(R.id.qset_saved_badge)
        sideRailScroll = view.findViewById(R.id.qset_side_rail_scroll)
        sideRailContainer = view.findViewById(R.id.qset_side_rail_container)
        railDivider = view.findViewById(R.id.qset_rail_divider)
        topTabsScroll = view.findViewById(R.id.qset_top_tabs_scroll)
        topTabsContainer = view.findViewById(R.id.qset_top_tabs_container)
        contentScroll = view.findViewById(R.id.qset_content_scroll)
        contentContainer = view.findViewById(R.id.qset_content_container)

        view.findViewById<View>(R.id.qset_back_button)?.setOnClickListener {
            if (!inPanel) requireActivity().finish()
        }
        if (inPanel) {
            // The panel has its own way back (the bar); these would close or stop the projection.
            for (id in intArrayOf(R.id.qset_back_button, R.id.qset_home_button, R.id.qset_disconnect_button)) {
                view.findViewById<View>(id)?.visibility = View.GONE
            }
            // The panel is narrower than the screen: pick tabs on the side or on top by its real width.
            var lastWide: Boolean? = null
            view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val wide = isWide()
                if (v.width > 0 && wide != lastWide) {
                    lastWide = wide
                    v.post {
                        if (!isAdded) return@post
                        configurePaneLayout()
                        renderNavRail()
                    }
                }
            }
        }

        view.findViewById<View>(R.id.qset_home_button)?.setOnClickListener {
            openHomeMenuFromSettings()
        }

        view.findViewById<View>(R.id.qset_disconnect_button)?.setOnClickListener {
            disconnectActiveSessionAndGoHome()
        }
        refreshSessionActionButtons(view)

        // Receive DPI return result cleanly
        findNavController().currentBackStackEntry
            ?.savedStateHandle
            ?.getLiveData<Int>(DpiSettingsFragment.KEY_DPI_RESULT)
            ?.observe(viewLifecycleOwner) {
                renderActiveTab()
            }

        if (panelBrisa) {
            view.setBackgroundColor(PanelFormat.BG)
            view.findViewById<View>(R.id.qset_content_scroll).setBackgroundColor(PanelFormat.BG)
            view.findViewById<View>(R.id.qset_side_rail_scroll).setBackgroundColor(RAIL_BG)
            view.findViewById<View>(R.id.qset_top_tabs_scroll).setBackgroundColor(RAIL_BG)
            view.findViewById<View>(R.id.qset_rail_divider).setBackgroundColor(DIVIDER)
            val bar = view.findViewById<View>(R.id.qset_back_button).parent as ViewGroup
            bar.setBackgroundColor(RAIL_BG)
            fun tintTitle(v: View) {
                if (v is TextView && v.id == View.NO_ID) v.setTextColor(TEXT_MAIN)
                if (v is ViewGroup) for (i in 0 until v.childCount) tintTitle(v.getChildAt(i))
            }
            tintTitle(bar)
        } else HomeLook.ensureLoaded(requireContext())
        configurePaneLayout()
        renderNavRail()
        renderActiveTab()

        // Keep live 5 GHz channel status updated while on Connection tab
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AapService.wifiDirectChannelInfo.collect {
                        if (activeTab == TAB_CONNECTION && isAdded) renderActiveTab(preserveScroll = true)
                    }
                }
                launch {
                    AapService.wifiCoexistenceWarning.collect {
                        if (activeTab == TAB_CONNECTION && isAdded) renderActiveTab(preserveScroll = true)
                    }
                }
                launch {
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.status.collect {
                        if (activeTab == TAB_CONNECTION && isAdded) renderActiveTab(preserveScroll = true)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        view?.let { refreshSessionActionButtons(it) }
        renderActiveTab(preserveScroll = true)
    }

    private fun refreshSessionActionButtons(root: View) {
        val ctx = context ?: return
        if (inPanel) return
        val hasCp = com.shilapi.xcertplay.CarPlayBackgroundSession.hasSession()
        val hasAa = App.provide(ctx).commManager.isConnected
        root.findViewById<View>(R.id.qset_disconnect_button)?.visibility =
            if (hasCp || hasAa) View.VISIBLE else View.GONE
    }

    private fun openHomeMenuFromSettings() {
        val act = activity ?: return
        val i = Intent(act, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (com.shilapi.xcertplay.CarPlayBackgroundSession.hasSession()) {
            i.putExtra("extra_home_protocol", "carplay")
        }
        startActivity(i)
        act.finish()
    }

    private fun disconnectActiveSessionAndGoHome() {
        val act = activity ?: return
        val app = App.provide(act)
        if (app.commManager.isConnected) {
            runCatching {
                ContextCompat.startForegroundService(
                    act,
                    Intent(act, com.andrerinas.openheadunit.aap.AapService::class.java).apply {
                        action = com.andrerinas.openheadunit.aap.AapService.ACTION_DISCONNECT
                    },
                )
            }
        }
        if (com.shilapi.xcertplay.CarPlayBackgroundSession.hasSession()) {
            com.shilapi.xcertplay.CarPlayBackgroundSession.stop {
                act.runOnUiThread { openHomeMenuFromSettings() }
            }
        } else {
            openHomeMenuFromSettings()
        }
    }

    private fun isWide(): Boolean {
        val w = view?.width ?: 0
        if (inPanel && w > 0) return w / resources.displayMetrics.density >= 720f
        return resources.configuration.screenWidthDp >= 720
    }

    private fun configurePaneLayout() {
        val wide = isWide()
        sideRailScroll?.visibility = if (wide) View.VISIBLE else View.GONE
        railDivider?.visibility = if (wide) View.VISIBLE else View.GONE
        topTabsScroll?.visibility = if (wide) View.GONE else View.VISIBLE
        if (!wide) {
            contentContainer?.setPadding(dp(18), dp(16), dp(18), dp(28))
        }
    }

    private fun renderNavRail() {
        val wide = isWide()
        if (wide) {
            val rail = sideRailContainer ?: return
            rail.removeAllViews()
            categories.forEach { cat ->
                val selected = cat.id == activeTab
                val item = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(13), dp(14), dp(13))
                    background = rippleRounded(
                        fill = if (selected) ACCENT_DARK_BG else Color.TRANSPARENT,
                        stroke = if (selected) ACCENT else Color.TRANSPARENT,
                        radiusDp = 16,
                        strokeDp = if (selected) 2 else 0,
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (activeTab != cat.id) {
                            activeTab = cat.id
                            renderNavRail()
                            renderActiveTab(preserveScroll = false)
                        }
                    }
                }
                item.addView(ImageView(requireContext()).apply {
                    setImageResource(cat.iconRes)
                    imageTintList = ColorStateList.valueOf(if (selected) ACCENT else TEXT_DIM)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) })
                item.addView(TextView(requireContext()).apply {
                    text = cat.customLabel ?: getString(cat.labelRes)
                    textSize = 16f
                    typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) ACCENT else TEXT_MAIN)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                rail.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        } else {
            val strip = topTabsContainer ?: return
            strip.removeAllViews()
            categories.forEach { cat ->
                val selected = cat.id == activeTab
                val chip = TextView(requireContext()).apply {
                    text = cat.customLabel ?: getString(cat.labelRes)
                    textSize = 14.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (selected) ACCENT else TEXT_DIM)
                    setPadding(dp(16), dp(10), dp(16), dp(10))
                    background = rippleRounded(
                        fill = if (selected) ACCENT_DARK_BG else SURFACE_HI,
                        stroke = if (selected) ACCENT else OUTLINE,
                        radiusDp = 18,
                        strokeDp = if (selected) 2 else 1,
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (activeTab != cat.id) {
                            activeTab = cat.id
                            renderNavRail()
                            renderActiveTab(preserveScroll = false)
                        }
                    }
                }
                strip.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                })
            }
        }
        applyHomeLook()
    }

    private fun renderActiveTab(preserveScroll: Boolean = false) {
        val root = contentContainer ?: return
        val prevY = if (preserveScroll) contentScroll?.scrollY ?: 0 else 0
        root.removeAllViews()

        if (inPanel) lastPanelTab = activeTab
        when (activeTab) {
            TAB_ESSENTIALS -> buildEssentialsTab(root)
            TAB_EXTENDED -> {
                buildExtendedTab(root)
                addPanelSection(root, PlusSettingsView.Section.DISPLAY_CAR)
            }
            TAB_LOOK -> addPanelSection(root, PlusSettingsView.Section.LOOK)
            TAB_CONNECTION -> {
                buildConnectionTab(root)
                addPanelSection(root, PlusSettingsView.Section.CONNECTION)
            }
            TAB_DISPLAY -> buildDisplayTab(root)
            TAB_AUDIO -> buildAudioTab(root)
            TAB_SERVICES -> addPanelSection(root, PlusSettingsView.Section.SERVICES)
            TAB_ADVANCED -> {
                buildAdvancedTab(root)
                addProjectionExtrasCard(root)
            }
            TAB_ABOUT -> buildAboutTab(root)
        }
        applyHomeLook()

        contentScroll?.post { contentScroll?.scrollTo(0, if (preserveScroll) prevY else 0) }
    }

    private fun flashSaved(reconnectNeeded: Boolean = false) {
        settings.commit()
        if (inPanel) PanelSettingsBridge.notifyChanged()
        val badge = savedBadge ?: return
        badge.text = if (reconnectNeeded) "✓ ${getString(R.string.qu_set_reconnect_hint)}" else "✓ ${getString(R.string.qu_set_saved_toast)}"
        badge.visibility = View.VISIBLE
        badge.alpha = 1f
        savedBadgeJob?.cancel()
        savedBadgeJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(if (reconnectNeeded) 2600L else 1400L)
            if (isAdded) {
                badge.animate().alpha(0f).setDuration(250).withEndAction {
                    badge.visibility = View.INVISIBLE
                }.start()
            }
        }
    }

    // -------------------------------------------------------------------------
    // TAB 0: ESSENTIALS
    // -------------------------------------------------------------------------
    private fun buildEssentialsTab(root: LinearLayout) {
        addCard(root, getString(R.string.qu_set_sec_bars)) { card ->
            val currentBarIdx = when (settings.fullscreenMode) {
                Settings.FullscreenMode.IMMERSIVE, Settings.FullscreenMode.IMMERSIVE_WITH_NOTCH -> 0
                Settings.FullscreenMode.STATUS_ONLY -> 1
                Settings.FullscreenMode.NONE -> 2
            }
            addSegmentedRow(
                card,
                title = getString(R.string.qu_set_car_bars_title),
                subtitle = getString(R.string.qu_set_car_bars_desc),
                options = listOf(
                    getString(R.string.qu_set_bar_immersive),
                    getString(R.string.qu_set_bar_status),
                    getString(R.string.qu_set_bar_visible),
                ),
                selectedIndex = currentBarIdx,
            ) { idx ->
                val mode = when (idx) {
                    0 -> Settings.FullscreenMode.IMMERSIVE
                    1 -> Settings.FullscreenMode.STATUS_ONLY
                    else -> Settings.FullscreenMode.NONE
                }
                settings.fullscreenMode = mode
                val hideTop = mode != Settings.FullscreenMode.NONE
                val hideBottom = mode == Settings.FullscreenMode.IMMERSIVE || mode == Settings.FullscreenMode.IMMERSIVE_WITH_NOTCH
                AirPlayPersistence.saveHideTopBar(requireContext(), hideTop)
                AirPlayPersistence.saveHideBottomBar(requireContext(), hideBottom)
                requireActivity().findViewById<View>(R.id.settings_nav_host)?.let { host ->
                    SystemUI.apply(requireActivity().window, host, mode)
                }
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }

            addDivider(card)

            val nightModes = listOf(
                Settings.NightMode.AUTO,
                Settings.NightMode.DAY,
                Settings.NightMode.NIGHT,
                Settings.NightMode.CAR_SIGNAL,
                Settings.NightMode.LIGHT_SENSOR,
                Settings.NightMode.MANUAL_TIME,
            )
            val nightLabels = resources.getStringArray(R.array.night_mode)
            val currentNightName = nightLabels.getOrElse(settings.nightMode.value) { nightLabels[0] }
            addActionRow(
                card,
                title = getString(R.string.qu_set_night_mode_title),
                subtitle = getString(R.string.qu_set_night_mode_desc),
                valueText = currentNightName,
            ) {
                val labels = nightModes.map { mode -> nightLabels.getOrElse(mode.value) { mode.name } }.toTypedArray()
                val curIdx = nightModes.indexOf(settings.nightMode).coerceAtLeast(0)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.qu_set_night_mode_title)
                    .setSingleChoiceItems(labels, curIdx) { dlg, which ->
                        settings.nightMode = nightModes[which]
                        requireContext().sendBroadcast(
                            Intent(AapService.ACTION_REQUEST_NIGHT_MODE_UPDATE).setPackage(requireContext().packageName)
                        )
                        flashSaved()
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            addDivider(card)

            addSwitchRow(
                card,
                title = getString(R.string.qu_set_rhd_title),
                subtitle = getString(R.string.qu_set_rhd_desc),
                checked = settings.rightHandDrive,
            ) { checked ->
                settings.rightHandDrive = checked
                AirPlayPersistence.saveRightHandDrive(requireContext(), checked)
                flashSaved(reconnectNeeded = true)
            }
        }

        addCard(root, getString(R.string.qu_set_sec_general)) { card ->
            val locales = LocaleHelper.getAvailableLocales(requireContext())
            val curCode = settings.appLanguage
            val curLangDisplay = LocaleHelper.stringToLocale(curCode)?.let { LocaleHelper.getDisplayName(it) }
                ?: getString(R.string.system_default)
            addActionRow(
                card,
                title = getString(R.string.app_language),
                subtitle = getString(R.string.change_language),
                valueText = curLangDisplay,
            ) {
                val names = mutableListOf(getString(R.string.system_default))
                val codes = mutableListOf("")
                locales.forEach { loc ->
                    names += LocaleHelper.getDisplayName(loc)
                    codes += LocaleHelper.localeToString(loc)
                }
                val idx = codes.indexOf(curCode).coerceAtLeast(0)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.change_language)
                    .setSingleChoiceItems(names.toTypedArray(), idx) { dlg, which ->
                        val chosen = codes[which]
                        dlg.dismiss()
                        if (chosen != curCode) {
                            settings.appLanguage = chosen
                            settings.commit()
                            requireContext().sendBroadcast(
                                Intent(MainActivity.ACTION_RECREATE_MAIN).setPackage(requireContext().packageName)
                            )
                            restartScreen()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            addDivider(card)

            val startupKeys = listOf("last", "aa", "carplay", "car")
            val startupLabels = arrayOf(
                getString(R.string.qu_startup_last),
                getString(R.string.qu_startup_aa),
                getString(R.string.qu_startup_carplay),
                getString(R.string.qu_startup_car),
            )
            val curStartupIdx = startupKeys.indexOf(settings.homeStartupScreen).coerceAtLeast(0)
            addActionRow(
                card,
                title = getString(R.string.qu_startup_screen_title),
                subtitle = getString(R.string.qu_startup_screen_desc),
                valueText = startupLabels[curStartupIdx],
            ) {
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.qu_startup_screen_title)
                    .setSingleChoiceItems(startupLabels, curStartupIdx) { dlg, which ->
                        val chosen = startupKeys[which]
                        settings.homeStartupScreen = chosen
                        if (chosen == "aa" || chosen == "carplay") {
                            settings.lastHomeProtocol = chosen
                        }
                        flashSaved()
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                        FavouriteStartupNotice.afterChosen(requireContext(), chosen)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            addDivider(card)

            // Whole home theme (lettering, colour, corners, icons, size). The Extended panel has its own.
            addActionRow(
                card,
                title = getString(R.string.ql_theme_title),
                subtitle = getString(R.string.ql_theme_row_desc),
                valueText = getString(com.headqlink.unit.look.QonectaThemes.homeLabelRes(requireContext())),
            ) {
                com.headqlink.unit.look.HomeLookDialogs.showThemePicker(requireContext()) {
                    if (isAdded) renderActiveTab(preserveScroll = true)
                }
            }

            addDivider(card)

            // The home editor lives on the home screen itself: close Settings and open it there.
            addActionRow(
                card,
                title = getString(R.string.ql_home_customize),
                subtitle = getString(R.string.ql_home_customize_desc),
                valueText = getString(R.string.ql_edit_title),
            ) {
                com.headqlink.unit.look.HomeCustomizer.pendingEdit = true
                if (inPanel) {
                    // From the panel: go to the home screen's editor, the projection keeps running behind.
                    startActivity(
                        Intent(requireContext(), MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    )
                } else {
                    requireActivity().finish()
                }
            }

            addDivider(card)

            val curHomeScale = settings.uiScaleHomePercent
            val scaleIdx = when {
                curHomeScale <= 105 -> 0
                curHomeScale >= 128 -> 2
                else -> 1
            }
            addSegmentedRow(
                card,
                title = getString(R.string.qu_set_ui_scale_title),
                subtitle = getString(R.string.qu_set_ui_scale_desc),
                options = listOf(
                    getString(R.string.qu_set_scale_compact),
                    getString(R.string.qu_set_scale_standard),
                    getString(R.string.qu_set_scale_large),
                ),
                selectedIndex = scaleIdx,
            ) { idx ->
                val (homeP, setP) = when (idx) {
                    0 -> 100 to 110
                    2 -> 130 to 145
                    else -> 115 to 130
                }
                settings.uiScaleHomePercent = homeP
                settings.uiScaleSettingsPercent = setP
                settings.commit()
                requireContext().sendBroadcast(
                    Intent(MainActivity.ACTION_RECREATE_MAIN).setPackage(requireContext().packageName)
                )
                restartScreen()
            }

            addDivider(card)

            addActionRow(
                card,
                title = getString(R.string.qu_set_open_wizard),
                subtitle = getString(R.string.auto_optimize_desc),
                valueText = null,
            ) {
                onboardingLauncher.launch(Intent(requireContext(), OnboardingActivity::class.java))
            }
        }
    }

    // -------------------------------------------------------------------------
    // TAB 6: EXTENDED C10 (BARRA LATERAL · COLORES · SECCIONES · 50/50 · SONDAS)
    // -------------------------------------------------------------------------
    private fun buildExtendedTab(root: LinearLayout) {
        addCard(root, getString(R.string.qx_ext_card)) { card ->
            // «Modo Extendido en Android Auto» was here too: the «Modo de Qonecta Unit» selector below covers it.
            addSwitchRow(
                card,
                title = getString(R.string.qu_plus_set_autosplit_title),
                subtitle = getString(R.string.qu_plus_set_autosplit_desc),
                checked = settings.autoStartSplitEnabled,
            ) { checked ->
                settings.autoStartSplitEnabled = checked
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qy_cp_split_areas_title),
                subtitle = getString(R.string.qy_cp_split_areas_desc),
                checked = settings.carPlaySplitViewAreas,
            ) { checked ->
                settings.carPlaySplitViewAreas = checked
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qy_car_photo_c10_title),
                subtitle = getString(R.string.qy_car_photo_c10_desc),
                // Con una foto propia (#155) el C10 la enseña aunque este ajuste esté apagado: que el interruptor lo
                // refleje, y que apagarlo devuelva el 3D (#209: no había forma de volver desde el coche).
                checked = settings.carPhotoOnC10 || (!settings.carOwnPhotoOffOnC10 &&
                    com.headqlink.unit.extended.CarPhotoStore.state(requireContext()).own),
            ) { checked ->
                settings.carPhotoOnC10 = checked
                // Apagado: vuelve el 3D aunque Companion siga mandando la foto «Mía» al conectar.
                settings.carOwnPhotoOffOnC10 = !checked
                flashSaved()
            }
            // «Tema del Panel Extendido» was here too: Personalización › Fondo has the same choice and more.
            addDivider(card)
            val curVarKey = settings.c10Variant.lowercase()
            val curVarLabel = if (curVarKey == "auto") {
                getString(R.string.qx_auto)
            } else {
                com.headqlink.unit.extended.ChargeLogEngine.resolveProfile(curVarKey, Double.NaN, false).localShortLabel(requireContext())
            }
            addActionRow(
                card,
                title = getString(R.string.qx_model_title),
                subtitle = getString(R.string.qx_model_desc),
                valueText = "$curVarLabel ▾",
            ) {
                val opts = buildList {
                    add(
                        com.andrerinas.openheadunit.utils.QonectaCarDialog.ModeOption(
                            label = getString(R.string.qx_model_auto),
                            desc = getString(R.string.qx_model_auto_desc),
                            selected = curVarKey == "auto",
                        ) {
                            settings.c10Variant = "auto"
                            flashSaved()
                            renderActiveTab(preserveScroll = true)
                        },
                    )
                    for (prof in com.headqlink.unit.extended.ChargeLogEngine.ALL_PROFILES) {
                        val dcWindow = if (prof.charge10to80Min > 0) "10–80% ${prof.charge10to80Min} min" else "30–80% ${prof.charge30to80Min} min"
                        add(
                            com.andrerinas.openheadunit.utils.QonectaCarDialog.ModeOption(
                                label = prof.localLabel(requireContext()),
                                desc = "${prof.drivetrain} · ${prof.horsePowerCv} ${getString(R.string.qw_hp_unit)} (${prof.torqueNm} Nm) · WLTP ${prof.wltpRangeKm} km · DC ${prof.peakKw.toInt()} kW ($dcWindow)",
                                selected = curVarKey == prof.settingKey,
                            ) {
                                settings.c10Variant = prof.settingKey
                                flashSaved()
                                renderActiveTab(preserveScroll = true)
                            },
                        )
                    }
                }
                com.andrerinas.openheadunit.utils.QonectaCarDialog.showModePicker(
                    context = requireContext(),
                    title = getString(R.string.qx_model),
                    options = opts,
                    cancelLabel = getString(android.R.string.cancel),
                )
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qx_open_ext),
                subtitle = getString(R.string.qx_open_ext_desc),
                valueText = getString(R.string.qx_open),
            ) {
                startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
            }
            addDivider(card)
            val curModeIdx = when {
                settings.playOnlyMode -> 1
                settings.extendedMode -> 0
                else -> 2
            }
            addSegmentedRow(
                card,
                title = getString(R.string.qu_mode_dialog_title),
                subtitle = getString(
                    when (curModeIdx) {
                        1 -> R.string.qu_mode_extended_only_desc
                        2 -> R.string.qu_mode_aa_cp_only_desc
                        else -> R.string.qu_mode_both_desc
                    },
                ),
                options = listOf(
                    getString(R.string.qu_mode_both_label),
                    getString(R.string.qu_mode_extended_only_label),
                    getString(R.string.qu_mode_aa_cp_only_label),
                ),
                selectedIndex = curModeIdx,
            ) { idx ->
                when (idx) {
                    1 -> {
                        settings.extendedMode = true
                        settings.playOnlyMode = true
                    }
                    2 -> {
                        settings.extendedMode = false
                        settings.playOnlyMode = false
                    }
                    else -> {
                        settings.extendedMode = true
                        settings.playOnlyMode = false
                    }
                }
                settings.commit()
                flashSaved()
                if (idx == 1) {
                    Settings.setUsbAttachedActivityEnabled(requireContext(), false)
                    runCatching { com.shilapi.xcertplay.CarPlayBackgroundSession.stop() }
                    runCatching {
                        requireContext().stopService(
                            Intent(requireContext(), com.andrerinas.openheadunit.aap.AapService::class.java),
                        )
                    }
                    startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
                } else {
                    Settings.setUsbAttachedActivityEnabled(requireContext(), settings.listenForUsbDevices)
                }
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qx_probes),
                subtitle = getString(R.string.qx_probes_desc),
                valueText = getString(R.string.qx_scan),
            ) {
                val report = com.headqlink.unit.extended.SafeSensorDiagnosticScanner.scan(requireContext(), includeCameras = true)
                val sf = com.headqlink.unit.extended.PanelScale.factor(requireContext())
                val sv = ScrollView(requireContext())
                val tv = TextView(requireContext()).apply {
                    text = report
                    setTextColor(TEXT_MAIN)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 15f * sf)
                    typeface = Typeface.MONOSPACE
                    setPadding(dp(20), dp(14), dp(20), dp(14))
                }
                sv.addView(tv)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(getString(R.string.qx_probes_title))
                    .setView(sv)
                    .setPositiveButton(R.string.core_close, null)
                    .show()
            }
        }

        // Personalización de color de la barra lateral (10 presets + #Hex + 8 resaltados)
        addCard(root, getString(R.string.qx_rail_color)) { card ->
            card.addView(TextView(requireContext()).apply {
                text = getString(R.string.qx_rail_bg_desc)
                textSize = 13.5f
                setTextColor(TEXT_DIM)
                setPadding(0, 0, 0, dp(10))
            })
            val bgPresets = listOf(
                "" to getString(R.string.qx_auto),
                "#000000" to "OLED",
                "#2C3748" to getString(R.string.qx_c_graphite),
                "#154378" to getString(R.string.qx_c_blue),
                "#0F5C4E" to getString(R.string.qx_c_green),
                "#4B2D7F" to getString(R.string.qx_c_violet),
                "#7D1F35" to getString(R.string.qx_c_burgundy),
                "#8A5016" to getString(R.string.qx_c_copper),
                "#5A6B7D" to getString(R.string.qx_c_titanium),
                "#DCE5F0" to getString(R.string.qx_c_silver),
                "#F2EFE9" to getString(R.string.qx_c_cream),
                "#FFFFFF" to getString(R.string.qx_c_white),
            )
            val bgScroll = android.widget.HorizontalScrollView(requireContext()).apply { isHorizontalScrollBarEnabled = false }
            val bgRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val curBg = settings.extendedRailColorHex
            for ((hex, label) in bgPresets) {
                val active = curBg.equals(hex, ignoreCase = true)
                val fillCol = if (hex.isEmpty()) 0xFF0A1018.toInt() else Color.parseColor(hex)
                val luma = 0.299 * Color.red(fillCol) + 0.587 * Color.green(fillCol) + 0.114 * Color.blue(fillCol)
                val light = luma >= 150.0
                val item = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true
                    setOnClickListener {
                        settings.extendedRailColorHex = hex
                        flashSaved()
                        renderActiveTab(preserveScroll = true)
                    }
                }
                val dot = TextView(requireContext()).apply {
                    text = if (active) "✓" else if (hex.isEmpty()) "A" else ""
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(if (light) 0xFF0A0E14.toInt() else Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fillCol)
                        setStroke(dp(if (active) 3 else 1), if (active) ACCENT else OUTLINE_STRONG)
                    }
                }
                item.addView(dot, LinearLayout.LayoutParams(dp(44), dp(44)))
                item.addView(
                    TextView(requireContext()).apply {
                        text = label
                        textSize = 11f
                        setTextColor(if (active) ACCENT else TEXT_DIM)
                        typeface = if (active) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
                        gravity = Gravity.CENTER
                        maxLines = 1
                    },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
                )
                bgRow.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(12) })
            }
            val hexBtn = TextView(requireContext()).apply {
                text = "#Hex"
                textSize = 13.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(ACCENT)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = rippleRounded(SURFACE_HI, OUTLINE_STRONG, radiusDp = 22, strokeDp = 1)
                isClickable = true
                setOnClickListener {
                    val et = EditText(requireContext()).apply {
                        hint = "#0D1B2A"
                        setText(settings.extendedRailColorHex)
                        setTextColor(TEXT_MAIN)
                        setHintTextColor(TEXT_FAINT)
                        setSingleLine(true)
                    }
                    MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                        .setTitle(getString(R.string.qx_hex_title))
                        .setView(et)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val raw = et.text?.toString()?.trim().orEmpty()
                            val norm = if (raw.isNotEmpty() && !raw.startsWith("#")) "#$raw" else raw
                            if (norm.isEmpty() || norm.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                                settings.extendedRailColorHex = norm.lowercase(Locale.ROOT)
                                flashSaved()
                                renderActiveTab(preserveScroll = true)
                            } else {
                                Toast.makeText(requireContext(), getString(R.string.qx_hex_format), Toast.LENGTH_SHORT).show()
                            }
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            }
            bgRow.addView(hexBtn)
            bgScroll.addView(bgRow)
            card.addView(bgScroll)

            card.addView(TextView(requireContext()).apply {
                text = getString(R.string.qx_rail_accent)
                textSize = 13.5f
                setTextColor(TEXT_DIM)
                setPadding(0, dp(14), 0, dp(10))
            })
            val accPresets = listOf("", "#00E5C7", "#20E89A", "#38BDF8", "#A78BFA", "#F59E0B", "#FB7185", "#FFFFFF")
            val accScroll = android.widget.HorizontalScrollView(requireContext()).apply { isHorizontalScrollBarEnabled = false }
            val accRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val curAcc = settings.extendedRailAccentHex
            for (hex in accPresets) {
                val active = curAcc.equals(hex, ignoreCase = true)
                val fill = if (hex.isEmpty()) ACCENT else Color.parseColor(hex)
                val light = hex.isEmpty() || hex in setOf("#00E5C7", "#20E89A", "#F59E0B", "#FFFFFF")
                val dot = TextView(requireContext()).apply {
                    text = if (active) "✓" else if (hex.isEmpty()) "A" else ""
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(if (light) 0xFF0A0E14.toInt() else Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fill)
                        setStroke(dp(if (active) 3 else 1), if (active) Color.WHITE else OUTLINE_STRONG)
                    }
                    isClickable = true
                    setOnClickListener {
                        settings.extendedRailAccentHex = hex
                        flashSaved()
                        renderActiveTab(preserveScroll = true)
                    }
                }
                accRow.addView(dot, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
            }
            accScroll.addView(accRow)
            card.addView(accScroll)
        }

        // Secciones visibles en la barra lateral
        addCard(root, getString(R.string.qx_rail_sections)) { card ->
            val tabs = listOf(
                com.headqlink.unit.extended.DriverSideRailView.Tab.CAR.name to (getString(R.string.qu_ext_nav_car) to getString(R.string.qx_rail_sections_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.RADIO.name to (getString(R.string.qu_plus_nav_radio) to getString(R.string.qu_plus_set_item_radio_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.TV.name to (getString(R.string.qu_plus_nav_tv) to getString(R.string.qu_plus_set_item_tv_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.WEB.name to (getString(R.string.qu_plus_nav_web) to getString(R.string.qu_plus_set_item_web_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.GAMES.name to (getString(R.string.qu_plus_nav_games) to getString(R.string.qu_plus_set_item_games_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.KARAOKE.name to (getString(R.string.qu_plus_nav_karaoke) to getString(R.string.qu_plus_set_item_karaoke_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.GUIDE.name to (getString(R.string.qu_plus_nav_guide) to getString(R.string.qu_plus_set_item_guide_desc)),
                com.headqlink.unit.extended.DriverSideRailView.Tab.HOME.name to (getString(R.string.qu_plus_nav_home) to getString(R.string.qu_plus_set_item_home_desc)),
            )
            tabs.forEachIndexed { idx, (tabId, pair) ->
                if (idx > 0) addDivider(card)
                addSwitchRow(
                    card,
                    title = pair.first,
                    subtitle = pair.second,
                    checked = settings.isRailTabVisible(tabId),
                ) { next ->
                    settings.setRailTabVisible(tabId, next)
                    flashSaved()
                }
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_plus_set_split_title),
                subtitle = getString(R.string.qu_plus_set_split_desc),
                checked = settings.railSplitButtonEnabled,
            ) { next ->
                settings.railSplitButtonEnabled = next
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_plus_set_rail_always_title),
                subtitle = getString(R.string.qu_plus_set_rail_always_desc),
                checked = settings.railAlwaysVisible,
            ) { next ->
                settings.railAlwaysVisible = next
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_plus_set_hide_driving_title),
                subtitle = getString(R.string.qu_plus_set_hide_driving_desc),
                checked = settings.autoHideLeisureWhileDriving,
            ) { next ->
                settings.autoHideLeisureWhileDriving = next
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qz_video_lock_title),
                subtitle = getString(R.string.qz_video_lock_desc),
                checked = settings.blockVideoWhileDriving,
            ) { next ->
                settings.blockVideoWhileDriving = next
                flashSaved()
            }
            addDivider(card)
            card.addView(
                pillActionButton("↻ ${getString(R.string.qu_plus_set_restore_all)}", primary = false) {
                    settings.railHiddenTabsCsv = ""
                    settings.railSplitButtonEnabled = true
                    settings.autoHideLeisureWhileDriving = false
                    settings.blockVideoWhileDriving = false
                    settings.extendedRailColorHex = ""
                    settings.extendedRailAccentHex = ""
                    // The way back for a hidden bar (19/12: «soy incapaz de recuperar la barra»).
                    settings.railAlwaysVisible = true
                    flashSaved()
                    renderActiveTab(preserveScroll = true)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(6) },
            )
        }
    }

    // -------------------------------------------------------------------------
    // TAB 1: CONNECTION (UNIFIED AA + CARPLAY + 5 GHZ ACCELERATOR + COMPANION)
    // -------------------------------------------------------------------------
    private fun buildConnectionTab(root: LinearLayout) {
        // Tarjeta Qonecta Companion (solo Android Auto: oculta en modo Apple CarPlay)
        if (!settings.isCarPlayMode) {
            addCard(root, getString(R.string.qu_conn_card_title)) { card ->
                val compSt = com.headqlink.unit.bridgehost.CompanionBridgeHost.status.value
                val compSub = when (compSt.phase) {
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.CONNECTED ->
                        getString(R.string.qu_conn_cs_connected, compSt.deviceName.ifBlank { getString(R.string.qu_conn_cs_phone_fallback) }, compSt.transport)
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.PAIRING ->
                        getString(R.string.qu_conn_cs_pairing)
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.LISTENING ->
                        getString(R.string.qu_conn_cs_listening, compSt.pairedCount)
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.DISABLED ->
                        getString(R.string.qu_conn_cs_disabled)
                }
                addSwitchRow(
                    card,
                    title = getString(R.string.qu_conn_cs_title),
                    subtitle = compSub,
                    checked = settings.btCompanionEnabled,
                ) { next ->
                    settings.btCompanionEnabled = next
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.onSettingChanged(requireContext())
                    flashSaved()
                    renderActiveTab(preserveScroll = true)
                }
                addDivider(card)
                addActionRow(
                    card,
                    title = getString(R.string.qu_conn_pair_title),
                    subtitle = if (compSt.pairedCount > 0) {
                        getString(R.string.qu_conn_pair_sub_paired, compSt.pairedCount)
                    } else {
                        getString(R.string.qu_conn_pair_sub_none)
                    },
                    valueText = "PIN / QR",
                ) {
                    com.headqlink.unit.bridgehost.CompanionPairingDialog.show(requireContext()) {
                        if (isAdded) renderActiveTab(preserveScroll = true)
                    }
                }
                if (settings.btCompanionEnabled) {
                    addDivider(card)
                    addSwitchRow(
                        card,
                        title = getString(R.string.qu_conn_proxy_title),
                        subtitle = getString(R.string.qu_conn_proxy_sub),
                        checked = settings.companionDataProxyEnabled,
                    ) { next ->
                        settings.companionDataProxyEnabled = next
                        flashSaved()
                    }
                    addDivider(card)
                    val phoneNet = com.headqlink.unit.bridgehost.PhoneInternetRoute.endpoint
                    addSwitchRow(
                        card,
                        title = getString(R.string.qu_conn_phone_net_title),
                        subtitle = getString(
                            if (phoneNet != null) R.string.qu_conn_phone_net_active else R.string.qu_conn_phone_net_sub,
                        ),
                        checked = settings.preferPhoneInternet,
                    ) { next ->
                        settings.preferPhoneInternet = next
                        com.headqlink.unit.bridgehost.PhoneInternetRoute.onSettingChanged(requireContext())
                        flashSaved()
                    }
                }
                if (compSt.pairedCount > 0) {
                    addDivider(card)
                    addActionRow(
                        card,
                        title = getString(R.string.qu_conn_forget, compSt.pairedCount),
                        subtitle = getString(R.string.qu_conn_forget_sub),
                        valueText = getString(R.string.qu_conn_forget_btn),
                    ) {
                        com.headqlink.unit.bridgehost.CompanionBridgeHost.forgetAll(requireContext())
                        Toast.makeText(requireContext(), R.string.qu_conn_forgotten, Toast.LENGTH_SHORT).show()
                        renderActiveTab(preserveScroll = true)
                    }
                }
            }
        }

        val currentTransportIdx = when {
            settings.wifi5gEnabled && settings.nativeApTransport == 0 -> 0
            settings.hotspotModeEnabled || (settings.wifiConnectionMode == 3 && settings.nativeApTransport == 1) -> 1
            else -> 2
        }

        addCard(root, getString(R.string.qu_set_sec_wireless)) { card ->
            addSegmentedRow(
                card,
                title = getString(R.string.qu_set_transport_row),
                subtitle = getString(R.string.setup_saved_details_hint),
                options = listOf(
                    getString(R.string.qu_home_mode_p2p),
                    getString(R.string.qu_home_mode_hotspot),
                    getString(R.string.qu_home_mode_usb_only),
                ),
                selectedIndex = currentTransportIdx,
            ) { idx ->
                val ctx = requireContext()
                when (idx) {
                    0 -> {
                        settings.nativeApTransport = 0
                        settings.wifiConnectionMode = 3
                        settings.wifi5gEnabled = true
                        settings.hotspotModeEnabled = false
                        AirPlayPersistence.saveWirelessHotspotMode(ctx, WirelessHotspotMode.WIFI_P2P)
                        AirPlayPersistence.saveWirelessEnabled(ctx, true)
                        ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).apply {
                            action = AapService.ACTION_START_WIRELESS
                        })
                    }
                    1 -> {
                        val ssid = sharedHotspotSsid()
                        val pass = sharedHotspotPassword()
                        if (ManualHotspotValidation.validate(ssid, pass) != null) {
                            showHotspotDialog(ssid, pass) { newSsid, newPass ->
                                saveSharedHotspot(newSsid, newPass)
                                activateCarHotspot()
                                flashSaved()
                                renderActiveTab(preserveScroll = true)
                            }
                            return@addSegmentedRow
                        }
                        activateCarHotspot()
                    }
                    else -> {
                        settings.wifi5gEnabled = false
                        settings.hotspotModeEnabled = false
                        settings.wifiConnectionMode = 0
                        settings.usbModeEnabled = true
                        settings.listenForUsbDevices = true
                        Settings.setUsbAttachedActivityEnabled(ctx, true)
                        AirPlayPersistence.saveWirelessEnabled(ctx, false)
                        if (AapService.isServiceRunning()) {
                            runCatching {
                                ctx.startService(Intent(ctx, AapService::class.java).apply {
                                    action = AapService.ACTION_STOP_WIRELESS
                                })
                            }
                        }
                    }
                }
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }
        }

        if (currentTransportIdx == 0) {
            addCard(root, getString(R.string.qu_set_sec_5g_diag)) { card ->
                val ch = AapService.wifiDirectChannelInfo.value
                val coex = AapService.wifiCoexistenceWarning.value
                card.addView(TextView(requireContext()).apply {
                    text = if (!ch.isNullOrBlank()) "●  $ch" else getString(R.string.qu_set_channel_idle)
                    textSize = 15.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (!ch.isNullOrBlank()) OK_GREEN else TEXT_DIM)
                    setPadding(0, dp(4), 0, dp(8))
                })
                if (!coex.isNullOrBlank()) {
                    card.addView(TextView(requireContext()).apply {
                        text = "⚠  ${getString(R.string.qu_home_coex_warn)}"
                        textSize = 14f
                        setTextColor(WARNING)
                        setPadding(0, 0, 0, dp(10))
                    })
                }
                val btnRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                btnRow.addView(
                    pillActionButton(getString(R.string.qu_set_reset_p2p_now), primary = true) {
                        val ctx = requireContext()
                        val useCarPlayReset = settings.lastHomeProtocol == "carplay" ||
                            com.shilapi.xcertplay.CarPlayBackgroundSession.hasSession()
                        if (useCarPlayReset) {
                            val clearOwnership = {
                                ctx.getSharedPreferences("p2p_ownership", Context.MODE_PRIVATE)
                                    .edit().remove("network_name").apply()
                                ctx.getSharedPreferences("carplay_wifi_p2p", Context.MODE_PRIVATE)
                                    .edit().remove("owned_ssid").apply()
                            }
                            com.shilapi.xcertplay.CarPlayBackgroundSession.stop {
                                activity?.runOnUiThread {
                                    if (!isAdded) return@runOnUiThread
                                    viewLifecycleOwner.lifecycleScope.launch {
                                        withContext(Dispatchers.IO) {
                                            AapService.releaseWirelessForHandoff(1200L)
                                        }
                                        if (!isAdded) return@launch
                                        val manager = ctx.getSystemService(android.net.wifi.p2p.WifiP2pManager::class.java)
                                        if (manager == null) {
                                            Toast.makeText(ctx, getString(R.string.cp_toast_no_p2p), Toast.LENGTH_LONG).show()
                                            return@launch
                                        }
                                        val p2pChannel = manager.initialize(ctx, ctx.mainLooper, null)
                                        try {
                                            manager.requestGroupInfo(p2pChannel) { group ->
                                                if (group == null) {
                                                    p2pChannel.close()
                                                    clearOwnership()
                                                    Toast.makeText(ctx, getString(R.string.qu_home_reset_wifi_toast), Toast.LENGTH_SHORT).show()
                                                    return@requestGroupInfo
                                                }
                                                manager.removeGroup(p2pChannel, object : android.net.wifi.p2p.WifiP2pManager.ActionListener {
                                                    override fun onSuccess() {
                                                        p2pChannel.close()
                                                        clearOwnership()
                                                        if (isAdded) {
                                                            Toast.makeText(ctx, getString(R.string.qu_home_reset_wifi_toast), Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                    override fun onFailure(reason: Int) {
                                                        p2pChannel.close()
                                                        if (isAdded) {
                                                            Toast.makeText(ctx, getString(R.string.cp_toast_p2p_fail), Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                })
                                            }
                                        } catch (_: SecurityException) {
                                            p2pChannel.close()
                                            if (isAdded) {
                                                Toast.makeText(ctx, getString(R.string.core_toast_location_p2p), Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).apply {
                                action = AapService.ACTION_RESTART_WIFI_DIRECT
                            })
                            Toast.makeText(ctx, getString(R.string.qu_home_reset_wifi_toast), Toast.LENGTH_SHORT).show()
                        }
                    },
                    LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) },
                )
                btnRow.addView(
                    pillActionButton(getString(R.string.qu_set_open_wifi), primary = false) {
                        openSystemIntent(Intent(SystemSettings.ACTION_WIFI_SETTINGS))
                    },
                    LinearLayout.LayoutParams(0, dp(52), 1f),
                )
                card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(4)
                })
            }
        }

        if (currentTransportIdx == 1) {
            addCard(root, getString(R.string.qu_set_sec_hotspot)) { card ->
                val ssid = sharedHotspotSsid()
                val apState = SoftApStateReader.read(requireContext())
                val apStatusText = when (apState) {
                    SoftApState.ENABLED -> getString(R.string.setup_hotspot_on)
                    SoftApState.NOT_ENABLED -> getString(R.string.setup_hotspot_off)
                    else -> getString(R.string.setup_hotspot_unknown)
                }
                card.addView(TextView(requireContext()).apply {
                    text = apStatusText
                    textSize = 14.5f
                    setTextColor(if (apState == SoftApState.ENABLED) OK_GREEN else WARNING)
                    setPadding(0, 0, 0, dp(10))
                })
                addActionRow(
                    card,
                    title = getString(R.string.qu_set_edit_hotspot),
                    subtitle = getString(R.string.cp_hotspot_desc),
                    valueText = if (ssid.isNotBlank()) getString(R.string.qu_set_hotspot_configured, ssid) else getString(R.string.qu_set_hotspot_not_set),
                ) {
                    showHotspotDialog(sharedHotspotSsid(), sharedHotspotPassword()) { newSsid, newPass ->
                        saveSharedHotspot(newSsid, newPass)
                        flashSaved()
                        renderActiveTab(preserveScroll = true)
                    }
                }
                addDivider(card)
                addSwitchRow(
                    card,
                    title = getString(R.string.setup_turn_hotspot_on_automatically),
                    subtitle = getString(R.string.setup_auto_hotspot_hint),
                    checked = settings.autoEnableHotspot,
                ) { checked ->
                    settings.autoEnableHotspot = checked
                    flashSaved()
                    if (checked && !AppPermissions.isWriteSettingsGranted(requireContext())) {
                        openSystemIntent(Intent(SystemSettings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${requireContext().packageName}")))
                    }
                }
                addDivider(card)
                addActionRow(
                    card,
                    title = getString(R.string.qu_set_open_hotspot_sys),
                    subtitle = null,
                    valueText = null,
                ) {
                    openSystemIntent(Intent("com.android.settings.WIFI_TETHER_SETTINGS"))
                }
            }
        }

        addCard(root, getString(R.string.qu_set_sec_bt_phones)) { card ->
            val bonded = loadBondedBtDevices()
            val savedCpAddr = LeapCarPlayPreferences.phoneAddress(requireContext())
            if (bonded.isEmpty()) {
                card.addView(TextView(requireContext()).apply {
                    text = getString(R.string.qu_set_no_bt_phones)
                    textSize = 15f
                    setTextColor(TEXT_DIM)
                    setPadding(0, dp(4), 0, dp(12))
                })
            } else {
                bonded.forEachIndexed { idx, dev ->
                    val name = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: dev.address
                    val isCpSelected = savedCpAddr == dev.address
                    val row = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(10), 0, dp(10))
                    }
                    val infoCol = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(10)
                        }
                    }
                    infoCol.addView(TextView(requireContext()).apply {
                        text = name
                        textSize = 16.5f
                        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        setTextColor(TEXT_MAIN)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    val isAutoStart = dev.address in settings.autoStartBluetoothDeviceMacs
                    infoCol.addView(TextView(requireContext()).apply {
                        text = if (isAutoStart) "★ ${getString(R.string.qu_plus_set_conn_auto_on)} · ${dev.address}" else dev.address
                        textSize = 12.5f
                        typeface = Typeface.MONOSPACE
                        setTextColor(if (isAutoStart) ACCENT else TEXT_FAINT)
                    })
                    // Tapping the phone turns «★ Auto-start» on or off (it used to be only in the panel's settings).
                    infoCol.isClickable = true
                    infoCol.setOnClickListener {
                        val next = settings.autoStartBluetoothDeviceMacs.toMutableSet()
                        if (isAutoStart) next.remove(dev.address) else next.add(dev.address)
                        settings.autoStartBluetoothDeviceMacs = next
                        com.andrerinas.openheadunit.utils.Settings.syncAutoStartBtMacsToDeviceStorage(requireContext(), next)
                        flashSaved()
                        renderActiveTab(preserveScroll = true)
                    }
                    row.addView(infoCol)

                    // 1-tap BT WPP Wake for Android Auto (explicitly passes EXTRA_MAC!)
                    row.addView(
                        compactBadgeButton(getString(R.string.qu_set_wake_btn), highlighted = true) {
                            settings.autoStartBluetoothDeviceName = name
                            if (dev.address !in settings.autoStartBluetoothDeviceMacs) {
                                val next = settings.autoStartBluetoothDeviceMacs + dev.address
                                settings.autoStartBluetoothDeviceMacs = next
                                com.andrerinas.openheadunit.utils.Settings.syncAutoStartBtMacsToDeviceStorage(requireContext(), next)
                            }
                            ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                                action = AapService.ACTION_NATIVE_AA_POKE
                                putExtra(AapService.EXTRA_MAC, dev.address)
                            })
                            Toast.makeText(requireContext(), getString(R.string.core_live_bt_waking, name), Toast.LENGTH_SHORT).show()
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)).apply { marginEnd = dp(8) },
                    )
                    row.addView(
                        compactBadgeButton(
                            if (isCpSelected) "✓ ${getString(R.string.qu_set_select_cp_btn)}" else getString(R.string.qu_set_select_cp_btn),
                            highlighted = isCpSelected,
                        ) {
                            LeapCarPlayPreferences.savePhone(requireContext(), dev.address, name)
                            flashSaved()
                            renderActiveTab(preserveScroll = true)
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)),
                    )
                    card.addView(row)
                    if (idx < bonded.lastIndex) addDivider(card)
                }
            }

            val btnRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(
                pillActionButton(getString(R.string.qu_set_open_bt), primary = false) {
                    openSystemIntent(Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))
                },
                LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(10) },
            )
            btnRow.addView(
                pillActionButton(getString(R.string.qu_set_open_perms), primary = false) {
                    findNavController().navigate(R.id.permissionsFragment)
                },
                LinearLayout.LayoutParams(0, dp(50), 1f),
            )
            card.addView(btnRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(12)
            })
        }

        addCard(root, getString(R.string.qu_set_sec_usb_auto)) { card ->
            addSwitchRow(
                card,
                title = getString(R.string.qu_set_usb_listen_title),
                subtitle = getString(R.string.qu_set_usb_listen_desc),
                checked = settings.usbModeEnabled,
            ) { checked ->
                settings.usbModeEnabled = checked
                settings.listenForUsbDevices = checked
                Settings.setUsbAttachedActivityEnabled(requireContext(), checked)
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_set_aa_auto_last_title),
                subtitle = getString(R.string.qu_set_aa_auto_last_desc),
                checked = settings.autoConnectLastSession,
            ) { checked ->
                settings.autoConnectLastSession = checked
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_set_aa_auto_wifi_title),
                subtitle = getString(R.string.qu_set_aa_auto_wifi_desc),
                checked = settings.autoConnectWireless,
            ) { checked ->
                settings.autoConnectWireless = checked
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qu_set_cp_auto_title),
                subtitle = getString(R.string.qu_set_cp_auto_desc),
                checked = LeapCarPlayPreferences.autoConnect(requireContext()),
            ) { checked ->
                LeapCarPlayPreferences.saveAutoConnect(requireContext(), checked)
                flashSaved()
            }
        }
    }

    // -------------------------------------------------------------------------
    // TAB 2: DISPLAY & VIDEO (UNIFIED AA + CARPLAY + CLUSTER)
    // -------------------------------------------------------------------------
    private fun buildDisplayTab(root: LinearLayout) {
        addCard(root, getString(R.string.qu_set_sec_aa_video)) { card ->
            val allRes = Settings.Resolution.allResolutions
            val curRes = Settings.Resolution.fromId(settings.resolutionId) ?: Settings.Resolution.AUTO
            addActionRow(
                card,
                title = getString(R.string.resolution),
                subtitle = null,
                valueText = curRes.resName,
            ) {
                val names = allRes.map { it.resName }.toTypedArray()
                val idx = allRes.indexOf(curRes).coerceAtLeast(0)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.resolution)
                    .setSingleChoiceItems(names, idx) { dlg, which ->
                        settings.resolutionId = allRes[which].id
                        flashSaved(reconnectNeeded = true)
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            addDivider(card)

            val dpiVal = settings.dpiPixelDensity
            addActionRow(
                card,
                title = getString(R.string.qu_set_dpi_btn),
                subtitle = null,
                valueText = if (dpiVal == 0) "Auto" else "$dpiVal dpi",
            ) {
                findNavController().navigate(R.id.dpiSettingsFragment)
            }

            addDivider(card)

            addSegmentedRow(
                card,
                title = getString(R.string.fps_limit),
                subtitle = null,
                options = listOf("30 fps", "60 fps"),
                selectedIndex = if (settings.fpsLimit == 30) 0 else 1,
            ) { idx ->
                settings.fpsLimit = if (idx == 0) 30 else 60
                flashSaved(reconnectNeeded = true)
            }

            addDivider(card)

            val codecs = listOf("Auto", "H.264", "H.265")
            addSegmentedRow(
                card,
                title = getString(R.string.video_codec),
                subtitle = null,
                options = codecs,
                selectedIndex = codecs.indexOf(settings.videoCodec).coerceAtLeast(0),
            ) { idx ->
                settings.videoCodec = codecs[idx]
                flashSaved(reconnectNeeded = true)
            }

            addDivider(card)

            val viewModes = listOf(Settings.ViewMode.SURFACE, Settings.ViewMode.TEXTURE, Settings.ViewMode.GLES)
            addSegmentedRow(
                card,
                title = getString(R.string.view_mode),
                subtitle = null,
                options = listOf("Surface", "Texture", "OpenGL"),
                selectedIndex = viewModes.indexOf(settings.viewMode).coerceAtLeast(1),
            ) { idx ->
                settings.viewMode = viewModes[idx]
                LocalBroadcastManager.getInstance(requireContext()).sendBroadcast(
                    Intent(QuickSettingsFragment.ACTION_SETTINGS_CHANGED)
                        .putExtra(QuickSettingsFragment.EXTRA_NEEDS_VIEW_RECREATE, true)
                )
                flashSaved()
            }

            addDivider(card)

            addSwitchRow(
                card,
                title = getString(R.string.pref_stretch_screen_title),
                subtitle = getString(R.string.pref_stretch_screen_summary),
                checked = settings.stretchToFill,
            ) { checked ->
                settings.stretchToFill = checked
                flashSaved()
            }

            addDivider(card)

            addActionRow(
                card,
                title = getString(R.string.qu_set_insets_btn),
                subtitle = null,
                valueText = getString(
                    R.string.qu_set_insets_summary,
                    settings.insetTop, settings.insetBottom, settings.insetLeft, settings.insetRight,
                ),
            ) {
                showCustomInsetsDialog()
            }
        }

        addCard(root, getString(R.string.qu_set_sec_cp_video)) { card ->
            val cpSizes = CarPlaySize.entries
            val curSize = CarPlaySize.fromWidthMillimeters(AirPlayPersistence.loadWidthPhysicalMm(requireContext()))
            addSegmentedRow(
                card,
                title = getString(R.string.cp_opt_size),
                subtitle = getString(R.string.cp_opt_size_desc),
                options = listOf(
                    getString(R.string.cp_size_small),
                    getString(R.string.cp_size_medium),
                    getString(R.string.cp_size_large),
                ),
                selectedIndex = when (curSize) {
                    CarPlaySize.SMALL -> 0
                    CarPlaySize.MEDIUM -> 1
                    CarPlaySize.LARGE -> 2
                },
            ) { idx ->
                val chosen = when (idx) {
                    0 -> CarPlaySize.SMALL
                    1 -> CarPlaySize.MEDIUM
                    else -> CarPlaySize.LARGE
                }
                AirPlayPersistence.saveWidthPhysicalMm(requireContext(), chosen.widthMillimeters)
                flashSaved(reconnectNeeded = true)
            }

            addDivider(card)

            val scales = listOf(10, 8, 6)
            addSegmentedRow(
                card,
                title = getString(R.string.cp_opt_resolution),
                subtitle = null,
                options = listOf("100%", "80%", "60%"),
                selectedIndex = scales.indexOf(AirPlayPersistence.loadDisplayScaleTenths(requireContext())).coerceAtLeast(0),
            ) { idx ->
                AirPlayPersistence.saveDisplayScaleTenths(requireContext(), scales[idx])
                flashSaved(reconnectNeeded = true)
            }

            addDivider(card)

            addSegmentedRow(
                card,
                title = getString(R.string.cp_opt_fps),
                subtitle = null,
                options = listOf("30 fps", "60 fps"),
                selectedIndex = if (AirPlayPersistence.loadFps(requireContext()) == 60) 1 else 0,
            ) { idx ->
                AirPlayPersistence.saveFps(requireContext(), if (idx == 1) 60 else 30)
                flashSaved(reconnectNeeded = true)
            }

            addDivider(card)

            addSwitchRow(
                card,
                title = getString(R.string.cp_opt_hevc),
                subtitle = getString(R.string.cp_opt_hevc_desc),
                checked = AirPlayPersistence.loadHevcEnabled(requireContext()),
            ) { checked ->
                AirPlayPersistence.saveHevcEnabled(requireContext(), checked)
                flashSaved(reconnectNeeded = true)
            }
        }

        addCard(root, getString(R.string.qu_set_sec_cluster)) { card ->
            addSwitchRow(
                card,
                title = getString(R.string.qu_set_cluster_title),
                subtitle = getString(R.string.qu_set_cluster_desc),
                checked = settings.clusterMapEnabled,
            ) { checked ->
                settings.clusterMapEnabled = checked
                if (!checked) {
                    ClusterMapController.stop(context = requireContext(), reason = "settings-switch")
                } else {
                    App.provide(requireContext()).commManager.resumeClusterMap(requireContext())
                }
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }
            if (settings.clusterMapEnabled) {
                addDivider(card)
                addSwitchRow(
                    card,
                    title = getString(R.string.qu_cluster_short_on),
                    subtitle = getString(R.string.qu_cluster_hint_on),
                    checked = settings.clusterTurnCardOverlay,
                ) { checked ->
                    settings.clusterTurnCardOverlay = checked
                    flashSaved()
                }
                // #161: move the map on the cluster until it looks centred, and fade its edges.
                addDivider(card)
                addActionRow(
                    card,
                    title = getString(R.string.qu_cluster_pos_title),
                    subtitle = getString(R.string.qu_cluster_pos_hint),
                    valueText = clusterPosText(),
                ) { showClusterPositionDialog() }
                addDivider(card)
                addSwitchRow(
                    card,
                    title = getString(R.string.qu_cluster_soft_title),
                    subtitle = getString(R.string.qu_cluster_soft_hint),
                    checked = settings.clusterSoftEdges,
                ) { checked ->
                    settings.clusterSoftEdges = checked
                    ClusterMapController.refreshLayout()
                    flashSaved()
                }
            }
        }
    }

    private fun clusterPosText(): String {
        val x = settings.clusterMarkerX
        val y = settings.clusterMarkerY
        return if (x == 0 && y == 0) getString(R.string.qu_cluster_pos_centre) else "↔ ${if (x > 0) "+" else ""}$x · ↕ ${if (y > 0) "+" else ""}$y"
    }

    /** Arrows that move the cluster map live (CarPlay) or for the next connection (Android Auto). */
    private fun showClusterPositionDialog() {
        val ctx = requireContext()
        val value = TextView(ctx).apply {
            gravity = Gravity.CENTER
            textSize = 18f
            setTextColor(0xFFEAF2F7.toInt())
            setPadding(0, 0, 0, 16)
        }
        fun refresh() {
            value.text = clusterPosText()
            ClusterMapController.refreshLayout()
        }
        fun move(dx: Int, dy: Int) {
            settings.clusterMarkerX = (settings.clusterMarkerX + dx).coerceIn(-CLUSTER_POS_MAX, CLUSTER_POS_MAX)
            settings.clusterMarkerY = (settings.clusterMarkerY + dy).coerceIn(-CLUSTER_POS_MAX, CLUSTER_POS_MAX)
            refresh()
        }
        fun btn(label: String, onClick: () -> Unit) = com.google.android.material.button.MaterialButton(ctx).apply {
            text = label
            textSize = 20f
            setOnClickListener { onClick() }
        }
        val grid = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 16, 32, 0)
        }
        grid.addView(value)
        grid.addView(btn("▲") { move(0, -1) }, LinearLayout.LayoutParams(-2, -2))
        grid.addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            addView(btn("◀") { move(-1, 0) })
            addView(btn(getString(R.string.qu_cluster_pos_centre)) {
                settings.clusterMarkerX = 0
                settings.clusterMarkerY = 0
                refresh()
            }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = 16; rightMargin = 16 })
            addView(btn("▶") { move(1, 0) })
        })
        grid.addView(btn("▼") { move(0, 1) }, LinearLayout.LayoutParams(-2, -2))
        refresh()
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(getString(R.string.qu_cluster_pos_title))
            .setMessage(getString(R.string.qu_cluster_pos_hint))
            .setView(grid)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }
            .setOnDismissListener { renderActiveTab(preserveScroll = true) }
            .show()
    }

    // -------------------------------------------------------------------------
    // TAB 3: AUDIO & CONTROLS
    // -------------------------------------------------------------------------
    private fun buildAudioTab(root: LinearLayout) {
        // Lab builds only until it is proven in the car (SoundFx.available).
        if (com.headqlink.unit.sound.SoundFx.available) addSoundFxCard(root)
        addCard(root, getString(R.string.qu_set_sec_audio_aa)) { card ->
            addSwitchRow(
                card,
                title = getString(R.string.da_bluetooth_music),
                subtitle = getString(R.string.da_bluetooth_music_hint),
                checked = settings.musicViaBluetooth,
            ) { checked ->
                settings.musicViaBluetooth = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            // Only Android Auto audio uses these offsets (AapAudio); they used to sit in the CarPlay
            // card, where AA users never found them (LPMFF: «Spotify much quieter than the radio»).
            // Percent = 100 + offset (the dials store 5 % steps; the old /2*2 dropped odd values).
            val mPct = com.andrerinas.openheadunit.aap.AaVolumeGain.pct(settings.mediaVolumeOffset)
            val aPct = com.andrerinas.openheadunit.aap.AaVolumeGain.pct(settings.assistantVolumeOffset)
            val nPct = com.andrerinas.openheadunit.aap.AaVolumeGain.pct(settings.navigationVolumeOffset)
            addActionRow(
                card,
                title = getString(R.string.qu_set_offsets_btn),
                subtitle = null,
                valueText = getString(R.string.qu_set_offsets_summary, mPct, aPct, nPct),
            ) {
                showAudioOffsetsDialog()
            }
            addDivider(card)
            // #143: the driver picks how much music is held in reserve on wireless AA.
            val cushionSteps = com.andrerinas.openheadunit.aap.AapAudio.WIRELESS_CUSHION_STEPS_MS
            addSegmentedRow(
                card,
                title = getString(R.string.qu_set_wifi_cushion),
                subtitle = getString(R.string.qu_set_wifi_cushion_hint),
                options = cushionSteps.map { ms ->
                    when {
                        ms < 0 -> getString(R.string.qu_set_wifi_cushion_auto)
                        ms == 0 -> "0"
                        else -> java.text.DecimalFormat("0.#").format(ms / 1000.0) + " s"
                    }
                },
                selectedIndex = cushionSteps.indexOf(settings.wirelessMediaCushionMs).coerceAtLeast(0),
            ) { idx ->
                settings.wirelessMediaCushionMs = cushionSteps[idx]
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.enable_audio_sink),
                subtitle = null,
                checked = settings.enableAudioSink,
            ) { checked ->
                settings.enableAudioSink = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            val focusModes = listOf(
                PlaybackFocusPolicy.Mode.AUTO,
                PlaybackFocusPolicy.Mode.ALWAYS,
                PlaybackFocusPolicy.Mode.NEVER,
            )
            addSegmentedRow(
                card,
                title = getString(R.string.playback_focus_mode),
                subtitle = null,
                options = listOf("Auto", getString(R.string.playback_focus_mode_always), getString(R.string.playback_focus_mode_never)),
                selectedIndex = focusModes.indexOf(settings.playbackFocusMode).coerceAtLeast(0),
            ) { idx ->
                settings.playbackFocusMode = focusModes[idx]
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.static_audio_focus),
                subtitle = null,
                checked = settings.staticAudioFocus,
            ) { checked ->
                settings.staticAudioFocus = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.separate_audio_streams),
                subtitle = null,
                checked = settings.separateAudioStreams,
            ) { checked ->
                settings.separateAudioStreams = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.use_aac_audio),
                subtitle = null,
                checked = settings.useAacAudio,
            ) { checked ->
                settings.useAacAudio = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.sync_media_session_aa_metadata),
                subtitle = null,
                checked = settings.syncMediaSessionWithAaMetadata,
            ) { checked ->
                settings.syncMediaSessionWithAaMetadata = checked
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.attach_hw_dsp_equalizer),
                subtitle = getString(R.string.attach_hw_dsp_equalizer_description),
                checked = settings.attachHwDspEqualizer,
            ) { checked ->
                settings.attachHwDspEqualizer = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            val latencyValues = listOf(1, 2, 4, 8)
            addSegmentedRow(
                card,
                title = getString(R.string.audio_latency_multiplier),
                subtitle = "${settings.audioLatencyMultiplier}x",
                options = listOf("1x", "2x", "4x", "8x"),
                selectedIndex = latencyValues.indexOf(settings.audioLatencyMultiplier).let { if (it >= 0) it else 3 },
            ) { idx ->
                settings.audioLatencyMultiplier = latencyValues[idx]
                flashSaved(reconnectNeeded = true)
                renderActiveTab(preserveScroll = true)
            }
            addDivider(card)
            val queueValueText = if (settings.audioQueueCapacity == 0) {
                getString(R.string.audio_queue_unbounded)
            } else {
                getString(R.string.audio_queue_chunks, settings.audioQueueCapacity)
            }
            addActionRow(
                card,
                title = getString(R.string.audio_queue_capacity),
                subtitle = null,
                valueText = queueValueText,
            ) {
                val options = arrayOf(
                    getString(R.string.audio_queue_low),
                    getString(R.string.audio_queue_balanced),
                    getString(R.string.audio_queue_high),
                    getString(R.string.audio_queue_backlog),
                )
                val values = intArrayOf(10, 20, 50, 0)
                val currentIdx = values.indexOf(settings.audioQueueCapacity).coerceAtLeast(0)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.audio_queue_capacity)
                    .setSingleChoiceItems(options, currentIdx) { dlg, which ->
                        settings.audioQueueCapacity = values[which]
                        flashSaved(reconnectNeeded = true)
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }

        addCard(root, getString(R.string.microphone_settings)) { card ->
            val recordPermGranted = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            addSwitchRow(
                card,
                title = getString(R.string.qx_mic_title),
                subtitle = getString(R.string.qx_mic_desc),
                checked = settings.experimentalCarMicEnabled && recordPermGranted,
            ) { checked ->
                if (checked) {
                    if (recordPermGranted) {
                        settings.experimentalCarMicEnabled = true
                        flashSaved(reconnectNeeded = true)
                        renderActiveTab(preserveScroll = true)
                    } else {
                        experimentalMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    settings.experimentalCarMicEnabled = false
                    flashSaved(reconnectNeeded = true)
                    renderActiveTab(preserveScroll = true)
                }
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qx_mic_carplay_title),
                subtitle = getString(R.string.qx_mic_carplay_desc),
                checked = settings.carPlayCarMicEnabled,
            ) { checked ->
                settings.carPlayCarMicEnabled = checked
                if (checked && !recordPermGranted) {
                    carPlayMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.qe_call_echo),
                subtitle = getString(R.string.qe_call_echo_desc),
                checked = settings.carPlayEchoCancellation,
            ) { checked ->
                settings.carPlayEchoCancellation = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qx_mic_test),
                subtitle = getString(R.string.qx_mic_test_desc),
                valueText = getString(R.string.qx_test),
            ) {
                val hasPerm = ContextCompat.checkSelfPermission(
                    requireContext(),
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasPerm) {
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.qx_mic_grant),
                        Toast.LENGTH_LONG,
                    ).show()
                    experimentalMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    Toast.makeText(requireContext(), getString(R.string.qx_mic_speak), Toast.LENGTH_SHORT).show()
                    viewLifecycleOwner.lifecycleScope.launch {
                        val res = withContext(Dispatchers.IO) {
                            com.andrerinas.openheadunit.decoder.MicRecorder.runSelfTest(requireContext(), 2000L)
                        }
                        if (!isAdded) return@launch
                        val msg = if (res.ok) {
                            getString(R.string.qx_mic_ok, res.peak.toString(), res.rms.toString(), res.totalBytes.toString(), res.chunks.toString())
                        } else {
                            getString(R.string.qx_mic_fail, res.error ?: getString(R.string.qx_mic_unknown_error), res.totalBytes.toString(), res.chunks.toString())
                        }
                        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                            .setTitle(getString(R.string.qx_mic_result_title))
                            .setMessage(msg)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                    }
                }
            }
            addDivider(card)
            val rates = Settings.MicSampleRates
            addActionRow(
                card,
                title = getString(R.string.mic_sample_rate),
                subtitle = null,
                valueText = "${settings.micSampleRate} Hz",
            ) {
                val labels = rates.map { "$it Hz" }.toTypedArray()
                val curIdx = rates.indexOf(settings.micSampleRate).coerceAtLeast(0)
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.mic_sample_rate)
                    .setSingleChoiceItems(labels, curIdx) { dlg, which ->
                        settings.micSampleRate = rates[which]
                        flashSaved(reconnectNeeded = true)
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            addDivider(card)
            val micSources = resources.getStringArray(R.array.mic_input_sources)
            addActionRow(
                card,
                title = getString(R.string.mic_input_source),
                subtitle = null,
                valueText = micSources.getOrElse(settings.micInputSource) { getString(R.string.not_set) },
            ) {
                val curIdx = settings.micInputSource.coerceIn(0, (micSources.size - 1).coerceAtLeast(0))
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.mic_input_source)
                    .setSingleChoiceItems(micSources, curIdx) { dlg, which ->
                        settings.micInputSource = which
                        flashSaved(reconnectNeeded = true)
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            addDivider(card)
            val aecAvailable = AcousticEchoCanceler.isAvailable()
            addSwitchRow(
                card,
                title = getString(R.string.mic_echo_canceler),
                subtitle = getString(if (aecAvailable) R.string.mic_echo_canceler_description else R.string.mic_feature_unsupported),
                checked = settings.micEchoCanceler,
                enabled = aecAvailable,
            ) { checked ->
                settings.micEchoCanceler = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            val nsAvailable = NoiseSuppressor.isAvailable()
            addSwitchRow(
                card,
                title = getString(R.string.mic_noise_suppressor),
                subtitle = getString(if (nsAvailable) R.string.mic_noise_suppressor_description else R.string.mic_feature_unsupported),
                checked = settings.micNoiseSuppressor,
                enabled = nsAvailable,
            ) { checked ->
                settings.micNoiseSuppressor = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            val agcAvailable = AutomaticGainControl.isAvailable()
            addSwitchRow(
                card,
                title = getString(R.string.mic_auto_gain_control),
                subtitle = getString(if (agcAvailable) R.string.mic_auto_gain_control_description else R.string.mic_feature_unsupported),
                checked = settings.micAutoGainControl,
                enabled = agcAvailable,
            ) { checked ->
                settings.micAutoGainControl = checked
                flashSaved(reconnectNeeded = true)
            }
        }

        addCard(root, getString(R.string.qu_set_sec_audio_cp)) { card ->
            val presets = MediaAudioBuffer.presets
            addSegmentedRow(
                card,
                title = getString(R.string.cp_opt_buffer),
                subtitle = null,
                options = listOf("500 ms", "700 ms", "1000 ms"),
                selectedIndex = presets.indexOf(AirPlayPersistence.loadMediaBufferMillis(requireContext())).coerceAtLeast(0),
            ) { idx ->
                AirPlayPersistence.saveMediaBufferMillis(requireContext(), presets[idx])
                flashSaved(reconnectNeeded = true)
            }
        }

        addCard(root, getString(R.string.qu_set_sec_controls)) { card ->
            val routingModes = listOf(
                MediaKeyRoutingPolicy.Mode.ALWAYS,
                MediaKeyRoutingPolicy.Mode.AUTO,
                MediaKeyRoutingPolicy.Mode.NEVER,
            )
            addSegmentedRow(
                card,
                title = getString(R.string.media_key_routing),
                subtitle = null,
                options = listOf(getString(R.string.playback_focus_mode_always), "Auto", getString(R.string.playback_focus_mode_never)),
                selectedIndex = routingModes.indexOf(settings.mediaKeyRouting).coerceAtLeast(0),
            ) { idx ->
                settings.mediaKeyRouting = routingModes[idx]
                flashSaved()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.enable_rotary),
                subtitle = null,
                checked = settings.enableRotary,
            ) { checked ->
                settings.enableRotary = checked
                flashSaved(reconnectNeeded = true)
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qu_set_keymap_btn),
                subtitle = getString(R.string.keymap_description),
                valueText = "${settings.keyCodes.size}",
            ) {
                findNavController().navigate(R.id.keymapFragment)
            }
        }
    }

    // -------------------------------------------------------------------------
    // TAB 4: ADVANCED & DIAGNOSTICS
    // -------------------------------------------------------------------------
    /** Tamaño de la caché ya medido (null: hay que medirlo) para «Liberar espacio». */
    private var cacheSizeText: String? = null
    private var cacheSizing = false

    private fun buildAdvancedTab(root: LinearLayout) {
        addCard(root, getString(R.string.qu_set_sec_diag_tools)) { card ->
            card.addView(TextView(requireContext()).apply {
                text = getString(R.string.qu_set_diag_desc)
                textSize = 15f
                setTextColor(TEXT_DIM)
                setPadding(0, 0, 0, dp(14))
            })
            val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(
                pillActionButton(
                    if (exportingDiag) getString(R.string.diagnostic_saving_report) else "${getString(R.string.qu_set_export_diag)} (USB)",
                    primary = true,
                ) {
                    showUsbExportDialog()
                },
                LinearLayout.LayoutParams(0, dp(52), 1.35f).apply { marginEnd = dp(10) },
            )
            row.addView(
                pillActionButton(getString(R.string.qu_files), primary = false) {
                    CarReturnPillOverlay.showIfPermitted(requireContext(), requireActivity()::class.java)
                    val result = CarFiles.open(requireActivity()) { pickerIntent ->
                        runCatching { carFilesPickerLauncher.launch(pickerIntent) }.isSuccess
                    }
                    if (result == CarFiles.OpenResult.UNAVAILABLE) {
                        CarReturnPillOverlay.dismiss()
                        Toast.makeText(requireContext(), getString(R.string.qu_files_none), Toast.LENGTH_LONG).show()
                    }
                },
                LinearLayout.LayoutParams(0, dp(52), 1f),
            )
            card.addView(row)
            addDivider(card)
            val overlayGranted = CarReturnPillOverlay.canShow(requireContext())
            addActionRow(
                card,
                title = getString(R.string.qx_pill_title),
                subtitle = getString(R.string.qx_pill_desc),
                valueText = if (overlayGranted) getString(R.string.qx_active) else getString(R.string.qx_enable),
            ) {
                if (overlayGranted) {
                    CarReturnPillOverlay.showIfPermitted(requireContext(), requireActivity()::class.java)
                }
                // LeapOS lacks the dedicated screen: try the other places the switch can live.
                val opened = CarReturnPillOverlay.permissionIntents(requireContext()).any { intent ->
                    runCatching { overlayPermLauncher.launch(intent) }.isSuccess
                }
                if (!opened) {
                    CarReturnPillOverlay.dismiss()
                    Toast.makeText(
                        requireContext(),
                        getString(R.string.qx_pill_unavailable),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }

        addCard(root, getString(R.string.qu_set_sec_backup)) { card ->
            addActionRow(
                card,
                title = getString(R.string.qu_set_backup_export),
                subtitle = null,
                valueText = ".json",
            ) {
                runCatching { exportBackupLauncher.launch(SettingsBackupManager.defaultFileName()) }
                    .onFailure { Toast.makeText(requireContext(), R.string.diagnostic_file_picker_unavailable, Toast.LENGTH_LONG).show() }
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qu_set_backup_import),
                subtitle = null,
                valueText = null,
            ) {
                runCatching { importBackupLauncher.launch(SettingsBackupManager.IMPORT_MIME_TYPES) }
                    .onFailure { Toast.makeText(requireContext(), R.string.diagnostic_file_picker_unavailable, Toast.LENGTH_LONG).show() }
            }
            addDivider(card)
            // «Liberar espacio» (#200): solo la caché; el tamaño se mide fuera del hilo principal.
            val sizeNow = cacheSizeText
            if (sizeNow == null && !cacheSizing) {
                cacheSizing = true
                val dir = requireContext().cacheDir
                Thread {
                    val text = com.headqlink.unit.storage.CacheCleaner.human(com.headqlink.unit.storage.CacheCleaner.sizeBytes(dir))
                    activity?.runOnUiThread {
                        cacheSizing = false
                        cacheSizeText = text
                        if (isAdded) renderActiveTab(preserveScroll = true)
                    }
                }.start()
            }
            addActionRow(
                card,
                title = getString(R.string.qu_set_free_space),
                subtitle = getString(R.string.qu_set_free_space_desc),
                valueText = sizeNow ?: "…",
            ) {
                val dir = requireContext().cacheDir
                val app = requireContext().applicationContext
                Thread {
                    val freed = com.headqlink.unit.storage.CacheCleaner.clear(dir)
                    com.andrerinas.openheadunit.utils.AppLog.i("Liberar espacio: ${com.headqlink.unit.storage.CacheCleaner.human(freed)} de caché")
                    activity?.runOnUiThread {
                        Toast.makeText(
                            app,
                            app.getString(R.string.qu_set_free_space_done, com.headqlink.unit.storage.CacheCleaner.human(freed)),
                            Toast.LENGTH_LONG,
                        ).show()
                        cacheSizeText = null
                        if (isAdded) renderActiveTab(preserveScroll = true)
                    }
                }.start()
            }
            addDivider(card)
            card.addView(
                dangerActionButton(getString(R.string.qu_set_reset_all)) {
                    MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                        .setTitle(R.string.qu_set_reset_all)
                        .setMessage(R.string.qu_set_reset_confirm_msg)
                        .setPositiveButton(R.string.reset_settings) { _, _ ->
                            SettingsBackupManager.resetFromContext(requireContext())
                            flashSaved()
                            restartScreen()
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(12) },
            )
        }

        addCard(root, getString(R.string.qu_set_sec_expert)) { card ->
            addActionRow(
                card,
                title = getString(if (expertExpanded) R.string.qu_set_hide_expert else R.string.qu_set_show_expert),
                subtitle = null,
                valueText = null,
            ) {
                expertExpanded = !expertExpanded
                renderActiveTab(preserveScroll = true)
            }

            if (expertExpanded) {
                addDivider(card)
                addSwitchRow(card, getString(R.string.gps_for_navigation), null, settings.useGpsForNavigation) {
                    settings.useGpsForNavigation = it; flashSaved()
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.show_navigation_notifications), null, settings.showNavigationNotifications) {
                    settings.showNavigationNotifications = it; flashSaved()
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.kill_on_disconnect), null, settings.killOnDisconnect) {
                    settings.killOnDisconnect = it; flashSaved()
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.show_fps_counter), null, settings.showFpsCounter) {
                    settings.showFpsCounter = it; flashSaved()
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.force_software_decoding), null, settings.forceSoftwareDecoding) {
                    settings.forceSoftwareDecoding = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.debug_video_low_latency), null, settings.debugVideoLowLatency) {
                    settings.debugVideoLowLatency = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addSwitchRow(card, getString(R.string.use_libusb), null, settings.useLibusb) {
                    settings.useLibusb = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addSwitchRow(
                    card,
                    getString(R.string.qu_set_p2p_24_title),
                    getString(R.string.qu_set_p2p_24_desc),
                    settings.debugForceP2pBand24,
                ) {
                    settings.debugForceP2pBand24 = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addSwitchRow(
                    card,
                    getString(R.string.qu_set_p2p_legacy_title),
                    getString(R.string.qu_set_p2p_legacy_desc),
                    settings.p2pLegacyFiveGhz,
                ) {
                    settings.p2pLegacyFiveGhz = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addSwitchRow(
                    card,
                    getString(R.string.qu_set_modern_wpp_title),
                    getString(R.string.qu_set_modern_wpp_desc),
                    settings.nativeWifiVersionExchange,
                ) {
                    settings.nativeWifiVersionExchange = it; flashSaved(reconnectNeeded = true)
                }
                addDivider(card)
                addActionRow(card, getString(R.string.qu_set_sim_iphone), null, "Demo") {
                    startActivity(
                        Intent(requireContext(), CarPlayHostActivity::class.java)
                            .putExtra(CarPlayLoopbackSimulator.EXTRA_SIMULATE_IPHONE, true)
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // TAB 5: ABOUT & SUPPORT (PAYPAL FIRST + KO-FI + QONECTA HUB QR)
    // -------------------------------------------------------------------------
    private fun buildAboutTab(root: LinearLayout) {
        addCard(root, getString(R.string.core_app_name)) { card ->
            val top = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(12))
            }
            top.addView(ImageView(requireContext()).apply {
                setImageResource(R.drawable.hql_logo)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(16) })

            val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(requireContext()).apply {
                text = "${getString(R.string.core_app_name)}  ·  v${BuildConfig.VERSION_NAME}"
                textSize = 20f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(TEXT_MAIN)
            })
            col.addView(TextView(requireContext()).apply {
                text = getString(R.string.core_home_subtitle)
                textSize = 14.5f
                setTextColor(ACCENT)
                setPadding(0, dp(3), 0, 0)
            })
            top.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(top)

            addDivider(card)
            addActionRow(
                card,
                title = "⚠️ ${com.andrerinas.openheadunit.utils.LegalDisclaimer.title(requireContext())}",
                subtitle = com.andrerinas.openheadunit.utils.LegalDisclaimer.shortSummary(requireContext()),
                valueText = getString(R.string.qup_read),
            ) {
                com.andrerinas.openheadunit.utils.LegalDisclaimer.showDialog(requireContext(), requireAcceptance = false)
            }
            addDivider(card)
            addActionRow(card, getString(R.string.qu_set_open_about), null, "AGPL-3.0") {
                findNavController().navigate(R.id.aboutFragment)
            }
        }

        addCard(root, getString(R.string.qup_card)) { card -> buildUpdatesCard(card) }

        addCard(root, getString(R.string.qu_set_sec_support)) { card ->
            card.addView(TextView(requireContext()).apply {
                text = getString(R.string.core_donate_dialog_intro)
                textSize = 15f
                setTextColor(TEXT_DIM)
                setLineSpacing(0f, 1.2f)
                setPadding(0, 0, 0, dp(16))
            })

            val qrRow = LinearLayout(requireContext()).apply {
                orientation = if (resources.configuration.screenWidthDp >= 720) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val wide = resources.configuration.screenWidthDp >= 720
            fun qrLp(last: Boolean) = if (wide) {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (!last) marginEnd = dp(12)
                }
            } else {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (!last) bottomMargin = dp(12)
                }
            }
            // PayPal FIRST, Ko-fi SECOND, Qonecta Hub THIRD
            qrRow.addView(
                buildInlineQrCard(
                    title = getString(R.string.core_donate_paypal_card),
                    sub = "paypal.me/CharlysEV",
                    url = SupportDonationsDialog.PAYPAL_URL,
                    accentColor = ACCENT,
                ),
                qrLp(last = false),
            )
            if (SupportDonationsDialog.KOFI_ENABLED) qrRow.addView(
                buildInlineQrCard(
                    title = getString(R.string.core_donate_kofi_card),
                    sub = "ko-fi.com/charlysev",
                    url = SupportDonationsDialog.KOFI_URL,
                    accentColor = WARNING,
                ),
                qrLp(last = false),
            )
            qrRow.addView(
                buildInlineQrCard(
                    title = getString(R.string.qu_set_hub_qr_title),
                    sub = "qonecta.app",
                    url = SupportDonationsDialog.HUB_URL,
                    accentColor = OK_GREEN,
                ),
                qrLp(last = true),
            )
            card.addView(qrRow)
        }
    }

    /** Car self-update from qonecta.app: link the car to an account, check, unlink. */
    private fun buildUpdatesCard(card: LinearLayout) {
        val ctx = requireContext()
        val refresh = { if (isAdded && activeTab == TAB_ABOUT) renderActiveTab(preserveScroll = true) }
        if (!com.headqlink.unit.update.UnitUpdateClient.isLinked(ctx)) {
            addActionRow(
                card,
                title = getString(R.string.qup_link_row),
                subtitle = getString(R.string.qup_link_row_desc),
                valueText = getString(R.string.qup_link_btn),
            ) {
                com.headqlink.unit.update.UnitUpdateDialogs.showLink(
                    requireContext(),
                    onCheckNow = { if (isAdded) com.headqlink.unit.update.UnitUpdateDialogs.showUpdate(requireActivity(), refresh) },
                    onClosed = refresh,
                )
            }
            addDivider(card)
            addSendRow(card)
            return
        }
        val account = com.headqlink.unit.update.UnitUpdateClient.account(ctx).ifBlank { "qonecta.app" } +
            com.headqlink.unit.update.UnitUpdateClient.carCode(ctx).let { if (it.isBlank()) "" else " · $it" }
        val last = com.headqlink.unit.update.UnitUpdateClient.lastCheckMs(ctx)
        val lastText = if (last <= 0L) {
            getString(R.string.qup_never)
        } else {
            java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT,
                java.text.DateFormat.SHORT,
                resources.configuration.locales[0],
            ).format(Date(last))
        }
        val pending = com.headqlink.unit.update.UnitUpdateClient.pendingVersion(ctx)
        addActionRow(
            card,
            title = if (pending != null) getString(R.string.qup_badge, pending) else getString(R.string.qup_check_row),
            subtitle = getString(R.string.qup_check_row_desc, account, lastText),
            valueText = getString(R.string.qup_check_btn),
        ) {
            com.headqlink.unit.update.UnitUpdateDialogs.showUpdate(requireActivity(), refresh)
        }
        addDivider(card)
        addSendRow(card)
        addDivider(card)
        addActionRow(
            card,
            title = getString(R.string.qup_unlink_row),
            subtitle = getString(R.string.qup_unlink_row_desc),
            valueText = getString(R.string.qup_unlink_btn),
        ) {
            val appCtx = requireContext().applicationContext
            com.andrerinas.openheadunit.utils.QonectaCarDialog.show(
                requireContext(),
                title = getString(R.string.qup_unlink_row),
                message = getString(R.string.qup_unlink_confirm, account),
                positiveLabel = getString(R.string.qup_unlink_btn),
                onPositive = {
                    viewLifecycleOwner.lifecycleScope.launch {
                        withContext(Dispatchers.IO) { com.headqlink.unit.update.UnitUpdateClient.unlink(appCtx) }
                        if (isAdded) {
                            Toast.makeText(appCtx, getString(R.string.qup_unlinked_toast), Toast.LENGTH_SHORT).show()
                            refresh()
                        }
                    }
                },
                negativeLabel = getString(R.string.qup_cancel),
            )
        }
    }

    /** «Enviar a Qonecta»: a bug, an idea or the log, straight from the car. */
    private fun addSendRow(card: LinearLayout) {
        addActionRow(
            card,
            title = getString(R.string.qus_title),
            subtitle = getString(R.string.qus_row_desc),
            valueText = getString(R.string.qus_open),
        ) {
            com.headqlink.unit.update.SendDialog.show(requireActivity())
        }
        addDivider(card)
        addSwitchRow(
            card,
            title = getString(R.string.qus_msg_switch),
            subtitle = getString(R.string.qus_msg_switch_desc),
            checked = com.headqlink.unit.update.CarMessages.isEnabled(requireContext()),
        ) { next ->
            com.headqlink.unit.update.CarMessages.setEnabled(requireContext(), next)
            flashSaved()
        }
        addDivider(card)
        addSwitchRow(
            card,
            title = getString(R.string.qnv_switch),
            subtitle = getString(R.string.qnv_switch_desc),
            checked = com.headqlink.unit.update.NewVersionNotice.isEnabled(requireContext()),
        ) { next ->
            com.headqlink.unit.update.NewVersionNotice.setEnabled(requireContext(), next)
            flashSaved()
        }
    }

    private fun buildInlineQrCard(title: String, sub: String, url: String, accentColor: Int): View {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(SURFACE_HI, accentColor, radiusDp = 18, strokeDp = 1)
        }
        box.addView(TextView(ctx).apply {
            text = title
            textSize = 15.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(accentColor)
            gravity = Gravity.CENTER
            maxLines = 2
        })
        val bmp = runCatching { QrCodeGenerator.generateQrCode(url, dp(148)) }.getOrNull()
        if (bmp != null) {
            box.addView(ImageView(ctx).apply {
                setImageBitmap(bmp)
                contentDescription = title
                background = rounded(Color.WHITE, Color.WHITE, radiusDp = 12, strokeDp = 0)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }, LinearLayout.LayoutParams(dp(156), dp(156)).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            })
        }
        box.addView(TextView(ctx).apply {
            text = sub
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT_MAIN)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        return box
    }

    // -------------------------------------------------------------------------
    // DIALOGS & HELPERS
    // -------------------------------------------------------------------------
    private fun showCustomInsetsDialog() {
        val dlgView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_custom_insets, null)
        val inputTop = dlgView.findViewById<EditText>(R.id.input_top)
        val inputBottom = dlgView.findViewById<EditText>(R.id.input_bottom)
        val inputLeft = dlgView.findViewById<EditText>(R.id.input_left)
        val inputRight = dlgView.findViewById<EditText>(R.id.input_right)

        inputTop.setText(settings.insetTop.toString())
        inputBottom.setText(settings.insetBottom.toString())
        inputLeft.setText(settings.insetLeft.toString())
        inputRight.setText(settings.insetRight.toString())

        fun bindStep(btnId: Int, input: EditText, delta: Int) {
            dlgView.findViewById<View>(btnId).setOnClickListener {
                val cur = input.text.toString().toIntOrNull() ?: 0
                input.setText((cur + delta).coerceAtLeast(0).toString())
            }
        }
        bindStep(R.id.btn_top_minus, inputTop, -10)
        bindStep(R.id.btn_top_plus, inputTop, 10)
        bindStep(R.id.btn_bottom_minus, inputBottom, -10)
        bindStep(R.id.btn_bottom_plus, inputBottom, 10)
        bindStep(R.id.btn_left_minus, inputLeft, -10)
        bindStep(R.id.btn_left_plus, inputLeft, 10)
        bindStep(R.id.btn_right_minus, inputRight, -10)
        bindStep(R.id.btn_right_plus, inputRight, 10)

        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
            .setTitle(R.string.qu_set_insets_btn)
            .setView(dlgView)
            .setPositiveButton(R.string.cp_btn_save) { _, _ ->
                settings.insetTop = (inputTop.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0)
                settings.insetBottom = (inputBottom.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0)
                settings.insetLeft = (inputLeft.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0)
                settings.insetRight = (inputRight.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0)
                flashSaved(reconnectNeeded = true)
                renderActiveTab(preserveScroll = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAudioOffsetsDialog() {
        // Big dials instead of thin seek bars (car screen); same stored offsets as before.
        AudioOffsetsDialog.show(requireContext(), settings, R.string.qu_set_offsets_btn, R.string.cp_btn_save) {
            flashSaved(reconnectNeeded = true)
            renderActiveTab(preserveScroll = true)
        }
    }

    private fun activateCarHotspot() {
        val ctx = requireContext()
        settings.nativeApTransport = 1
        settings.wifiConnectionMode = 3
        settings.wifi5gEnabled = false
        settings.hotspotModeEnabled = true
        AirPlayPersistence.saveWirelessHotspotMode(ctx, WirelessHotspotMode.MANUAL)
        AirPlayPersistence.saveWirelessEnabled(ctx, true)
        ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).apply {
            action = AapService.ACTION_START_WIRELESS
        })
    }

    private fun sharedHotspotSsid(): String =
        settings.hotspotSsid.trim().ifEmpty { AirPlayPersistence.loadManualHotspotSsid(requireContext()).trim() }

    private fun sharedHotspotPassword(): String =
        settings.hotspotPassword.ifEmpty { AirPlayPersistence.loadManualHotspotPassphrase(requireContext()) }

    private fun saveSharedHotspot(ssid: String, pass: String) {
        val ctx = requireContext()
        settings.hotspotSsid = ssid
        settings.hotspotPassword = pass
        AirPlayPersistence.saveManualHotspotSsid(ctx, ssid)
        AirPlayPersistence.saveManualHotspotPassphrase(ctx, pass)
        AirPlayPersistence.saveManualHotspotSecurity(ctx, ManualHotspotValidation.securityFor(pass))
        AirPlayPersistence.saveManualHotspotBand(ctx, ManualHotspotBand.AUTO)
        AirPlayPersistence.saveManualHotspotChannel(ctx, 0)
    }

    private fun showHotspotDialog(curSsid: String, curPass: String, onSaved: (String, String) -> Unit) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(14), dp(24), dp(8))
        }
        val ssidInput = EditText(ctx).apply {
            hint = getString(R.string.setup_hotspot_name)
            setText(curSsid)
            setSingleLine()
            setTextColor(TEXT_MAIN)
            setHintTextColor(TEXT_FAINT)
        }
        val passInput = EditText(ctx).apply {
            hint = getString(R.string.setup_hotspot_password)
            setText(curPass)
            setSingleLine()
            setTextColor(TEXT_MAIN)
            setHintTextColor(TEXT_FAINT)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val showPass = CheckBox(ctx).apply {
            text = getString(R.string.setup_show_password)
            setTextColor(TEXT_DIM)
            setOnCheckedChangeListener { _, checked ->
                passInput.transformationMethod =
                    if (checked) null else android.text.method.PasswordTransformationMethod.getInstance()
                passInput.setSelection(passInput.text.length)
            }
        }
        box.addView(ssidInput)
        box.addView(passInput)
        box.addView(showPass)

        val dlg = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(R.string.setup_car_hotspot_details)
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton(R.string.cp_btn_save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ssid = ssidInput.text.toString().trim()
                val pass = passInput.text.toString()
                val err = ManualHotspotValidation.validate(ssid, pass)
                if (err != null) {
                    Toast.makeText(ctx, err, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                dlg.dismiss()
                onSaved(ssid, pass)
            }
        }
        dlg.show()
    }

    private fun diagFileName() = "QonectaUnit-extended-report-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt"

    private fun savedUsbTreeUriOrNull(): Uri? {
        val raw = settings.usbDiagTreeUri
        if (raw.isBlank()) return null
        val parsed = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        return parsed.takeIf { CarFiles.hasPersistedWriteAccess(requireContext(), it) }
    }

    private fun showUsbExportDialog() {
        val ctx = requireContext()
        val savedTree = savedUsbTreeUriOrNull()
        if (savedTree != null) {
            val folderLabel = CarFiles.friendlyTreeLabel(savedTree.toString())
            MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(getString(R.string.qx_usb_export_title))
                .setMessage(getString(R.string.qx_usb_saved_folder_msg, folderLabel))
                .setPositiveButton(getString(R.string.qx_usb_save)) { _, _ -> exportUnifiedDiagnosticsToTree(savedTree) }
                .setNeutralButton(getString(R.string.qx_usb_change)) { _, _ -> launchUsbTreePicker() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        } else {
            MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(getString(R.string.qx_usb_export_title))
                .setMessage(getString(R.string.qx_usb_choose_msg))
                .setPositiveButton(getString(R.string.qx_usb_choose)) { _, _ -> launchUsbTreePicker() }
                .setNeutralButton(getString(R.string.qx_usb_one_file)) { _, _ -> launchDiagnosticPicker() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun launchUsbTreePicker() {
        val ctx = requireContext()
        val intent = CarFiles.openUsbTreeIntent(ctx)
        CarReturnPillOverlay.showIfPermitted(ctx, requireActivity()::class.java)
        runCatching { openUsbTreeLauncher.launch(intent) }.onFailure {
            CarReturnPillOverlay.dismiss()
            launchDiagnosticPicker()
        }
    }

    private fun launchDiagnosticPicker() {
        val ctx = requireContext()
        val intent = CarFiles.createDocumentIntent(ctx, diagFileName(), "text/plain")
        CarReturnPillOverlay.showIfPermitted(ctx, requireActivity()::class.java)
        runCatching { createDiagDocLauncher.launch(intent) }.onFailure {
            CarReturnPillOverlay.dismiss()
            Toast.makeText(ctx, R.string.diagnostic_file_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun exportUnifiedDiagnostics(destination: Uri) =
        writeUnifiedDiagnostics(fromTree = false) { destination }

    private fun exportUnifiedDiagnosticsToTree(treeUri: Uri) =
        writeUnifiedDiagnostics(fromTree = true) { appCtx ->
            CarFiles.createFileInTree(appCtx, treeUri, diagFileName(), "text/plain")
                ?: error("USB folder unavailable")
        }

    private fun writeUnifiedDiagnostics(fromTree: Boolean, resolveTargetUri: (Context) -> Uri) {
        if (exportingDiag) return
        exportingDiag = true
        renderActiveTab(preserveScroll = true)
        val appCtx = requireContext().applicationContext
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val report = DiagnosticReport.buildFull(appCtx)
                    val target = resolveTargetUri(appCtx)
                    DiagnosticExportStore.write(appCtx.contentResolver, target, report)
                    target
                }
            }
            exportingDiag = false
            if (!isAdded) return@launch
            renderActiveTab(preserveScroll = true)
            result.onSuccess { uri ->
                val msg = if (fromTree) {
                    getString(R.string.qx_usb_saved_in, CarFiles.friendlyTreeLabel(settings.usbDiagTreeUri))
                } else {
                    getString(R.string.diagnostic_saved_to_your_selected_location)
                }
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.diagnostic_report_saved)
                    .setMessage(msg)
                    .setPositiveButton(R.string.share) { _, _ ->
                        runCatching {
                            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                clipData = ClipData.newRawUri("Diagnostic report", uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }, getString(R.string.diagnostic_share_diagnostic_report)))
                        }.onFailure { Toast.makeText(requireContext(), R.string.diagnostic_share_manually, Toast.LENGTH_LONG).show() }
                    }
                    .setNegativeButton(R.string.diagnostic_done, null)
                    .show()
            }.onFailure {
                val dlg = MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.diagnostic_could_not_save_the_report)
                    .setMessage(
                        if (fromTree) getString(R.string.qx_usb_write_failed)
                        else getString(R.string.diagnostic_save_failure_hint),
                    )
                    .setNegativeButton(R.string.close, null)
                if (fromTree) {
                    dlg.setPositiveButton(getString(R.string.qx_usb_choose)) { _, _ -> launchUsbTreePicker() }
                    dlg.setNeutralButton(getString(R.string.qx_usb_one_file)) { _, _ -> launchDiagnosticPicker() }
                }
                dlg.show()
            }
        }
    }

    private fun exportBackupToUri(uri: Uri) {
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { SettingsBackupManager.exportToUri(requireContext(), uri) }
            }
            if (!isAdded) return@launch
            Toast.makeText(
                requireContext(),
                if (res.isSuccess) R.string.settings_saved else R.string.diagnostic_could_not_save_the_report,
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun importBackupFromUri(uri: Uri) {
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { SettingsBackupManager.importFromUri(requireContext(), uri) }
            }
            if (!isAdded) return@launch
            if (res.isSuccess) {
                flashSaved()
                restartScreen()
            } else {
                Toast.makeText(requireContext(), R.string.diagnostic_could_not_save_the_report, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadBondedBtDevices(): List<android.bluetooth.BluetoothDevice> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return emptyList()
        return runCatching {
            val adapter = BluetoothHelper.getBluetoothAdapter(requireContext())
            if (adapter != null && adapter.isEnabled) {
                adapter.bondedDevices.orEmpty().sortedBy { it.name ?: it.address }
            } else emptyList()
        }.getOrDefault(emptyList())
    }

    private fun openSystemIntent(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(SystemSettings.ACTION_SETTINGS)) }
        }
    }

    // -------------------------------------------------------------------------
    // PURE QONECTA COCKPIT UI PRIMITIVES (ZERO BLUE / ZERO FLAT ANDROID ROWS)
    // -------------------------------------------------------------------------
    /**
     * «Mejoras de sonido» (SoundFx): first card of Audio so people find it. Changes are heard at once,
     * no reconnect. Only music: navigation prompts and calls stay as they are.
     */
    private fun addSoundFxCard(root: LinearLayout) {
        val fx = com.headqlink.unit.sound.SoundFx
        addCard(root, getString(R.string.qs_fx_section)) { card ->
            addSwitchRow(
                card,
                title = getString(R.string.qs_fx_enable),
                subtitle = getString(R.string.qs_fx_enable_desc),
                checked = fx.enabled,
            ) { checked ->
                fx.enabled = checked
                flashSaved()
                renderActiveTab(preserveScroll = true)
            }
            if (!fx.enabled) return@addCard
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qs_fx_preset),
                subtitle = getString(R.string.qs_fx_preset_desc),
                valueText = soundFxPresetName(fx.preset),
            ) { showSoundFxPresetDialog() }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.qs_fx_custom),
                subtitle = getString(R.string.qs_fx_custom_desc),
                valueText = null,
            ) { showSoundFxCustomDialog() }
        }
    }

    private fun soundFxPresetName(p: com.headqlink.unit.sound.SoundFxTuning.Preset): String = getString(
        when (p) {
            com.headqlink.unit.sound.SoundFxTuning.Preset.ROAD -> R.string.qs_fx_p_road
            com.headqlink.unit.sound.SoundFxTuning.Preset.BASS -> R.string.qs_fx_p_bass
            com.headqlink.unit.sound.SoundFxTuning.Preset.VOICE -> R.string.qs_fx_p_voice
            com.headqlink.unit.sound.SoundFxTuning.Preset.CONCERT -> R.string.qs_fx_p_concert
            com.headqlink.unit.sound.SoundFxTuning.Preset.ROCK -> R.string.qs_fx_p_rock
            com.headqlink.unit.sound.SoundFxTuning.Preset.NATURAL -> R.string.qs_fx_p_natural
            com.headqlink.unit.sound.SoundFxTuning.Preset.CUSTOM -> R.string.qs_fx_p_custom
        },
    )

    private fun showSoundFxPresetDialog() {
        val fx = com.headqlink.unit.sound.SoundFx
        val all = com.headqlink.unit.sound.SoundFxTuning.Preset.values()
        val names = all.map(::soundFxPresetName).toTypedArray()
        MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
            .setTitle(R.string.qs_fx_preset)
            .setSingleChoiceItems(names, all.indexOf(fx.preset)) { d, which ->
                fx.preset = all[which]
                flashSaved()
                d.dismiss()
                renderActiveTab(preserveScroll = true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Five bands (±12 dB) plus bass, stereo width and extra volume; moves the preset to «Custom». */
    private fun showSoundFxCustomDialog() {
        val fx = com.headqlink.unit.sound.SoundFx
        val T = com.headqlink.unit.sound.SoundFxTuning
        val ctx = requireContext()
        val start = fx.currentTune()
        val curve = start.curveMb.copyOf()
        var bass = start.bass
        var wide = start.wide
        var loud = start.loudMb
        fun store() {
            fx.custom = com.headqlink.unit.sound.SoundFxTuning.Tune(curve.copyOf(), bass, wide, loud)
            if (fx.preset != com.headqlink.unit.sound.SoundFxTuning.Preset.CUSTOM) fx.preset = com.headqlink.unit.sound.SoundFxTuning.Preset.CUSTOM
        }
        val dp = resources.displayMetrics.density
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
        }
        fun slider(label: String, max: Int, value: Int, show: (Int) -> String, onChange: (Int) -> Unit) {
            val title = TextView(ctx).apply {
                setTextColor(0xFFDDE3EA.toInt())
                textSize = 15f
                setPadding(0, (10 * dp).toInt(), 0, 0)
            }
            fun paint(v: Int) { title.text = "$label · ${show(v)}" }
            paint(value)
            val bar = android.widget.SeekBar(ctx).apply {
                this.max = max
                progress = value
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                        paint(p)
                        if (fromUser) { onChange(p); store() }
                    }
                    override fun onStartTrackingTouch(sb: android.widget.SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: android.widget.SeekBar?) = Unit
                })
            }
            box.addView(title)
            box.addView(bar)
        }
        fun db(mb: Int) = String.format(java.util.Locale.ROOT, "%+.1f dB", mb / 100f)
        fun hz(h: Int) = if (h >= 1000) "${h / 1000} kHz" else "$h Hz"
        val off = -T.BAND_MIN_MB
        T.CURVE_HZ.forEachIndexed { i, h ->
            slider(hz(h), T.BAND_MAX_MB - T.BAND_MIN_MB, curve[i] + off, { db(it - off) }) { curve[i] = it - off }
        }
        slider(getString(R.string.qs_fx_bass), T.STRENGTH_MAX, bass, { "${it / 10} %" }) { bass = it }
        slider(getString(R.string.qs_fx_wide), T.STRENGTH_MAX, wide, { "${it / 10} %" }) { wide = it }
        slider(getString(R.string.qs_fx_loud), T.LOUD_MAX_MB, loud, { db(it) }) { loud = it }
        MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(R.string.qs_fx_custom)
            .setView(android.widget.ScrollView(ctx).apply { addView(box) })
            .setPositiveButton(android.R.string.ok) { _, _ -> renderActiveTab(preserveScroll = true) }
            .show()
    }

    /** Re-reads everything; on the home screen by restarting it, in the panel without touching the projection. */
    private fun restartScreen() {
        if (!inPanel) {
            requireActivity().recreate()
            return
        }
        panelContext = null
        PanelSettingsBridge.notifyChanged()
        renderNavRail()
        renderActiveTab(preserveScroll = true)
        Toast.makeText(requireContext(), R.string.qu_set_applies_on_reopen, Toast.LENGTH_LONG).show()
    }

    private var pendingCertPick: ((List<Uri>) -> Unit)? = null

    private val certPickLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        CarReturnPillOverlay.dismiss()
        val cb = pendingCertPick
        pendingCertPick = null
        cb?.invoke(uris.orEmpty())
    }

    private val panelSectionCallbacks = object : PlusSettingsView.Callbacks {
        override fun onRailConfigChanged() {
            if (inPanel) PanelSettingsBridge.notifyChanged()
        }

        override fun onExtendedSettingsChanged() {
            if (inPanel) PanelSettingsBridge.notifyChanged()
        }

        override fun onThemeChanged() {
            if (inPanel) PanelSettingsBridge.notifyChanged()
            // The panel's colours changed: draw this tab again with them.
            view?.post { if (isAdded) renderActiveTab(preserveScroll = true) }
        }

        override fun onOpenAdvancedSettings() = Unit

        override fun onNightPanelChanged() {
            if (inPanel) PanelSettingsBridge.notifyChanged()
        }

        override fun onPickLeapCloudCertFiles(onResult: (List<Uri>) -> Unit) {
            pendingCertPick = onResult
            runCatching { certPickLauncher.launch(arrayOf("*/*")) }.onFailure { pendingCertPick = null }
        }
    }

    /**
     * What used to be only in the panel's own settings (Personalización, Servicios, Leapmotor Cloud, 50/50 start
     * screen, trip card, DEMO, energy price), now here: the panel's rows, only those not already in this screen.
     */
    private fun addPanelSection(root: LinearLayout, section: PlusSettingsView.Section) {
        val ctx = requireContext()
        PanelTheme.syncFromSettings(ctx, settings)
        val block = runCatching { PlusSettingsView(ctx, settings, panelSectionCallbacks, embedded = section, rows = panelRows) }
            .onFailure { com.andrerinas.openheadunit.utils.AppLog.e("[QU-Settings] panel section $section", it) }
            .getOrNull() ?: return
        // Every card brings its own bottom margin.
        root.addView(block, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** This screen's own pieces, for the rows that come from the panel: every tab looks the same. */
    private val panelRows = object : PlusSettingsView.Rows {
        override val text get() = TEXT_MAIN
        override val dim get() = TEXT_DIM
        override val accent get() = ACCENT
        override val outline get() = OUTLINE_STRONG
        override val chip get() = SURFACE_HI
        override val chipOn get() = ACCENT_DARK_BG
        override fun card(title: String): LinearLayout = newCard(title)
        override fun divider(card: LinearLayout) = addDivider(card)
        override fun switch(card: LinearLayout, title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit) =
            addSwitchRow(card, title, subtitle, checked, onChanged = onChanged)
        override fun action(card: LinearLayout, title: String, subtitle: String, value: String, onClick: () -> Unit) =
            addActionRow(card, title, subtitle, value, onClick)
        override fun choice(card: LinearLayout, title: String, subtitle: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit) =
            addSegmentedRow(card, title, subtitle, options, selected, onSelect)
        override fun button(label: String, primary: Boolean, onClick: () -> Unit): TextView = pillActionButton(settingsTitle(label), primary, onClick)
        override fun restyle(view: View) { if (!panelBrisa) LookApplier.apply(view, scaleText = false) }
    }

    /** What was only in «Ajustes rápidos» (Android Auto's exit menu), which no longer exists on its own. */
    private fun addProjectionExtrasCard(root: LinearLayout) {
        addCard(root, getString(R.string.qu_set_card_projection_extra)) { card ->
            val orientations = resources.getStringArray(R.array.screen_orientation)
            addActionRow(
                card,
                title = getString(R.string.screen_orientation),
                subtitle = null,
                valueText = "${orientations.getOrElse(settings.screenOrientation.value) { "" }} ▾",
            ) {
                MaterialAlertDialogBuilder(requireContext(), R.style.DarkAlertDialog)
                    .setTitle(R.string.change_screen_orientation)
                    .setSingleChoiceItems(orientations, settings.screenOrientation.value) { dlg, which ->
                        settings.screenOrientation = Settings.ScreenOrientation.fromInt(which) ?: Settings.ScreenOrientation.SYSTEM
                        flashSaved()
                        // Applied live: the projection re-reads it on this broadcast.
                        requireContext().sendBroadcast(
                            Intent(AapService.ACTION_ORIENTATION_CHANGED).setPackage(requireContext().packageName)
                        )
                        dlg.dismiss()
                        renderActiveTab(preserveScroll = true)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.hud_mirroring),
                subtitle = getString(R.string.hud_mirroring_description),
                checked = settings.hudMirroring,
            ) { on ->
                settings.hudMirroring = on
                flashSaved(reconnectNeeded = true)
                notifyProjection(needsViewRecreate = true)
            }
            addDivider(card)
            addSwitchRow(
                card,
                title = getString(R.string.fake_speed_title),
                subtitle = getString(R.string.fake_speed_description),
                checked = settings.fakeSpeed,
            ) { on ->
                settings.fakeSpeed = on
                flashSaved()
                notifyProjection(sensorRefresh = true)
            }
            addDivider(card)
            addActionRow(
                card,
                title = getString(R.string.export_logs),
                subtitle = getString(R.string.export_logs_description),
                valueText = null,
            ) { exportLogsNow() }
        }
    }

    private fun notifyProjection(needsViewRecreate: Boolean = false, sensorRefresh: Boolean = false) {
        LocalBroadcastManager.getInstance(requireContext()).sendBroadcast(
            Intent(QuickSettingsFragment.ACTION_SETTINGS_CHANGED).apply {
                putExtra(QuickSettingsFragment.EXTRA_NEEDS_VIEW_RECREATE, needsViewRecreate)
                putExtra(QuickSettingsFragment.EXTRA_SENSOR_REFRESH, sensorRefresh)
            }
        )
    }

    private fun exportLogsNow() {
        val ctx = requireContext()
        val level = settings.exporterLogLevel
        if (level == LogExporter.LogLevel.SILENT) {
            Toast.makeText(ctx, getString(R.string.failed_export_in_silent_logs), Toast.LENGTH_LONG).show()
            return
        }
        if (settings.logSource == Settings.LogSource.APPLOG_FILE) {
            if (com.andrerinas.openheadunit.utils.AppLog.isCapturing) {
                settings.exporterCaptureEnabled = false
                com.andrerinas.openheadunit.utils.AppLog.init(settings, ctx.applicationContext)
            }
        } else if (LogExporter.isCapturing) {
            LogExporter.stopCapture()
        }
        val file = LogExporter.saveLogToPublicFile(ctx, level)
        if (file != null) {
            MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(R.string.logs_exported)
                .setMessage(getString(R.string.log_saved_to, file.absolutePath))
                .setPositiveButton(R.string.share) { _, _ -> LogExporter.shareLogFile(ctx, file) }
                .setNegativeButton(R.string.close, null)
                .show()
        } else {
            Toast.makeText(ctx, getString(R.string.failed_export_logs), Toast.LENGTH_SHORT).show()
        }
    }

    /** Titles without the picture some of them start with: with only a few of them having one, no two tabs looked alike. */
    private fun settingsTitle(value: String): String = value.replace(LEADING_PICTURE, "").ifBlank { value }

    private fun addCard(parent: LinearLayout, sectionTitle: String, body: (LinearLayout) -> Unit) {
        val card = newCard(sectionTitle)
        body(card)
        parent.addView(card)
    }

    private fun newCard(sectionTitle: String): LinearLayout {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = rounded(CARD_BG, OUTLINE, radiusDp = 22, strokeDp = 1)
        }
        card.addView(TextView(requireContext()).apply {
            text = settingsTitle(sectionTitle).uppercase(Locale.getDefault())
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(ACCENT)
            letterSpacing = 0.08f
            setPadding(0, 0, 0, dp(12))
        })
        card.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(18)
        }
        return card
    }

    private fun addDivider(parent: LinearLayout) {
        parent.addView(View(requireContext()).apply {
            setBackgroundColor(DIVIDER)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        title: String,
        subtitle: String?,
        checked: Boolean,
        enabled: Boolean = true,
        onChanged: (Boolean) -> Unit,
    ) {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.55f
        }
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(16)
            }
        }
        textCol.addView(TextView(ctx).apply {
            text = settingsTitle(title)
            textSize = 16.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
        })
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 13.5f
                setTextColor(TEXT_DIM)
                setPadding(0, dp(3), 0, 0)
            })
        }
        row.addView(textCol)

        val sw = SwitchCompat(ctx).apply {
            isChecked = checked
            isEnabled = enabled
            minHeight = dp(48)
            fun applyTint(on: Boolean) {
                thumbTintList = ColorStateList.valueOf(if (on) ACCENT else 0xFF8FA5BA.toInt())
                trackTintList = ColorStateList.valueOf(if (on) accentAlpha(0x55) else 0xFF233243.toInt())
            }
            applyTint(checked)
            setOnCheckedChangeListener { _, isOn ->
                applyTint(isOn)
                onChanged(isOn)
            }
        }
        row.addView(sw)
        row.setOnClickListener { if (enabled) sw.toggle() }
        parent.addView(row)
    }

    private fun addSegmentedRow(
        parent: LinearLayout,
        title: String,
        subtitle: String?,
        options: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
    ) {
        val ctx = requireContext()
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        col.addView(TextView(ctx).apply {
            text = settingsTitle(title)
            textSize = 16.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
        })
        if (!subtitle.isNullOrBlank()) {
            col.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 13.5f
                setTextColor(TEXT_DIM)
                setPadding(0, dp(3), 0, 0)
            })
        }
        val rail = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = rounded(RAIL_BG, OUTLINE, radiusDp = 16, strokeDp = 1)
        }
        options.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            val btn = TextView(ctx).apply {
                text = label
                textSize = 14.5f
                typeface = Typeface.create("sans-serif-medium", if (active) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(if (active) ACCENT else TEXT_DIM)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = rippleRounded(
                    fill = if (active) ACCENT_DARK_BG else Color.TRANSPARENT,
                    stroke = if (active) ACCENT else Color.TRANSPARENT,
                    radiusDp = 12,
                    strokeDp = if (active) 2 else 0,
                )
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (idx != selectedIndex) {
                        onSelect(idx)
                        renderActiveTab(preserveScroll = true)
                    }
                }
            }
            rail.addView(btn, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                if (idx > 0) marginStart = dp(4)
            })
        }
        col.addView(rail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })
        parent.addView(col)
    }

    private fun addActionRow(
        parent: LinearLayout,
        title: String,
        subtitle: String?,
        valueText: String?,
        onClick: () -> Unit,
    ) {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
            background = rippleRounded(Color.TRANSPARENT, Color.TRANSPARENT, radiusDp = 12, strokeDp = 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        col.addView(TextView(ctx).apply {
            text = settingsTitle(title)
            textSize = 16.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(TEXT_MAIN)
        })
        if (!subtitle.isNullOrBlank()) {
            col.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 13.5f
                setTextColor(TEXT_DIM)
                setPadding(0, dp(3), 0, 0)
            })
        }
        row.addView(col)

        // The row's own arrow already says there is more behind it.
        val value = valueText?.trimEnd(' ', '▾', '→', '›')
        if (!value.isNullOrBlank()) {
            row.addView(TextView(ctx).apply {
                text = value
                textSize = 14f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(ACCENT)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = rounded(SURFACE_HI, OUTLINE_STRONG, radiusDp = 12, strokeDp = 1)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
        row.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(TEXT_FAINT)
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        parent.addView(row)
    }

    private fun pillActionButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(requireContext()).apply {
            text = label
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(16), 0, dp(16), 0)
            setTextColor(if (primary) ON_ACCENT else TEXT_MAIN)
            background = rippleRounded(
                fill = if (primary) ACCENT else SURFACE_HI,
                stroke = if (primary) ACCENT else OUTLINE_STRONG,
                radiusDp = 14,
                strokeDp = 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun compactBadgeButton(label: String, highlighted: Boolean, onClick: () -> Unit): TextView =
        TextView(requireContext()).apply {
            text = label
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), 0, dp(14), 0)
            setTextColor(if (highlighted) ACCENT else TEXT_DIM)
            background = rippleRounded(
                fill = if (highlighted) ACCENT_DARK_BG else SURFACE_HI,
                stroke = if (highlighted) ACCENT else OUTLINE_STRONG,
                radiusDp = 12,
                strokeDp = 1,
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun dangerActionButton(label: String, onClick: () -> Unit): TextView =
        TextView(requireContext()).apply {
            text = label
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(ERROR_RED)
            background = rippleRounded(ERROR_BG, ERROR_RED, radiusDp = 14, strokeDp = 1)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun rounded(fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int, themedCorner: Boolean = false) = GradientDrawable().apply {
        setColor(fill)
        // A plain background gets the theme's corner from LookApplier; one inside a ripple is out of its reach.
        cornerRadius = dp(radiusDp).toFloat().let { if (panelBrisa) it * 1.15f else if (themedCorner) HomeLook.corner(it) else it }
        if (strokeDp > 0) setStroke(dp(strokeDp), stroke)
    }

    private fun rippleRounded(fill: Int, stroke: Int, radiusDp: Int, strokeDp: Int) = RippleDrawable(
        ColorStateList.valueOf(accentAlpha(0x33)),
        rounded(fill, stroke, radiusDp, strokeDp, themedCorner = true),
        null,
    )

    /** Typeface, corners and accent of the home theme over whatever was just built (size stays the settings' own). */
    private fun applyHomeLook() {
        if (panelBrisa) return
        view?.let { LookApplier.apply(it, scaleText = false) }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private val panelBrisa get() = inPanel && arguments?.getBoolean(ARG_BRISA) == true
    private val CARD_BG get() = if (panelBrisa) PanelFormat.SURFACE else 0xFF0F1722.toInt()
    private val RAIL_BG get() = if (panelBrisa) PanelFormat.RAIL_BG else 0xFF080D14.toInt()
    private val SURFACE_HI get() = if (panelBrisa) PanelFormat.SURFACE_HI else 0xFF15202E.toInt()
    private val OUTLINE get() = if (panelBrisa) PanelFormat.OUTLINE else 0xFF223246.toInt()
    private val OUTLINE_STRONG get() = if (panelBrisa) PanelFormat.EDGE else 0xFF2E4259.toInt()
    private val DIVIDER get() = if (panelBrisa) PanelFormat.RAIL_DIVIDER else 0xFF1A2535.toInt()
        // Follow the home screen's theme (the original turquoise unless the driver picked another).
    private val ACCENT get() = if (panelBrisa) PanelFormat.ACCENT else LookApplier.accentNow()
    private val ACCENT_DARK_BG get() = if (panelBrisa) PanelFormat.SURFACE_TOP else LookApplier.accentBgNow()
    private val ON_ACCENT get() = if (panelBrisa) PanelFormat.TAB_ACTIVE_TEXT else LookApplier.onAccentNow()
    private fun accentAlpha(alpha: Int): Int = (ACCENT and 0x00FFFFFF) or (alpha shl 24)
    private val TEXT_MAIN get() = if (panelBrisa) PanelFormat.TEXT else 0xFFEAF2F7.toInt()
    private val TEXT_DIM get() = if (panelBrisa) PanelFormat.DIM else 0xFF9EB3C7.toInt()
    private val TEXT_FAINT get() = if (panelBrisa) PanelFormat.FAINT else 0xFF70859B.toInt()

    companion object {
        private val LEADING_PICTURE = Regex("^[\\p{So}\\p{Sk}\\p{Cs}\\x{FE0F}\\x{200D}\\s&&[^★●]]+")
        const val ARG_BRISA = "qset_brisa"
        const val TAB_ESSENTIALS = 0
        const val TAB_CONNECTION = 1
        const val TAB_DISPLAY = 2
        const val TAB_AUDIO = 3
        const val TAB_ADVANCED = 4
        const val TAB_ABOUT = 5
        const val TAB_EXTENDED = 6
        const val TAB_LOOK = 7
        const val TAB_SERVICES = 8

        /** Argument: shown inside the Extended panel (PanelSettingsHost), not on its own screen. */
        const val ARG_IN_PANEL = "qset_in_panel"

        /** The tab last open in the panel, to come back to it (the panel drops the screen when it hides it). */
        @Volatile
        private var lastPanelTab: Int? = null

        private const val KEY_ACTIVE_TAB = "qset_active_tab"
        private const val KEY_EXPERT_EXPANDED = "qset_expert_expanded"

        private const val OK_GREEN = 0xFF3AD29F.toInt()
        private const val WARNING = 0xFFFFB547.toInt()
        private const val ERROR_RED = 0xFFFF6B7A.toInt()
        private const val ERROR_BG = 0xFF3A1A22.toInt()
    }
}
