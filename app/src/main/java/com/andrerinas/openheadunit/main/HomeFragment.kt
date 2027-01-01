package com.andrerinas.openheadunit.main

import android.Manifest
import android.app.Dialog
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.cluster.ClusterMapController
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.UsbDeviceCompat
import com.andrerinas.openheadunit.utils.BluetoothHelper
import com.andrerinas.openheadunit.utils.QonectaCarDialog
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SystemUI
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.headqlink.unit.extended.ConnectionRingView
import com.headqlink.unit.look.HomeLook
import com.headqlink.unit.look.CompanionScene
import com.shilapi.xcertplay.AirPlayPersistence
import com.shilapi.xcertplay.CarPlayBackgroundSession
import com.shilapi.xcertplay.CarPlayHostActivity
import com.shilapi.xcertplay.LeapCarPlayBootstrap
import com.shilapi.xcertplay.LeapCarPlayPreferences
import com.shilapi.xcertplay.LeapCarPlaySessionService
import com.shilapi.xcertplay.network.CarHotspotStatus
import com.shilapi.xcertplay.network.CarPlayVpnService
import com.shilapi.xcertplay.orchestration.ManualHotspotBand
import com.shilapi.xcertplay.orchestration.ManualHotspotValidation
import com.shilapi.xcertplay.orchestration.WirelessHotspotMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Pantalla de inicio única y unificada de Qonecta Unit CORE:
 * Android Auto y Apple CarPlay con 100 % de continuidad visual en la misma pantalla,
 * cabecera fija, selector simétrico de protocolo, barra de transporte unificada,
 * acelerador Wi-Fi Direct 5 GHz con reinicio en 1 toque y dock unificado de teléfonos.
 */
class HomeFragment : Fragment() {

    private enum class Protocol { ANDROID_AUTO, CARPLAY }

    private val app get() = App.provide(requireContext())
    private var activeProtocol: Protocol = Protocol.ANDROID_AUTO
    private var activeDialog: Dialog? = null

    private var manualConnectingActive = false
    private var connectingStartElapsedMs = 0L
    private var connectingTargetName = ""
    private var connectingProtocol = "Android Auto"
    private var connectingTransportLabel = ""
    private var connectingTickJob: Job? = null
    private var carPlayLaunchJob: Job? = null
    private var pendingCarPlayWireless = false
    private var usbReceiverRegistered = false

    private val usbStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            view?.let { refreshAll(it) }
        }
    }

    private val carFilesPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ -> }

    /** Hide/show, order, background and theme of this screen (see com.headqlink.unit.look). */
    private var homeCustomizer: com.headqlink.unit.look.HomeCustomizer? = null

    private val homeBackgroundPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) homeCustomizer?.onImagePicked(uri) }

    /** Paired phone (Bluetooth address) whose driver photo is being chosen. */
    private var pendingDriverPhotoAddress: String? = null

    private val driverPhotoPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val address = pendingDriverPhotoAddress
        pendingDriverPhotoAddress = null
        if (uri != null && address != null) onDriverPhotoPicked(address, uri)
    }

    private val wirelessPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val btOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val p2pOk = hasWirelessP2pPermission()
        if (btOk && p2pOk) {
            view?.let { rebuildRecentDevicesRow(it) }
            if (activeProtocol == Protocol.CARPLAY) {
                startCarPlayConnection(wireless = true)
            } else {
                ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                    action = AapService.ACTION_START_WIRELESS
                })
                startPrimaryAaConnection()
            }
        } else if (!btOk) {
            showBluetoothHelp(R.string.bt_permission_denied)
        } else {
            Toast.makeText(
                requireContext(),
                getString(R.string.core_toast_location_p2p),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun hasWirelessP2pPermission(): Boolean {
        val ctx = requireContext()
        val hasFine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val hasNearby = ContextCompat.checkSelfPermission(ctx, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED
            return hasNearby || hasFine
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) hasFine else true
    }

    private fun missingWirelessPermissions(): Array<String> {
        val ctx = requireContext()
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                needed += Manifest.permission.NEARBY_WIFI_DEVICES
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        return needed.toTypedArray()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, state: Bundle?) {
        requireContext().applicationContext.registerComponentCallbacks(brisaConfiguration)
        applyHomePanelScale(view)
        clearPlaceholderPhoneName()
        val resolvedProtocol = Settings.resolveInitialHomeProtocol(
            app.settings.homeStartupScreen,
            app.settings.lastHomeProtocol,
        )
        app.settings.lastHomeProtocol = resolvedProtocol
        activeProtocol = if (resolvedProtocol == "carplay") Protocol.CARPLAY else Protocol.ANDROID_AUTO
        syncSharedHotspotCredentials()

        if (app.settings.homeStartupScreen == "car" &&
            !autoOpenedFavoriteCarThisLaunch &&
            activity?.intent?.getStringExtra("extra_home_protocol") == null &&
            !app.commManager.isConnected &&
            !CarPlayBackgroundSession.hasSession()
        ) {
            autoOpenedFavoriteCarThisLaunch = true
            view.post {
                if (isAdded) {
                    startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
                }
            }
        }

        // Car card in the space next to the title (wide screens only): live data while the home is visible.
        view.findViewById<com.headqlink.unit.look.HomeCarCardView>(R.id.home_car_card)?.let { card ->
            card.visibility = if (card.fitsScreen) View.VISIBLE else View.GONE
            card.setOnClickListener {
                startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
            }
            if (card.fitsScreen) startCarCardFeed(card)
        }

        bindVersionBadge(view)
        // Linked car with internet: look for a new Unit at most every 12 h (nothing runs in the background).
        if (com.headqlink.unit.update.UnitUpdateClient.isLinked(requireContext())) {
            viewLifecycleOwner.lifecycleScope.launch {
                com.headqlink.unit.update.UnitUpdateClient.refreshIfDue(requireContext().applicationContext)
                if (isAdded) this@HomeFragment.view?.let { bindVersionBadge(it) }
                activity?.let { act -> if (isResumed) com.headqlink.unit.update.NewVersionNotice.check(act) { isResumed } }
            }
        }

        // Extended & Companion quick header buttons
        // The layout text is a Spanish placeholder: show the car label in the app's language.
        view.findViewById<android.widget.TextView>(R.id.car_status_button)?.text = "🚗 " + getString(R.string.qu_ext_nav_car)
        view.findViewById<View>(R.id.car_status_button)?.setOnClickListener {
            startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
        }

        view.findViewById<View>(R.id.extended_toggle_button)?.setOnClickListener {
            val s = app.settings
            val curMode = when {
                s.playOnlyMode -> "ext_only"
                s.extendedMode -> "both"
                else -> "aa_only"
            }
            activeDialog?.dismiss()
            activeDialog = QonectaCarDialog.showModePicker(
                context = requireContext(),
                title = getString(R.string.qu_mode_dialog_title),
                cancelLabel = getString(android.R.string.cancel),
                options = listOf(
                    QonectaCarDialog.ModeOption(
                        label = getString(R.string.qu_mode_both_label),
                        desc = getString(R.string.qu_mode_both_desc),
                        selected = curMode == "both",
                    ) {
                        s.extendedMode = true
                        s.playOnlyMode = false
                        s.commit()
                        Settings.setUsbAttachedActivityEnabled(requireContext(), s.listenForUsbDevices)
                        updateHeaderControls(view)
                        Toast.makeText(requireContext(), R.string.qu_mode_switch_toast_both, Toast.LENGTH_SHORT).show()
                    },
                    QonectaCarDialog.ModeOption(
                        label = getString(R.string.qu_mode_extended_only_label),
                        desc = getString(R.string.qu_mode_extended_only_desc),
                        selected = curMode == "ext_only",
                    ) {
                        s.extendedMode = true
                        s.playOnlyMode = true
                        s.commit()
                        stopConnectingUi()
                        stopCarPlayForAndroidAuto()
                        runCatching { app.commManager.disconnect(sendByeBye = true, isUserExit = true) }
                        runCatching {
                            requireContext().startService(
                                Intent(requireContext(), AapService::class.java).apply {
                                    action = AapService.ACTION_STOP_SERVICE
                                },
                            )
                        }
                        runCatching { requireContext().stopService(Intent(requireContext(), AapService::class.java)) }
                        Settings.setUsbAttachedActivityEnabled(requireContext(), false)
                        Toast.makeText(requireContext(), R.string.qu_mode_switch_toast_ext_only, Toast.LENGTH_SHORT).show()
                        startActivity(Intent(requireContext(), com.headqlink.unit.extended.CarStatusActivity::class.java))
                        requireActivity().finish()
                    },
                    QonectaCarDialog.ModeOption(
                        label = getString(R.string.qu_mode_aa_cp_only_label),
                        desc = getString(R.string.qu_mode_aa_cp_only_desc),
                        selected = curMode == "aa_only",
                    ) {
                        s.extendedMode = false
                        s.playOnlyMode = false
                        s.commit()
                        Settings.setUsbAttachedActivityEnabled(requireContext(), s.listenForUsbDevices)
                        updateHeaderControls(view)
                        Toast.makeText(requireContext(), R.string.qu_mode_switch_toast_aa_only, Toast.LENGTH_SHORT).show()
                    },
                ),
            )
        }

        view.findViewById<View>(R.id.companion_pair_button)?.setOnClickListener {
            activeDialog?.dismiss()
            activeDialog = com.headqlink.unit.bridgehost.CompanionPairingDialog.show(requireContext()) {
                if (isAdded) view.let { updateHeaderControls(it) }
            }
            updateHeaderControls(view)
        }

        // Fixed header buttons
        view.findViewById<View>(R.id.car_bar_toggle_button)?.setOnClickListener {
            val s = app.settings
            val currentlyVisible = s.fullscreenMode == Settings.FullscreenMode.NONE
            val nextMode = if (currentlyVisible) Settings.FullscreenMode.IMMERSIVE else Settings.FullscreenMode.NONE
            s.fullscreenMode = nextMode
            val hideBars = nextMode != Settings.FullscreenMode.NONE
            AirPlayPersistence.saveHideTopBar(requireContext(), hideBars)
            AirPlayPersistence.saveHideBottomBar(requireContext(), hideBars)
            val rootView = requireActivity().findViewById<View>(R.id.main_content) ?: view
            SystemUI.apply(requireActivity().window, rootView, nextMode)
            updateHeaderControls(view)
            Toast.makeText(
                requireContext(),
                getString(if (hideBars) R.string.qu_home_bar_toast_off else R.string.qu_home_bar_toast_on),
                Toast.LENGTH_SHORT,
            ).show()
        }

        view.findViewById<View>(R.id.cluster_toggle_button)?.setOnClickListener {
            val next = !app.settings.clusterMapEnabled
            app.settings.clusterMapEnabled = next
            if (!next) {
                ClusterMapController.stop(context = requireContext(), reason = "home-switch")
            } else {
                app.commManager.resumeClusterMap(requireContext())
            }
            updateHeaderControls(view)
            Toast.makeText(
                requireContext(),
                getString(if (next) R.string.qu_cluster_toast_on else R.string.qu_cluster_toast_off),
                Toast.LENGTH_SHORT,
            ).show()
        }

        // «Mis apps» one touch away, next to the folder.
        view.findViewById<MaterialButton>(R.id.home_files_button)?.let { files ->
            val row = files.parent as? ViewGroup ?: return@let
            val button = MaterialButton(requireContext()).apply {
                text = "🧩"
                textSize = 18f
                contentDescription = getString(R.string.qg_apps)
                setPadding(0, 0, 0, 0)
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                backgroundTintList = files.backgroundTintList
                strokeColor = files.strokeColor
                strokeWidth = files.strokeWidth
                cornerRadius = files.cornerRadius
                setOnClickListener {
                    com.headqlink.unit.guest.GuestDeskActivity.open(requireContext())
                }
            }
            val place = ViewGroup.MarginLayoutParams(files.layoutParams as ViewGroup.MarginLayoutParams)
            row.addView(button, row.indexOfChild(files), android.widget.LinearLayout.LayoutParams(place))
        }

        view.findViewById<View>(R.id.home_files_button)?.setOnClickListener {
            com.headqlink.unit.files.CarReturnPillOverlay.showIfPermitted(
                requireContext(),
                requireActivity()::class.java,
            )
            val result = com.headqlink.unit.files.CarFiles.openUpdatesFolder(requireActivity()) { pickerIntent ->
                runCatching { carFilesPickerLauncher.launch(pickerIntent) }.isSuccess
            }
            if (result == com.headqlink.unit.files.CarFiles.OpenResult.UNAVAILABLE) {
                com.headqlink.unit.files.CarReturnPillOverlay.dismiss()
                Toast.makeText(requireContext(), getString(R.string.qu_files_none), Toast.LENGTH_LONG).show()
            }
        }

        view.findViewById<com.google.android.material.button.MaterialButton>(R.id.home_coffee_button)?.apply {
            icon = com.headqlink.unit.look.BeatingHeart(0xFFFF6B81.toInt(), (21 * resources.displayMetrics.density).toInt())
            // On a narrow window the heart stays alone, so the name of the app and the other buttons keep their place.
            if (resources.configuration.screenWidthDp < 1180) {
                text = ""
                iconPadding = 0
            }
        }
        view.findViewById<View>(R.id.home_coffee_button)?.setOnClickListener {
            activeDialog?.dismiss()
            activeDialog = SupportDonationsDialog.show(requireContext())
        }

        view.findViewById<View>(R.id.settings_button)?.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }

        view.findViewById<View>(R.id.exit_button)?.setOnClickListener {
            stopConnectingUi()
            stopCarPlayForAndroidAuto()
            runCatching { ClusterMapController.stop(context = requireContext(), reason = "home-exit") }
            runCatching { app.commManager.disconnect(sendByeBye = true, isUserExit = true) }
            runCatching {
                requireContext().startService(Intent(requireContext(), AapService::class.java).apply {
                    action = AapService.ACTION_STOP_SERVICE
                })
            }
            requireActivity().finishAffinity()
        }

        // Symmetric Protocol Switcher (AA Mint vs CarPlay Sapphire Blue) + Favorite Startup Pin
        view.findViewById<View>(R.id.proto_tab_aa)?.setOnClickListener {
            selectProtocol(Protocol.ANDROID_AUTO, view)
        }
        view.findViewById<View>(R.id.proto_tab_cp)?.setOnClickListener {
            selectProtocol(Protocol.CARPLAY, view)
        }
        view.findViewById<View>(R.id.home_startup_pin_btn)?.setOnClickListener {
            showStartupScreenPicker(view)
        }

        // Primary CTA button (adapts to AA vs CarPlay)
        view.findViewById<View>(R.id.wifi_button)?.setOnClickListener {
            onPrimaryConnectTap(view)
        }

        // Connection Ring tap
        view.findViewById<View>(R.id.connection_ring_view)?.setOnClickListener {
            if (activeProtocol == Protocol.CARPLAY) {
                when {
                    CarPlayBackgroundSession.hasSession() -> openCarPlayHost()
                    findConnectedUsbPhone()?.second == true -> startCarPlayConnection(wireless = false, usbDevice = findConnectedUsbPhone()?.first)
                    else -> onPrimaryConnectTap(view)
                }
            } else {
                if (app.commManager.isConnected) {
                    openAaProjection()
                } else if (!manualConnectingActive) {
                    val usb = findConnectedUsbPhone()
                    if (usb != null && !usb.second) handleUsbConnectTap(view) else onPrimaryConnectTap(view)
                }
            }
        }

        // Contextual USB button
        view.findViewById<View>(R.id.usb_button)?.setOnClickListener {
            if (activeProtocol == Protocol.CARPLAY) {
                val appleUsb = findConnectedUsbPhone()?.takeIf { it.second }?.first
                startCarPlayConnection(wireless = false, usbDevice = appleUsb)
            } else {
                handleUsbConnectTap(view)
            }
        }

        // Cancel / Disconnect button
        view.findViewById<View>(R.id.hero_cancel_button)?.setOnClickListener {
            if (activeProtocol == Protocol.CARPLAY && CarPlayBackgroundSession.hasSession()) {
                CarPlayBackgroundSession.stop {
                    activity?.runOnUiThread {
                        if (isAdded && getView() != null) {
                            stopConnectingUi()
                            refreshAll(requireView())
                        }
                    }
                }
            } else if (app.commManager.isConnected) {
                app.commManager.disconnect(sendByeBye = true, isUserExit = true)
                refreshAll(view)
            } else {
                cancelCurrentConnectionAttempt(view)
            }
        }

        // 1-tap 5 GHz Wi-Fi Direct reset pill
        view.findViewById<View>(R.id.hero_reset_wifi_btn)?.setOnClickListener {
            if (activeProtocol == Protocol.CARPLAY) {
                confirmCarPlayWifiReset()
            } else {
                ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                    action = AapService.ACTION_RESTART_WIFI_DIRECT
                })
                Toast.makeText(requireContext(), getString(R.string.qu_home_reset_wifi_toast), Toast.LENGTH_SHORT).show()
            }
        }

        // Unified Transport Selector (single source of truth for BOTH AA & CarPlay!)
        view.findViewById<View>(R.id.mode_btn_wifi_direct)?.setOnClickListener {
            applyUnifiedTransport(TransportChoice.WIFI_P2P, view)
        }
        view.findViewById<View>(R.id.mode_btn_hotspot)?.setOnClickListener {
            applyUnifiedTransport(TransportChoice.CAR_HOTSPOT, view)
        }
        view.findViewById<View>(R.id.mode_btn_usb)?.setOnClickListener {
            applyUnifiedTransport(TransportChoice.USB_ONLY, view)
        }

        // Warning banner CTA
        view.findViewById<View>(R.id.wifi_conflict_action)?.setOnClickListener {
            if (isCarHotspotSelected() && CarHotspotStatus.isEnabled(requireContext()) == false) {
                openCarHotspotSettings()
            } else {
                val enabledDirectly = ensureCarWifiEnabled()
                if (!enabledDirectly) {
                    runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
                        .onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) } }
                }
            }
            refreshAll(view)
        }

        refreshAll(view)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AapService.usbSwitchPrompt.collect { prompt ->
                        if (prompt != null) {
                            showUsbSwitchDialog(prompt.deviceName)
                        }
                    }
                }
                launch {
                    AapService.wirelessStatusText.collect {
                        if (isAdded) refreshHeroState(view)
                    }
                }
                launch {
                    AapService.wifiDirectChannelInfo.collect {
                        if (isAdded) refreshHeroState(view)
                    }
                }
                launch {
                    AapService.wifiCoexistenceWarning.collect {
                        if (isAdded) updateConnectionModeButtons(view)
                    }
                }
                launch {
                    com.headqlink.unit.bridgehost.CompanionBridgeHost.status.collect {
                        if (isAdded) updateHeaderControls(view)
                    }
                }
                launch {
                    app.commManager.connectionState.collect { state ->
                        when (state) {
                            is CommManager.ConnectionState.TransportStarted -> {
                                stopConnectingUi()
                                activeProtocol = Protocol.ANDROID_AUTO
                                refreshAll(view)
                            }
                            is CommManager.ConnectionState.Disconnected -> {
                                refreshAll(view)
                            }
                            else -> {
                                if (!manualConnectingActive && activeProtocol == Protocol.ANDROID_AUTO) {
                                    val fallbackName = app.settings.autoStartBluetoothDeviceName
                                        .takeIf { it.isNotBlank() } ?: getString(R.string.core_your_phone)
                                    beginConnectingUi(
                                        view = view,
                                        targetName = fallbackName,
                                        protocol = "Android Auto",
                                        transportLabel = currentTransportConnectingLabel(),
                                    )
                                } else {
                                    refreshHeroState(view)
                                }
                            }
                        }
                    }
                }
            }
        }

        homeCustomizer = com.headqlink.unit.look.HomeCustomizer(view, object : com.headqlink.unit.look.HomeCustomizer.Callbacks {
            override fun refreshHome() {
                if (isAdded) this@HomeFragment.view?.let { refreshAll(it) }
            }

            override fun pickBackgroundImage(): Boolean =
                runCatching { homeBackgroundPicker.launch(arrayOf("image/*")) }.isSuccess

            override fun rebuildHome() = rebuildHomeView()
        }).also { it.attach() }
    }

    /** Builds the home again from scratch, so a new theme reaches every view. */
    private fun rebuildHomeView() {
        if (!isAdded || isStateSaved) return
        val fm = parentFragmentManager
        runCatching {
            fm.beginTransaction().detach(this).commitNow()
            fm.beginTransaction().attach(this).commitNow()
        }.onFailure { com.andrerinas.openheadunit.utils.AppLog.w("HomeLook: rebuild failed: ${it.message}") }
    }

    private val brisaConfiguration = object : android.content.ComponentCallbacks {
        override fun onLowMemory() = Unit
        override fun onConfigurationChanged(config: android.content.res.Configuration) {
            if (HomeLook.brisa) view?.let { root ->
                root.post { if (view === root && HomeLook.brisa) refreshAll(root) }
            }
        }
    }

    override fun onDestroyView() {
        requireContext().applicationContext.unregisterComponentCallbacks(brisaConfiguration)
        homeCustomizer?.detach()
        homeCustomizer = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        if (!usbReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            runCatching {
                ContextCompat.registerReceiver(
                    requireContext(),
                    usbStateReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                usbReceiverRegistered = true
            }
        }
    }

    override fun onStop() {
        if (usbReceiverRegistered) {
            runCatching { requireContext().unregisterReceiver(usbStateReceiver) }
            usbReceiverRegistered = false
        }
        super.onStop()
    }

    /**
     * Feeds the home car card while the home is visible: the clock every minute and the same read-only
     * car snapshot the Extended panel uses (the probe is acquired on start and released on stop, and not
     * at all when the driver hid the card).
     */
    private fun startCarCardFeed(card: com.headqlink.unit.look.HomeCarCardView) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val probe = com.headqlink.unit.extended.SafeLeapBatteryProbe
                val demo = app.settings.panelDemo
                val live = !demo && "carcard" !in com.headqlink.unit.look.HomeLayout.hidden(requireContext())
                if (live) probe.acquire(requireContext())
                try {
                    kotlinx.coroutines.coroutineScope {
                        launch {
                            while (true) {
                                card.tickClock()
                                delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
                            }
                        }
                        if (demo) {
                            val profile = com.headqlink.unit.extended.ChargeLogEngine.resolveProfile(
                                app.settings.c10Variant,
                                Double.NaN,
                                isReev = false,
                            )
                            while (true) {
                                card.bind(probe.demoSnapshot(profile = profile))
                                delay(5_000L)
                            }
                        } else if (live) {
                            probe.snapshot.collect { card.bind(it) }
                        }
                    }
                } finally {
                    if (live) probe.release()
                }
            }
        }
    }

    /** Long press on a paired phone: choose or remove the photo of its driver. */
    private fun showDriverPhotoMenu(address: String, name: String) {
        val ctx = requireContext()
        val has = com.headqlink.unit.look.DriverPhotos.has(ctx, address)
        activeDialog?.dismiss()
        activeDialog = QonectaCarDialog.show(
            ctx,
            title = getString(R.string.qdp_title),
            message = getString(R.string.qdp_message, name),
            positiveLabel = getString(R.string.qdp_pick),
            onPositive = { pickDriverPhoto(address) },
            negativeLabel = getString(if (has) R.string.qdp_remove else android.R.string.cancel),
            onNegative = if (has) {
                {
                    com.headqlink.unit.look.DriverPhotos.remove(ctx, address)
                    view?.let { rebuildRecentDevicesRow(it) }
                }
            } else {
                null
            },
            accentColor = activeAccent(),
        )
    }

    private fun pickDriverPhoto(address: String) {
        pendingDriverPhotoAddress = address
        if (runCatching { driverPhotoPicker.launch(arrayOf("image/*")) }.isFailure) {
            pendingDriverPhotoAddress = null
            Toast.makeText(requireContext(), getString(R.string.qu_files_none), Toast.LENGTH_LONG).show()
        }
    }

    private fun onDriverPhotoPicked(address: String, uri: android.net.Uri) {
        val appCtx = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { com.headqlink.unit.look.DriverPhotos.import(appCtx, address, uri) }
            Toast.makeText(appCtx, getString(if (ok) R.string.qdp_saved else R.string.qdp_failed), Toast.LENGTH_SHORT).show()
            if (isAdded) view?.let { rebuildRecentDevicesRow(it) }
        }
    }

    /** Version pill: shows a pending Unit update, or the version; either way a tap checks qonecta.app for updates. */
    private fun bindVersionBadge(root: View) {
        val badge = root.findViewById<TextView>(R.id.home_version_badge) ?: return
        val pending = com.headqlink.unit.update.UnitUpdateClient.pendingVersion(requireContext())
        if (pending != null) {
            badge.text = getString(R.string.qup_badge, pending)
            activity?.let { com.headqlink.unit.update.LinkBanner.hide(it) } // only a linked car knows of one
            badge.setOnClickListener {
                activeDialog?.dismiss()
                activeDialog = com.headqlink.unit.update.UnitUpdateDialogs.showUpdate(requireActivity()) {
                    if (isAdded) view?.let { bindVersionBadge(it) }
                }
            }
        } else {
            // Whether the car is linked to a qonecta.app account (and so updates itself), at a glance.
            val linked = com.headqlink.unit.update.UnitUpdateClient.isLinked(requireContext())
            if (linked) activity?.let { com.headqlink.unit.update.LinkBanner.hide(it) }
            badge.text = "v${BuildConfig.VERSION_NAME.substringBefore('-')} " +
                if (linked) "✓ " + getString(R.string.qup_badge_linked) else "🔗 " + getString(R.string.qup_link_btn)
            // Tapping the version looks for a new one right now (linking the car first if it isn't) and offers the form to write to us; supporting the
            // project stays on the ☕ button and in Settings.
            badge.setOnClickListener {
                activeDialog?.dismiss()
                activeDialog = com.headqlink.unit.update.UnitUpdateDialogs.showUpdate(requireActivity()) {
                    if (isAdded) view?.let { bindVersionBadge(it) }
                }
            }
        }
    }

    /** Not linked to qonecta.app: a balloon from the pill says what linking is for, with the button to do it. */
    private fun showLinkBanner() {
        val act = activity ?: return
        if (!isResumed || app.commManager.isConnected || CarPlayBackgroundSession.hasSession()) return
        if (com.headqlink.unit.update.NewVersionNotice.isDue(act)) return // one card at a time: the new version comes first, and it offers to link too
        com.headqlink.unit.update.LinkBanner.showIfDue(act, view?.findViewById(R.id.home_version_badge)) {
            activeDialog?.dismiss()
            activeDialog = com.headqlink.unit.update.UnitUpdateDialogs.showUpdate(act) {
                if (isAdded) view?.let { bindVersionBadge(it) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Settings (where the car may have been linked or checked): show a pending update, if any.
        view?.let { bindVersionBadge(it) }
        view?.postDelayed({ showLinkBanner() }, 1_200L)
        view?.postDelayed({
            activity?.let { act -> if (isResumed) com.headqlink.unit.update.CarMessages.check(act, needPark = false) { isResumed } }
        }, 1_800L)
        view?.postDelayed({
            activity?.let { act -> if (isResumed) com.headqlink.unit.update.NewVersionNotice.check(act) { isResumed } }
        }, 2_400L)
        homeCustomizer?.also { hc ->
            val pendingEdit = com.headqlink.unit.look.HomeCustomizer.pendingEdit
            com.headqlink.unit.look.HomeCustomizer.pendingEdit = false
            if (hc.lookRevision != com.headqlink.unit.look.HomeLook.revision) {
                // The home theme changed in Settings: build the home again.
                com.headqlink.unit.look.HomeCustomizer.resumeEditing = pendingEdit
                view?.post { rebuildHomeView() }
            } else if (pendingEdit) {
                view?.post { hc.enterEdit() }
            }
        }
        val actIntent = activity?.intent
        if (actIntent != null) {
            when (actIntent.getStringExtra("extra_home_protocol")) {
                "carplay" -> {
                    activeProtocol = Protocol.CARPLAY
                    app.settings.lastHomeProtocol = "carplay"
                    actIntent.removeExtra("extra_home_protocol")
                }
                "aa" -> {
                    activeProtocol = Protocol.ANDROID_AUTO
                    app.settings.lastHomeProtocol = "aa"
                    actIntent.removeExtra("extra_home_protocol")
                }
            }
            if (actIntent.getBooleanExtra("extra_carplay_recovery", false)) {
                actIntent.removeExtra("extra_carplay_recovery")
                confirmCarPlayWifiReset()
            }
        }

        // If a CarPlay session is active in background, keep ring ticking smoothly
        if (CarPlayBackgroundSession.hasSession() && !CarPlayBackgroundSession.active && !manualConnectingActive) {
            view?.let { v ->
                val name = LeapCarPlayPreferences.phoneName(requireContext()).ifBlank { "iPhone" }
                beginConnectingUi(v, name, "Apple CarPlay", getString(R.string.core_transport_opening_cp))
            }
        }

        Settings.setUsbAttachedActivityEnabled(requireContext(), app.settings.usbModeEnabled)
        syncSharedHotspotCredentials()
        view?.let { refreshAll(it) }
    }

    private enum class TransportChoice { WIFI_P2P, CAR_HOTSPOT, USB_ONLY }

    private fun currentTransportChoice(): TransportChoice {
        val s = app.settings
        return when {
            activeProtocol == Protocol.CARPLAY -> {
                when {
                    !AirPlayPersistence.loadWirelessEnabled(requireContext()) -> TransportChoice.USB_ONLY
                    AirPlayPersistence.loadWirelessHotspotMode(requireContext()) == WirelessHotspotMode.MANUAL -> TransportChoice.CAR_HOTSPOT
                    else -> TransportChoice.WIFI_P2P
                }
            }
            s.wifi5gEnabled && s.nativeApTransport == 0 -> TransportChoice.WIFI_P2P
            s.hotspotModeEnabled || (s.wifiConnectionMode == 3 && s.nativeApTransport == 1) -> TransportChoice.CAR_HOTSPOT
            else -> TransportChoice.USB_ONLY
        }
    }

    private fun isCarHotspotSelected(): Boolean = currentTransportChoice() == TransportChoice.CAR_HOTSPOT

    private fun applyUnifiedTransport(choice: TransportChoice, view: View) {
        val ctx = requireContext()
        val s = app.settings
        when (choice) {
            TransportChoice.WIFI_P2P -> {
                s.nativeApTransport = 0
                s.wifiConnectionMode = 3
                s.wifi5gEnabled = true
                s.hotspotModeEnabled = false
                s.usbModeEnabled = true
                s.listenForUsbDevices = true
                Settings.setUsbAttachedActivityEnabled(ctx, true)
                AirPlayPersistence.saveWirelessHotspotMode(ctx, WirelessHotspotMode.WIFI_P2P)
                AirPlayPersistence.saveWirelessEnabled(ctx, true)
                if (activeProtocol == Protocol.ANDROID_AUTO) {
                    stopCarPlayForAndroidAuto()
                    ensureCarWifiEnabled()
                    ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).apply {
                        action = AapService.ACTION_START_WIRELESS
                    })
                }
                refreshAll(view)
            }
            TransportChoice.CAR_HOTSPOT -> {
                syncSharedHotspotCredentials()
                val ssid = sharedHotspotSsid()
                val pass = sharedHotspotPassword()
                if (ManualHotspotValidation.validate(ssid, pass) != null) {
                    showHotspotCredentialsDialog(ssid, pass) { newSsid, newPass ->
                        saveSharedHotspotCredentials(newSsid, newPass)
                        commitCarHotspotMode(view)
                    }
                } else {
                    commitCarHotspotMode(view)
                }
            }
            TransportChoice.USB_ONLY -> {
                s.wifi5gEnabled = false
                s.hotspotModeEnabled = false
                s.wifiConnectionMode = 0
                s.usbModeEnabled = true
                s.listenForUsbDevices = true
                Settings.setUsbAttachedActivityEnabled(ctx, true)
                AirPlayPersistence.saveWirelessEnabled(ctx, false)
                if (app.commManager.isConnected && app.commManager.isWirelessSession) {
                    app.commManager.disconnect(sendByeBye = true, isUserExit = true)
                }
                stopConnectingUi()
                if (AapService.isServiceRunning()) {
                    runCatching {
                        ctx.startService(Intent(ctx, AapService::class.java).apply {
                            action = AapService.ACTION_STOP_WIRELESS
                        })
                    }
                }
                refreshAll(view)
            }
        }
    }

    private fun commitCarHotspotMode(view: View) {
        val ctx = requireContext()
        val s = app.settings
        s.nativeApTransport = 1
        s.wifiConnectionMode = 3
        s.wifi5gEnabled = false
        s.hotspotModeEnabled = true
        s.usbModeEnabled = true
        s.listenForUsbDevices = true
        Settings.setUsbAttachedActivityEnabled(ctx, true)
        AirPlayPersistence.saveWirelessHotspotMode(ctx, WirelessHotspotMode.MANUAL)
        AirPlayPersistence.saveWirelessEnabled(ctx, true)
        if (activeProtocol == Protocol.ANDROID_AUTO) {
            stopCarPlayForAndroidAuto()
            ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).apply {
                action = AapService.ACTION_START_WIRELESS
            })
        }
        refreshAll(view)
    }

    private fun syncSharedHotspotCredentials() {
        val ctx = context ?: return
        val s = app.settings
        val aaSsid = s.hotspotSsid.trim()
        val aaPass = s.hotspotPassword
        val cpSsid = AirPlayPersistence.loadManualHotspotSsid(ctx).trim()
        val cpPass = AirPlayPersistence.loadManualHotspotPassphrase(ctx)
        if (aaSsid.isNotEmpty() && cpSsid.isEmpty()) {
            saveSharedHotspotCredentials(aaSsid, aaPass)
        } else if (cpSsid.isNotEmpty() && aaSsid.isEmpty()) {
            s.hotspotSsid = cpSsid
            s.hotspotPassword = cpPass
        }
    }

    private fun sharedHotspotSsid(): String =
        app.settings.hotspotSsid.trim().ifEmpty { AirPlayPersistence.loadManualHotspotSsid(requireContext()).trim() }

    private fun sharedHotspotPassword(): String =
        app.settings.hotspotPassword.ifEmpty { AirPlayPersistence.loadManualHotspotPassphrase(requireContext()) }

    private fun saveSharedHotspotCredentials(ssid: String, password: String) {
        val ctx = requireContext()
        app.settings.hotspotSsid = ssid
        app.settings.hotspotPassword = password
        AirPlayPersistence.saveManualHotspotSsid(ctx, ssid)
        AirPlayPersistence.saveManualHotspotPassphrase(ctx, password)
        AirPlayPersistence.saveManualHotspotSecurity(ctx, ManualHotspotValidation.securityFor(password))
        AirPlayPersistence.saveManualHotspotBand(ctx, ManualHotspotBand.AUTO)
        AirPlayPersistence.saveManualHotspotChannel(ctx, 0)
    }

    private fun showHotspotCredentialsDialog(
        currentSsid: String,
        currentPassword: String,
        onSaved: (String, String) -> Unit,
    ) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(14), dp(24), dp(8))
        }
        box.addView(TextView(ctx).apply {
            text = getString(R.string.cp_hotspot_desc)
            textSize = 15f
            setTextColor(TEXT_DIM)
            setPadding(0, 0, 0, dp(12))
        })
        val ssidInput = EditText(ctx).apply {
            hint = getString(R.string.setup_hotspot_name)
            setText(currentSsid)
            setSingleLine()
            setTextColor(TEXT_MAIN)
            setHintTextColor(TEXT_FAINT)
        }
        val passInput = EditText(ctx).apply {
            hint = getString(R.string.setup_hotspot_password)
            setText(currentPassword)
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

        activeDialog?.dismiss()
        val dlg = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(R.string.setup_car_hotspot_details)
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton(R.string.cp_btn_save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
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
        activeDialog = dlg
        dlg.show()
    }

    private fun selectProtocol(protocol: Protocol, view: View) {
        if (activeProtocol == protocol) return
        activeProtocol = protocol
        app.settings.lastHomeProtocol = if (protocol == Protocol.CARPLAY) "carplay" else "aa"
        refreshAll(view)
    }

    private fun refreshAll(view: View) {
        updateHeaderControls(view)
        updateProtocolTabs(view)
        updateConnectionModeButtons(view)
        bindDevices(view)
        bindHeroState(view)
        homeCustomizer?.afterRefresh()
        styleBrisa(view)
    }

    private fun updateHeaderControls(view: View) {
        // Hardware readiness dots (BT · Wi-Fi · USB)
        val btAdapter = BluetoothHelper.getBluetoothAdapter(requireContext())
        val btReady = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)
        val wm = requireContext().applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiReady = wm?.isWifiEnabled == true
        val usbPhone = findConnectedUsbPhone()

        view.findViewById<TextView>(R.id.hw_dot_bt)?.setTextColor(if (btReady) OK_GREEN else TEXT_FAINT)
        view.findViewById<TextView>(R.id.hw_dot_wifi)?.setTextColor(if (wifiReady) OK_GREEN else TEXT_FAINT)
        view.findViewById<TextView>(R.id.hw_dot_usb)?.apply {
            text = if (usbPhone != null) "● USB (${shortUsbDeviceLabel(usbPhone.first, usbPhone.second)})" else "● USB"
            setTextColor(if (usbPhone != null) ACCENT else TEXT_FAINT)
        }

        // Extended mode & Companion header pills
        val playOnly = app.settings.playOnlyMode
        val extOn = app.settings.extendedMode || playOnly
        view.findViewById<MaterialButton>(R.id.extended_toggle_button)?.apply {
            text = getString(
                when {
                    playOnly -> R.string.qu_mode_pill_ext_only
                    extOn -> R.string.qu_mode_pill_both
                    else -> R.string.qu_mode_pill_aa_only
                },
            )
            if (HomeLook.brisa) isSelected = extOn
            backgroundTintList = ColorStateList.valueOf(if (extOn) ACCENT_DARK_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (extOn) ACCENT else OUTLINE_STRONG)
            setTextColor(if (extOn) ACCENT else TEXT_MAIN)
        }

        val compSt = com.headqlink.unit.bridgehost.CompanionBridgeHost.status.value
        val compConnected = compSt.phase == com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.CONNECTED
        val compWaiting = compSt.phase == com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.LISTENING ||
            compSt.phase == com.headqlink.unit.bridgehost.CompanionBridgeHost.Phase.PAIRING
        view.findViewById<MaterialButton>(R.id.companion_pair_button)?.apply {
            visibility = if (activeProtocol == Protocol.CARPLAY) View.GONE else View.VISIBLE
            text = when {
                compConnected -> "🟢 Companion"
                compWaiting && compSt.pairedCount > 0 -> "📱 Companion (${compSt.pairedCount})"
                else -> "📱 Companion"
            }
            if (HomeLook.brisa) isSelected = compConnected
            backgroundTintList = ColorStateList.valueOf(if (compConnected) ACCENT_DARK_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (compConnected) OK_GREEN else if (compWaiting) ACCENT else OUTLINE_STRONG)
            setTextColor(if (compConnected) OK_GREEN else if (compWaiting) ACCENT else TEXT_MAIN)
        }

        // Car bar quick toggle
        val barsVisible = app.settings.fullscreenMode == Settings.FullscreenMode.NONE
        view.findViewById<MaterialButton>(R.id.car_bar_toggle_button)?.apply {
            text = getString(if (barsVisible) R.string.qu_home_bar_on else R.string.qu_home_bar_off)
            if (HomeLook.brisa) isSelected = barsVisible
            backgroundTintList = ColorStateList.valueOf(if (barsVisible) ACCENT_DARK_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (barsVisible) ACCENT else OUTLINE_STRONG)
            setTextColor(if (barsVisible) ACCENT else TEXT_MAIN)
        }

        val otaReady = compSt.otaMessage.startsWith("✓")
        view.findViewById<MaterialButton>(R.id.home_files_button)?.apply {
            if (HomeLook.brisa) isSelected = otaReady
            backgroundTintList = ColorStateList.valueOf(if (otaReady) ACCENT_DARK_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (otaReady) ACCENT else OUTLINE_STRONG)
        }

        // Cluster button: show ONLY when a 2nd display exists OR user enabled it in Settings
        val dm = requireContext().getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val hasSecondaryDisplay = runCatching { (dm?.displays?.size ?: 1) > 1 }.getOrDefault(false)
        val clusterEnabled = app.settings.clusterMapEnabled
        view.findViewById<MaterialButton>(R.id.cluster_toggle_button)?.apply {
            visibility = if (hasSecondaryDisplay || clusterEnabled) View.VISIBLE else View.GONE
            text = getString(if (clusterEnabled) R.string.qu_cluster_short_on else R.string.qu_cluster_short_off)
            if (HomeLook.brisa) isSelected = clusterEnabled
            backgroundTintList = ColorStateList.valueOf(if (clusterEnabled) ACCENT_DARK_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (clusterEnabled) ACCENT else OUTLINE_STRONG)
            setTextColor(if (clusterEnabled) ACCENT else TEXT_MAIN)
        }
        homeCustomizer?.afterRefresh()
        styleBrisa(view)
    }

    private fun activeAccent(): Int = if (activeProtocol == Protocol.CARPLAY) CP_ACCENT else ACCENT
    private fun activeDarkBg(): Int = if (activeProtocol == Protocol.CARPLAY) CP_DARK_BG else ACCENT_DARK_BG
    private fun activeOnAccent(): Int = if (activeProtocol == Protocol.CARPLAY) CP_ON_ACCENT else ON_ACCENT

    private fun updateProtocolTabs(view: View) {
        val aaTab = view.findViewById<MaterialButton>(R.id.proto_tab_aa)
        val cpTab = view.findViewById<MaterialButton>(R.id.proto_tab_cp)
        val isAa = activeProtocol == Protocol.ANDROID_AUTO

        aaTab?.apply {
            backgroundTintList = ColorStateList.valueOf(if (isAa) ACCENT_DARK_BG else Color.TRANSPARENT)
            strokeColor = ColorStateList.valueOf(if (isAa) ACCENT else Color.TRANSPARENT)
            setTextColor(if (isAa) ACCENT else TEXT_DIM)
            iconTint = ColorStateList.valueOf(if (isAa) ACCENT else TEXT_DIM)
        }
        cpTab?.apply {
            backgroundTintList = ColorStateList.valueOf(if (!isAa) CP_DARK_BG else Color.TRANSPARENT)
            strokeColor = ColorStateList.valueOf(if (!isAa) CP_ACCENT else Color.TRANSPARENT)
            setTextColor(if (!isAa) CP_ACCENT else TEXT_DIM)
        }

        // Distinct visual card atmosphere for Android Auto (Mint) vs Apple CarPlay (Sapphire Blue)
        val hero = view.findViewById<View>(R.id.hero_connection_card)
        if (HomeLook.brisa && hero != null) {
            com.headqlink.unit.look.BrisaHome.from(hero).scene(hero, isAa)
        } else if (HomeLook.companionStyle && hero != null) {
            if (hero.background !is CompanionScene) hero.background = CompanionScene(hero.context)
        } else hero?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(22).toFloat()
            setColor(if (isAa) HERO_AA_BG else HERO_CP_BG)
            setStroke(dp(2), if (isAa) HERO_AA_STROKE else HERO_CP_STROKE)
        }

        val fav = app.settings.homeStartupScreen
        view.findViewById<MaterialButton>(R.id.home_startup_pin_btn)?.apply {
            val isPinned = fav != "last"
            text = when (fav) {
                "aa" -> getString(R.string.qu_startup_pin_aa)
                "carplay" -> getString(R.string.qu_startup_pin_carplay)
                "car" -> getString(R.string.qu_startup_pin_car)
                else -> getString(R.string.qu_startup_pin_last)
            }
            if (HomeLook.brisa) isSelected = isPinned
            backgroundTintList = ColorStateList.valueOf(if (isPinned) AMBER_BG else SURFACE_HI)
            strokeColor = ColorStateList.valueOf(if (isPinned) AMBER else OUTLINE)
            setTextColor(if (isPinned) AMBER else TEXT_DIM)
        }
    }

    private fun showStartupScreenPicker(view: View) {
        val ctx = requireContext()
        val keys = listOf("last", "aa", "carplay", "car")
        val labels = arrayOf(
            getString(R.string.qu_startup_last),
            getString(R.string.qu_startup_aa),
            getString(R.string.qu_startup_carplay),
            getString(R.string.qu_startup_car),
        )
        val curIdx = keys.indexOf(app.settings.homeStartupScreen).coerceAtLeast(0)
        activeDialog?.dismiss()
        activeDialog = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(R.string.qu_startup_screen_title)
            .setSingleChoiceItems(labels, curIdx) { dlg, which ->
                val chosen = keys[which]
                app.settings.homeStartupScreen = chosen
                if (chosen == "aa" || chosen == "carplay") {
                    app.settings.lastHomeProtocol = chosen
                }
                app.settings.commit()
                if (chosen == "aa") activeProtocol = Protocol.ANDROID_AUTO
                if (chosen == "carplay") activeProtocol = Protocol.CARPLAY
                updateProtocolTabs(view)
                refreshAll(view)
                dlg.dismiss()
                if (!FavouriteStartupNotice.afterChosen(ctx, chosen)) {
                    Toast.makeText(
                        ctx,
                        getString(R.string.qu_startup_saved_toast, labels[which]),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun onPrimaryConnectTap(view: View) {
        if (activeProtocol == Protocol.CARPLAY) {
            if (CarPlayBackgroundSession.hasSession()) {
                openCarPlayHost()
                return
            }
            val wireless = currentTransportChoice() != TransportChoice.USB_ONLY
            if (wireless) {
                val missing = missingWirelessPermissions()
                if (missing.isNotEmpty()) {
                    wirelessPermissions.launch(missing)
                    return
                }
            }
            startCarPlayConnection(wireless = wireless)
        } else {
            if (app.commManager.isConnected) {
                openAaProjection()
                return
            }
            val wireless = currentTransportChoice() != TransportChoice.USB_ONLY
            if (wireless) {
                val missing = missingWirelessPermissions()
                if (missing.isNotEmpty()) {
                    wirelessPermissions.launch(missing)
                    return
                }
            }
            startPrimaryAaConnection()
        }
    }

    private fun startCarPlayConnection(
        wireless: Boolean,
        usbDevice: UsbDevice? = null,
    ) {
        val ctx = requireContext()
        val root = view ?: return
        val bootErr = runCatching { LeapCarPlayBootstrap.ensure(ctx) }.exceptionOrNull()
        if (bootErr != null) {
            Toast.makeText(ctx, getString(R.string.cp_setup_error), Toast.LENGTH_LONG).show()
            return
        }

        if (wireless && AirPlayPersistence.loadWirelessHotspotMode(ctx) == WirelessHotspotMode.MANUAL &&
            CarHotspotStatus.isEnabled(ctx) == false
        ) {
            activeDialog?.dismiss()
            activeDialog = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(R.string.cp_dlg_hotspot_off_title)
                .setMessage(getString(R.string.cp_dlg_hotspot_off_msg, sharedHotspotSsid()))
                .setPositiveButton(R.string.cp_dlg_hotspot_open_settings) { _, _ -> openCarHotspotSettings() }
                .setNeutralButton(R.string.cp_dlg_hotspot_connect_anyway) { _, _ -> launchCarPlayHostNow(root, wireless = true) }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }

        if (wireless && LeapCarPlayPreferences.phoneAddress(ctx) == null) {
            pendingCarPlayWireless = true
            showCarPlayPhonePicker()
            return
        }

        launchCarPlayHostNow(root, wireless = wireless, usbDevice = usbDevice)
    }

    private fun launchCarPlayHostNow(
        root: View,
        wireless: Boolean,
        usbDevice: UsbDevice? = null,
    ) {
        val ctx = requireContext()
        val targetName = if (usbDevice != null) {
            "iPhone (USB)"
        } else {
            LeapCarPlayPreferences.phoneName(ctx).ifBlank { "iPhone" }
        }
        stopConnectingUi()
        beginConnectingUi(
            view = root,
            targetName = targetName,
            protocol = "Apple CarPlay",
            transportLabel = getString(if (usbDevice != null || !wireless) R.string.core_transport_opening_cp_usb else R.string.core_transport_opening_cp),
        )

        carPlayLaunchJob?.cancel()
        carPlayLaunchJob = viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                AapService.releaseWirelessForHandoff(1200L)
            }
            if (!isAdded) return@launch
            AirPlayPersistence.saveWirelessEnabled(ctx, wireless)
            val openHost = {
                if (isAdded) {
                    stopConnectingUi()
                    openCarPlayHost(usbDevice)
                }
            }
            if (CarPlayBackgroundSession.hasSession()) {
                CarPlayBackgroundSession.stop { activity?.runOnUiThread { openHost() } }
            } else {
                openHost()
            }
        }
    }

    private fun openCarPlayHost(usbDevice: UsbDevice? = null) {
        val ctx = requireContext()
        val intent = if (usbDevice != null) {
            Intent(UsbManager.ACTION_USB_DEVICE_ATTACHED).apply {
                setClass(ctx, CarPlayHostActivity::class.java)
                putExtra(UsbManager.EXTRA_DEVICE, usbDevice)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
        } else {
            Intent(ctx, CarPlayHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        startActivity(intent)
    }

    private fun showCarPlayPhonePicker() {
        val ctx = requireContext()
        val missing = missingWirelessPermissions()
        if (missing.isNotEmpty()) {
            wirelessPermissions.launch(missing)
            return
        }
        val adapter = BluetoothHelper.getBluetoothAdapter(ctx)
        if (adapter == null || !adapter.isEnabled) {
            activeDialog?.dismiss()
            activeDialog = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(R.string.cp_dlg_bt_on_title)
                .setMessage(R.string.cp_dlg_bt_on_msg)
                .setPositiveButton(R.string.cp_dlg_open_bt) { _, _ -> openBluetoothSettings() }
                .setNegativeButton(R.string.cp_btn_later, null)
                .show()
            return
        }
        val savedAddr = LeapCarPlayPreferences.phoneAddress(ctx)
        val devices = loadBondedDevicesSorted(forCarPlay = true, savedCpAddr = savedAddr)
        if (devices.isEmpty()) {
            activeDialog?.dismiss()
            activeDialog = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
                .setTitle(R.string.cp_dlg_pair_title)
                .setMessage(R.string.cp_dlg_pair_msg)
                .setPositiveButton(R.string.cp_dlg_open_bt) { _, _ -> openBluetoothSettings() }
                .setNegativeButton(R.string.cp_btn_got_it, null)
                .show()
            return
        }
        val items = devices.mapIndexed { idx, dev ->
            PhonePickerDialog.PhoneItem(
                name = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "iPhone",
                address = dev.address,
                highlighted = if (savedAddr != null) dev.address == savedAddr else idx == 0,
                device = dev,
            )
        }
        activeDialog?.dismiss()
        activeDialog = PhonePickerDialog.show(
            context = ctx,
            title = getString(R.string.cp_picker_title),
            subtitle = getString(R.string.cp_picker_sub),
            items = items,
            pairButtonText = getString(R.string.cp_picker_pair),
            cancelButtonText = getString(R.string.cp_btn_cancel),
            onSelect = { index, _ ->
                val dev = devices[index]
                LeapCarPlayPreferences.savePhone(ctx, dev.address, runCatching { dev.name }.getOrNull() ?: "iPhone")
                val shouldStart = pendingCarPlayWireless
                pendingCarPlayWireless = false
                view?.let { refreshAll(it) }
                if (shouldStart) view?.let { launchCarPlayHostNow(it, wireless = true) }
            },
            onPairNew = { openBluetoothSettings() },
            onCancel = { pendingCarPlayWireless = false },
        )
    }

    private fun confirmCarPlayWifiReset() {
        val ctx = requireContext()
        activeDialog?.dismiss()
        activeDialog = MaterialAlertDialogBuilder(ctx, R.style.DarkAlertDialog)
            .setTitle(R.string.cp_dlg_reset_confirm_title)
            .setMessage(R.string.cp_dlg_reset_confirm_msg)
            .setPositiveButton(R.string.cp_dlg_reset_confirm_ok) { _, _ ->
                CarPlayBackgroundSession.stop {
                    activity?.runOnUiThread {
                        if (!isAdded) return@runOnUiThread
                        viewLifecycleOwner.lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                AapService.releaseWirelessForHandoff(1200L)
                            }
                            if (isAdded) resetCarPlayP2pGroup()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun resetCarPlayP2pGroup() {
        val ctx = requireContext()
        val manager = ctx.getSystemService(WifiP2pManager::class.java)
        if (manager == null) {
            Toast.makeText(ctx, getString(R.string.cp_toast_no_p2p), Toast.LENGTH_LONG).show()
            return
        }
        val channel = manager.initialize(ctx, ctx.mainLooper, null)
        val mainHandler = android.os.Handler(ctx.mainLooper)
        val clearRecordedP2pOwnership = {
            ctx.getSharedPreferences("p2p_ownership", Context.MODE_PRIVATE)
                .edit().remove("network_name").apply()
            ctx.getSharedPreferences("carplay_wifi_p2p", Context.MODE_PRIVATE)
                .edit().remove("owned_ssid").apply()
        }
        try {
            manager.requestGroupInfo(channel) { group ->
                if (group == null) {
                    channel.close()
                    clearRecordedP2pOwnership()
                    startCarPlayConnection(wireless = true)
                    return@requestGroupInfo
                }
                manager.removeGroup(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        val deadline = SystemClock.elapsedRealtime() + 4000L
                        fun waitUntilRemoved() {
                            if (!isAdded) {
                                channel.close()
                                return
                            }
                            try {
                                manager.requestGroupInfo(channel) { remaining ->
                                    when {
                                        remaining == null -> {
                                            channel.close()
                                            clearRecordedP2pOwnership()
                                            if (isAdded) {
                                                Toast.makeText(ctx, getString(R.string.qu_home_reset_wifi_toast), Toast.LENGTH_SHORT).show()
                                                startCarPlayConnection(wireless = true)
                                            }
                                        }
                                        SystemClock.elapsedRealtime() >= deadline -> {
                                            channel.close()
                                            if (isAdded) {
                                                Toast.makeText(ctx, getString(R.string.cp_toast_p2p_busy), Toast.LENGTH_LONG).show()
                                            }
                                        }
                                        else -> mainHandler.postDelayed({ waitUntilRemoved() }, 200L)
                                    }
                                }
                            } catch (_: SecurityException) {
                                channel.close()
                                if (isAdded) {
                                    Toast.makeText(ctx, getString(R.string.core_toast_location_p2p), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                        waitUntilRemoved()
                    }
                    override fun onFailure(reason: Int) {
                        channel.close()
                        Toast.makeText(ctx, getString(R.string.cp_toast_p2p_fail), Toast.LENGTH_LONG).show()
                    }
                })
            }
        } catch (_: SecurityException) {
            channel.close()
            Toast.makeText(ctx, getString(R.string.core_toast_location_p2p), Toast.LENGTH_LONG).show()
        }
    }

    private fun findConnectedUsbPhone(): Pair<UsbDevice, Boolean>? {
        val usbManager = context?.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return null
        val devices = runCatching { usbManager.deviceList.values }.getOrDefault(emptyList())
        devices.firstOrNull { UsbDeviceCompat.isInAccessoryMode(it) }?.let { return it to false }
        devices.firstOrNull { UsbDeviceCompat.isAndroidDevice(it) }?.let { return it to false }
        devices.firstOrNull { UsbDeviceCompat.isAppleDevice(it) }?.let { return it to true }
        return null
    }

    private fun shortUsbDeviceLabel(device: UsbDevice, isApple: Boolean): String {
        if (isApple) return "iPhone"
        if (UsbDeviceCompat.isInAccessoryMode(device)) return "Android Auto"
        val label = listOfNotNull(
            device.manufacturerName?.trim()?.takeIf { it.isNotBlank() },
            device.productName?.trim()?.takeIf { it.isNotBlank() },
        ).joinToString(" ").trim()
        return label.takeIf { it.isNotBlank() }?.take(22) ?: getString(R.string.core_usb_android_fallback)
    }

    private fun handleUsbConnectTap(view: View) {
        if (app.commManager.isConnected && !app.commManager.isWirelessSession) {
            openAaProjection()
            return
        }
        if (app.commManager.isConnected && app.commManager.isWirelessSession) {
            showUsbSwitchDialog(getString(R.string.core_btn_usb_cable))
            return
        }
        app.settings.usbModeEnabled = true
        app.settings.listenForUsbDevices = true
        Settings.setUsbAttachedActivityEnabled(requireContext(), true)

        val usbPhone = findConnectedUsbPhone()
        if (usbPhone != null && usbPhone.second) {
            activeProtocol = Protocol.CARPLAY
            startCarPlayConnection(wireless = false, usbDevice = usbPhone.first)
            return
        }

        stopCarPlayForAndroidAuto()
        if (usbPhone == null) {
            ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                action = AapService.ACTION_CHECK_USB
            })
            Toast.makeText(requireContext(), getString(R.string.core_toast_plug_usb), Toast.LENGTH_LONG).show()
            refreshAll(view)
            return
        }

        val label = shortUsbDeviceLabel(usbPhone.first, isApple = false)
        beginConnectingUi(
            view = view,
            targetName = label,
            protocol = "Android Auto",
            transportLabel = getString(R.string.core_transport_connecting_usb),
        )
        ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
            action = AapService.ACTION_CHECK_USB
        })
    }

    private fun stopCarPlayForAndroidAuto() {
        val ctx = context ?: return
        runCatching { CarPlayBackgroundSession.stop() }
        runCatching { ctx.stopService(Intent(ctx, LeapCarPlaySessionService::class.java)) }
        runCatching { ctx.stopService(Intent(ctx, CarPlayVpnService::class.java)) }
    }

    private fun currentTransportConnectingLabel(): String = when (currentTransportChoice()) {
        TransportChoice.WIFI_P2P -> getString(R.string.core_transport_connecting_wifi)
        TransportChoice.CAR_HOTSPOT -> getString(R.string.core_transport_connecting_hotspot)
        TransportChoice.USB_ONLY -> getString(R.string.core_transport_connecting_usb)
    }

    private fun beginConnectingUi(
        view: View,
        targetName: String,
        protocol: String,
        transportLabel: String,
    ) {
        manualConnectingActive = true
        connectingStartElapsedMs = SystemClock.elapsedRealtime()
        connectingTargetName = targetName
        connectingProtocol = protocol
        connectingTransportLabel = transportLabel
        refreshHeroState(view)

        connectingTickJob?.cancel()
        connectingTickJob = viewLifecycleOwner.lifecycleScope.launch {
            while (manualConnectingActive && isAdded) {
                refreshHeroState(view)
                delay(1000L)
            }
        }
    }

    private fun stopConnectingUi() {
        manualConnectingActive = false
        connectingTickJob?.cancel()
        connectingTickJob = null
        carPlayLaunchJob?.cancel()
        carPlayLaunchJob = null
    }

    private fun cancelCurrentConnectionAttempt(view: View) {
        stopConnectingUi()
        if (AapService.isServiceRunning()) {
            runCatching {
                requireContext().startService(Intent(requireContext(), AapService::class.java).apply {
                    action = AapService.ACTION_STOP_WIRELESS
                })
            }
        }
        refreshHeroState(view)
    }

    private fun styleBrisa(view: View) {
        if (HomeLook.brisa) com.headqlink.unit.look.BrisaHome.from(view).style(view, activeProtocol != Protocol.CARPLAY)
    }

    private fun refreshHeroState(view: View) {
        bindHeroState(view)
        styleBrisa(view)
    }

    private fun bindHeroState(view: View) {
        val pill = view.findViewById<TextView>(R.id.hero_status_pill)
        val badge = view.findViewById<TextView>(R.id.hero_transport_badge)
        val resetWifiBtn = view.findViewById<View>(R.id.hero_reset_wifi_btn)
        val title = view.findViewById<TextView>(R.id.connection_status)
        val sub = view.findViewById<TextView>(R.id.hero_subtitle_text)
        val primaryBtn = view.findViewById<MaterialButton>(R.id.wifi_button)
        val usbBtn = view.findViewById<MaterialButton>(R.id.usb_button)
        val cancelBtn = view.findViewById<MaterialButton>(R.id.hero_cancel_button)
        val ring = view.findViewById<ConnectionRingView>(R.id.connection_ring_view)

        val choice = currentTransportChoice()
        val usbPhone = findConnectedUsbPhone()
        val channelInfo = AapService.wifiDirectChannelInfo.value

        val accent = activeAccent()
        resetWifiBtn?.visibility = if (choice == TransportChoice.WIFI_P2P && !manualConnectingActive) View.VISIBLE else View.GONE
        (resetWifiBtn as? MaterialButton)?.iconTint = ColorStateList.valueOf(accent)
        ring?.accentColor = if (HomeLook.brisa) com.headqlink.unit.look.BrisaHome.from(view).accent else accent
        ring?.let { r ->
            // The ring sits on the home screen: its lettering and surfaces follow the home look.
            val look = com.headqlink.unit.look.HomeLook
            val fonts = com.headqlink.unit.look.QFonts
            r.neutral = look.neutral
            r.lightCaption = HomeLook.brisa && !com.headqlink.unit.look.BrisaHome.dark(view.resources.configuration.uiMode)
            r.garage = look.companionStyle || look.brisa
            // Once, before any resizing: the size the layout gives it is the one it was drawn for.
            if (r.designSizeDp == 0f) (r.layoutParams?.width ?: 0).takeIf { it > 0 }?.let { r.designSizeDp = it / resources.displayMetrics.density }
            r.setTypefaces(
                fonts.typeface(r.context, look.fontId, true) ?: android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD),
                fonts.typeface(r.context, look.fontId, false) ?: android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL),
            )
        }

        if (activeProtocol == Protocol.CARPLAY) {
            val cpRunning = CarPlayBackgroundSession.hasSession()
            val cpActive = CarPlayBackgroundSession.active
            val savedAddr = LeapCarPlayPreferences.phoneAddress(requireContext())
            val savedName = if (savedAddr != null) LeapCarPlayPreferences.phoneName(requireContext()) else null
            val appleUsb = usbPhone?.takeIf { it.second }?.first

            primaryBtn?.setIconResource(R.drawable.ic_carplay)
            primaryBtn?.iconTint = null
            primaryBtn?.backgroundTintList = ColorStateList.valueOf(CP_ACCENT)
            primaryBtn?.setTextColor(CP_ON_ACCENT)

            when {
                cpActive -> {
                    pill?.setTextColor(OK_GREEN)
                    pill?.text = getString(R.string.core_status_connected)
                    badge?.setTextColor(OK_GREEN)
                    badge?.text = when (choice) {
                        TransportChoice.CAR_HOTSPOT -> getString(R.string.cp_badge_hotspot_active)
                        TransportChoice.WIFI_P2P -> getString(R.string.cp_badge_p2p_active)
                        TransportChoice.USB_ONLY -> getString(R.string.cp_badge_usb_active)
                    }
                    title?.text = if (savedName != null) getString(R.string.cp_hero_title_connected_to, savedName)
                        else getString(R.string.cp_hero_title_connected)
                    sub?.text = getString(R.string.cp_hero_sub_connected)
                    primaryBtn?.visibility = View.VISIBLE
                    primaryBtn?.text = getString(R.string.cp_btn_open)
                    usbBtn?.visibility = View.GONE
                    cancelBtn?.visibility = View.VISIBLE
                    cancelBtn?.text = getString(R.string.cp_btn_disconnect)

                    ring?.state = ConnectionRingView.State.CONNECTED
                    ring?.protocolTitle = "Apple CarPlay"
                    ring?.subtitleText = getString(R.string.core_ring_projecting)
                }
                cpRunning || manualConnectingActive -> {
                    val elapsed = ((SystemClock.elapsedRealtime() - connectingStartElapsedMs) / 1000L).toInt().coerceAtLeast(0)
                    pill?.setTextColor(CP_ACCENT)
                    pill?.text = getString(R.string.core_status_connecting)
                    badge?.setTextColor(CP_ACCENT)
                    badge?.text = when (choice) {
                        TransportChoice.CAR_HOTSPOT -> getString(R.string.cp_badge_conn_hotspot)
                        TransportChoice.WIFI_P2P -> getString(R.string.cp_badge_conn_p2p)
                        TransportChoice.USB_ONLY -> getString(R.string.cp_badge_conn_usb)
                    }
                    title?.text = getString(R.string.cp_hero_title_connecting, savedName ?: "iPhone")
                    sub?.text = getString(R.string.cp_hero_sub_connecting)
                    primaryBtn?.visibility = if (cpRunning) View.VISIBLE else View.GONE
                    primaryBtn?.text = getString(R.string.cp_btn_open)
                    usbBtn?.visibility = View.GONE
                    cancelBtn?.visibility = View.VISIBLE
                    cancelBtn?.text = getString(R.string.core_btn_cancel_conn)

                    ring?.state = ConnectionRingView.State.CONNECTING
                    ring?.elapsedSeconds = elapsed
                    ring?.activeStep = if (elapsed < 3) 1 else if (elapsed < 7) 2 else 3
                    ring?.protocolTitle = "Apple CarPlay"
                    ring?.subtitleText = getString(if (elapsed < 4) R.string.core_ring_negotiating else R.string.cp_ring_waiting_iphone)
                }
                else -> {
                    pill?.setTextColor(CP_ACCENT)
                    pill?.text = getString(R.string.core_status_ready)
                    badge?.setTextColor(if (appleUsb != null) CP_ACCENT else TEXT_MAIN)
                    badge?.text = when {
                        appleUsb != null -> getString(R.string.cp_badge_usb_detected)
                        choice == TransportChoice.CAR_HOTSPOT -> getString(R.string.cp_badge_hotspot)
                        choice == TransportChoice.USB_ONLY -> getString(R.string.core_badge_usb_ready)
                        else -> getString(R.string.cp_badge_p2p)
                    }
                    title?.text = if (savedName != null) getString(R.string.cp_hero_title_ready_for, savedName)
                        else getString(R.string.cp_hero_title_idle)
                    sub?.text = when {
                        appleUsb != null -> getString(R.string.cp_hero_sub_usb)
                        savedName != null -> getString(R.string.cp_hero_sub_ready_named)
                        else -> getString(R.string.cp_hero_sub_idle)
                    }
                    primaryBtn?.visibility = View.VISIBLE
                    primaryBtn?.text = getString(if (choice == TransportChoice.USB_ONLY) R.string.core_btn_usb_carplay else R.string.cp_btn_connect)
                    val showUsb = choice != TransportChoice.USB_ONLY
                    usbBtn?.visibility = if (showUsb) View.VISIBLE else View.GONE
                    styleSecondaryUsbButton(usbBtn, detected = appleUsb != null, isApple = true)
                    cancelBtn?.visibility = View.GONE

                    ring?.state = ConnectionRingView.State.IDLE
                    ring?.protocolTitle = if (appleUsb != null) getString(R.string.core_btn_usb_carplay) else "Apple CarPlay"
                    ring?.subtitleText = getString(if (appleUsb != null) R.string.cp_ring_iphone_ready else R.string.core_ring_tap_connect)
                }
            }
            return
        }

        // ANDROID AUTO HERO STATE
        val s = app.settings
        primaryBtn?.setIconResource(R.drawable.ic_android_auto)
        primaryBtn?.iconTint = ColorStateList.valueOf(ON_ACCENT)
        primaryBtn?.backgroundTintList = ColorStateList.valueOf(ACCENT)
        primaryBtn?.setTextColor(ON_ACCENT)

        when {
            app.commManager.isConnected -> {
                val devName = s.autoStartBluetoothDeviceName.takeIf { it.isNotBlank() } ?: getString(R.string.core_your_phone)
                pill?.setTextColor(OK_GREEN)
                pill?.text = getString(R.string.core_status_connected)
                badge?.setTextColor(OK_GREEN)
                badge?.text = if (app.commManager.isWirelessSession) {
                    if (choice == TransportChoice.CAR_HOTSPOT) getString(R.string.core_badge_hotspot_connected)
                    else channelInfo ?: getString(R.string.core_badge_wifi5g_connected)
                } else {
                    getString(R.string.core_badge_usb_connected)
                }
                // The generic "your phone" needs its own sentence: "a o seu" / "mit dein" / "a il tuo" are wrong.
                title?.text = if (s.autoStartBluetoothDeviceName.isBlank()) getString(R.string.core_hero_title_connected_generic)
                    else getString(R.string.core_hero_title_connected, devName)
                sub?.text = getString(R.string.core_hero_sub_connected)
                primaryBtn?.visibility = View.VISIBLE
                primaryBtn?.text = getString(R.string.da_open)
                usbBtn?.visibility = View.GONE
                cancelBtn?.visibility = View.VISIBLE
                cancelBtn?.text = getString(R.string.cp_btn_disconnect)

                ring?.state = ConnectionRingView.State.CONNECTED
                ring?.protocolTitle = "Android Auto"
                ring?.subtitleText = getString(R.string.core_ring_projecting)
            }
            manualConnectingActive -> {
                val elapsedSec = ((SystemClock.elapsedRealtime() - connectingStartElapsedMs) / 1000L).toInt().coerceAtLeast(0)
                if (elapsedSec > 35) {
                    stopConnectingUi()
                    refreshHeroState(view)
                    return
                }
                pill?.setTextColor(ACCENT)
                pill?.text = getString(R.string.core_status_connecting)
                val liveStatus = AapService.wirelessStatusText.value
                badge?.setTextColor(ACCENT)
                badge?.text = channelInfo ?: connectingTransportLabel
                val genericTarget = connectingTargetName == getString(R.string.core_your_android_phone) ||
                    connectingTargetName == getString(R.string.core_your_phone)
                title?.text = if (genericTarget) getString(R.string.core_hero_title_connecting_generic)
                    else getString(R.string.core_hero_title_connecting, connectingTargetName)
                sub?.text = liveStatus ?: getString(R.string.core_hero_sub_connecting)
                primaryBtn?.visibility = View.GONE
                usbBtn?.visibility = View.GONE
                cancelBtn?.visibility = View.VISIBLE
                cancelBtn?.text = getString(R.string.core_btn_cancel_conn)

                ring?.state = ConnectionRingView.State.CONNECTING
                ring?.elapsedSeconds = elapsedSec
                ring?.protocolTitle = connectingProtocol
                ring?.activeStep = if (elapsedSec < 3) 1 else if (elapsedSec < 7) 2 else 3
                val credsText = getString(R.string.core_live_creds_sent)
                val btNegText = getString(R.string.core_live_bt_negotiating)
                ring?.subtitleText = when {
                    liveStatus == credsText -> getString(R.string.core_ring_opening_session)
                    liveStatus == btNegText -> getString(R.string.core_ring_negotiating_wifi)
                    elapsedSec < 3 -> getString(R.string.core_ring_negotiating)
                    elapsedSec < 8 -> getString(R.string.core_ring_waiting_phone)
                    else -> getString(R.string.core_ring_opening_session)
                }
            }
            else -> {
                val liveStatus = AapService.wirelessStatusText.value
                pill?.setTextColor(ACCENT)
                pill?.text = getString(R.string.core_status_ready)
                badge?.setTextColor(if (usbPhone != null) ACCENT else TEXT_MAIN)
                badge?.text = when {
                    usbPhone != null -> getString(R.string.core_badge_usb_detected, shortUsbDeviceLabel(usbPhone.first, usbPhone.second))
                    choice == TransportChoice.WIFI_P2P && !channelInfo.isNullOrBlank() -> "5 GHz · $channelInfo"
                    choice == TransportChoice.WIFI_P2P -> getString(R.string.core_badge_wifi5g_ready)
                    choice == TransportChoice.CAR_HOTSPOT -> getString(R.string.core_badge_hotspot_ready)
                    else -> getString(R.string.core_badge_usb_ready)
                }
                title?.text = getString(R.string.core_hero_title_idle)
                sub?.text = when {
                    usbPhone != null && usbPhone.second -> getString(R.string.core_hero_sub_usb_iphone)
                    usbPhone != null -> getString(R.string.core_hero_sub_usb_android, shortUsbDeviceLabel(usbPhone.first, false))
                    choice == TransportChoice.WIFI_P2P && !liveStatus.isNullOrBlank() -> liveStatus
                    else -> getString(R.string.core_hero_sub_idle)
                }
                primaryBtn?.visibility = View.VISIBLE
                primaryBtn?.text = getString(
                    if (choice == TransportChoice.USB_ONLY) R.string.core_btn_connect_usb_primary else R.string.core_btn_connect_aa
                )
                // Contextual USB button: show ONLY if a USB phone is physically attached (or if wireless is on and USB detected)
                usbBtn?.visibility = if (usbPhone != null && choice != TransportChoice.USB_ONLY) View.VISIBLE else View.GONE
                if (usbPhone != null) {
                    styleSecondaryUsbButton(usbBtn, detected = true, isApple = usbPhone.second)
                }
                cancelBtn?.visibility = View.GONE

                ring?.state = ConnectionRingView.State.IDLE
                ring?.protocolTitle = when {
                    usbPhone != null -> getString(if (usbPhone.second) R.string.core_btn_usb_carplay else R.string.core_btn_usb_cable)
                    choice == TransportChoice.WIFI_P2P -> "Android Auto"
                    choice == TransportChoice.CAR_HOTSPOT -> getString(R.string.qu_home_mode_hotspot)
                    else -> getString(R.string.core_btn_usb_cable)
                }
                ring?.subtitleText = getString(
                    if (usbPhone != null) R.string.core_ring_usb_ready else R.string.core_ring_tap_connect
                )
            }
        }
    }

    private fun styleSecondaryUsbButton(btn: MaterialButton?, detected: Boolean, isApple: Boolean) {
        btn ?: return
        val accent = if (isApple || activeProtocol == Protocol.CARPLAY) CP_ACCENT else ACCENT
        val darkBg = if (isApple || activeProtocol == Protocol.CARPLAY) CP_DARK_BG else ACCENT_DARK_BG
        btn.iconTint = ColorStateList.valueOf(accent)
        if (detected) {
            btn.text = getString(if (isApple) R.string.core_btn_usb_carplay else R.string.core_btn_usb_connect)
            btn.backgroundTintList = ColorStateList.valueOf(darkBg)
            btn.strokeColor = ColorStateList.valueOf(accent)
            btn.setTextColor(accent)
        } else {
            btn.text = getString(R.string.core_btn_usb_cable)
            btn.backgroundTintList = ColorStateList.valueOf(SURFACE_TOP)
            btn.strokeColor = ColorStateList.valueOf(OUTLINE_STRONG)
            btn.setTextColor(TEXT_MAIN)
        }
    }

    private fun updateConnectionModeButtons(view: View) {
        val choice = currentTransportChoice()
        val accent = activeAccent()
        val darkBg = activeDarkBg()
        val wm = requireContext().applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiEnabled = wm?.isWifiEnabled == true
        val coexWarning = AapService.wifiCoexistenceWarning.value
        val carHotspotOff = choice == TransportChoice.CAR_HOTSPOT && CarHotspotStatus.isEnabled(requireContext()) == false

        val banner = view.findViewById<View>(R.id.wifi_conflict_banner)
        val bannerText = view.findViewById<TextView>(R.id.wifi_conflict_text)
        val bannerAction = view.findViewById<MaterialButton>(R.id.wifi_conflict_action)
        when {
            choice == TransportChoice.WIFI_P2P && !wifiEnabled -> {
                banner?.visibility = View.VISIBLE
                bannerText?.text = getString(R.string.core_wifi_off_banner)
                bannerAction?.visibility = View.VISIBLE
                bannerAction?.text = getString(R.string.core_wifi_turn_on)
            }
            carHotspotOff -> {
                banner?.visibility = View.VISIBLE
                bannerText?.text = getString(R.string.cp_hotspot_off_banner, sharedHotspotSsid())
                bannerAction?.visibility = View.VISIBLE
                bannerAction?.text = getString(R.string.cp_hotspot_open_btn)
            }
            choice == TransportChoice.WIFI_P2P && !coexWarning.isNullOrBlank() -> {
                banner?.visibility = View.VISIBLE
                bannerText?.text = getString(R.string.qu_home_coex_warn)
                bannerAction?.visibility = View.GONE
            }
            else -> {
                banner?.visibility = View.GONE
            }
        }

        fun styleTransportPill(btn: MaterialButton?, active: Boolean, label: String) {
            btn ?: return
            btn.text = if (active && !HomeLook.companionStyle && !HomeLook.brisa) "●  $label" else label
            btn.isSelected = active
            if (active) {
                btn.backgroundTintList = ColorStateList.valueOf(darkBg)
                btn.setTextColor(accent)
                btn.strokeColor = ColorStateList.valueOf(accent)
                btn.strokeWidth = dp(2)
            } else {
                btn.backgroundTintList = ColorStateList.valueOf(SURFACE_HI)
                btn.setTextColor(TEXT_DIM)
                btn.strokeColor = ColorStateList.valueOf(OUTLINE)
                btn.strokeWidth = dp(1)
            }
        }

        styleTransportPill(
            view.findViewById(R.id.mode_btn_wifi_direct),
            choice == TransportChoice.WIFI_P2P,
            getString(R.string.qu_home_mode_p2p),
        )
        val hotspotTitle = if (choice == TransportChoice.CAR_HOTSPOT && sharedHotspotSsid().isNotBlank()) {
            "${getString(R.string.qu_home_mode_hotspot)} · ${sharedHotspotSsid().take(12)}"
        } else {
            getString(R.string.qu_home_mode_hotspot)
        }
        styleTransportPill(
            view.findViewById(R.id.mode_btn_hotspot),
            choice == TransportChoice.CAR_HOTSPOT,
            hotspotTitle,
        )
        styleTransportPill(
            view.findViewById(R.id.mode_btn_usb),
            choice == TransportChoice.USB_ONLY,
            getString(R.string.qu_home_mode_usb_only),
        )

        val explanation = when (choice) {
            TransportChoice.WIFI_P2P -> "${getString(R.string.qu_home_mode_p2p)} · ${getString(R.string.qu_home_mode_p2p_sub)} · ${getString(R.string.qu_home_usb_always_ready)}"
            TransportChoice.CAR_HOTSPOT -> "${getString(R.string.qu_home_mode_hotspot)} (${sharedHotspotSsid().ifBlank { "—" }}) · ${getString(R.string.qu_home_usb_always_ready)}"
            TransportChoice.USB_ONLY -> "${getString(R.string.qu_home_mode_usb_only)} · ${getString(R.string.qu_home_mode_usb_only_sub)}"
        }
        view.findViewById<TextView>(R.id.mode_active_explanation)?.text = explanation
    }

    private fun loadBondedDevicesSorted(forCarPlay: Boolean, savedCpAddr: String?): List<BluetoothDevice> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        return runCatching {
            val adapter = BluetoothHelper.getBluetoothAdapter(requireContext())
            if (adapter != null && adapter.isEnabled) {
                val list = adapter.bondedDevices.orEmpty()
                if (forCarPlay) {
                    list.sortedWith(
                        compareByDescending<BluetoothDevice> { savedCpAddr != null && it.address == savedCpAddr }
                            .thenByDescending { (it.name ?: "").contains("iPhone", ignoreCase = true) }
                            .thenBy { it.name ?: it.address }
                    )
                } else {
                    val savedAa = app.settings.autoStartBluetoothDeviceName
                    list.sortedWith(
                        compareByDescending<BluetoothDevice> { savedAa.isNotBlank() && it.name == savedAa }
                            .thenBy { (it.name ?: "").contains("iPhone", ignoreCase = true) }
                            .thenBy { it.name ?: it.address }
                    )
                }
            } else emptyList()
        }.getOrDefault(emptyList())
    }

    /**
     * Before 0.6.71 connecting without a paired phone saved the "your Android phone" placeholder as the phone name,
     * in whatever language the app had then. Drop it in any of its translations so no screen shows it as a name.
     */
    private fun clearPlaceholderPhoneName() {
        val saved = app.settings.autoStartBluetoothDeviceName
        if (saved.isBlank()) return
        val ctx = context ?: return
        val placeholders = PLACEHOLDER_NAME_LOCALES.map { tag ->
            val cfg = Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(tag)) }
            ctx.createConfigurationContext(cfg).getString(R.string.core_your_android_phone)
        }
        if (saved in placeholders) app.settings.autoStartBluetoothDeviceName = ""
    }

    private fun rebuildRecentDevicesRow(view: View) {
        bindDevices(view)
        styleBrisa(view)
    }

    private fun bindDevices(view: View) {
        val container = view.findViewById<LinearLayout>(R.id.recent_devices_container) ?: return
        container.removeAllViews()
        val isVertical = container.orientation == LinearLayout.VERTICAL
        val isCp = activeProtocol == Protocol.CARPLAY

        view.findViewById<TextView>(R.id.paired_section_header)?.apply {
            text = getString(if (isCp) R.string.cp_paired_header else R.string.core_paired_header)
            setTextColor(activeAccent())
        }

        // Older builds could save the "your Android phone" placeholder as a name: show the generic title instead.
        val savedAaName = app.settings.autoStartBluetoothDeviceName
            .takeIf { it.isNotBlank() && it != getString(R.string.core_your_android_phone) }
        val savedCpAddr = LeapCarPlayPreferences.phoneAddress(requireContext())
        val bonded = loadBondedDevicesSorted(forCarPlay = isCp, savedCpAddr = savedCpAddr)

        if (bonded.isNotEmpty()) {
            bonded.take(3).forEachIndexed { index, dev ->
                val name = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: dev.address
                val looksIphone = name.contains("iPhone", ignoreCase = true) || name.contains("Apple", ignoreCase = true)
                val targetIsCp = isCp || looksIphone
                val highlighted = if (isCp) {
                    if (savedCpAddr != null) dev.address == savedCpAddr else index == 0
                } else {
                    name == savedAaName || (savedAaName == null && index == 0)
                }
                val subtitle = if (targetIsCp) {
                    getString(if (highlighted && isCp) R.string.cp_paired_selected else R.string.cp_paired_iphone)
                } else {
                    getString(R.string.core_paired_sub_aa)
                }
                container.addView(
                    createRecentDeviceCard(
                        iconRes = if (targetIsCp) R.drawable.ic_carplay else R.drawable.ic_android_auto,
                        tintIcon = !targetIsCp,
                        title = name,
                        subtitle = subtitle,
                        highlighted = highlighted,
                        vertical = isVertical,
                        cardAccent = if (targetIsCp) CP_ACCENT else ACCENT,
                        cardDarkBg = if (targetIsCp) CP_DARK_BG else ACCENT_DARK_BG,
                        photoAddress = dev.address,
                        onLongClick = { showDriverPhotoMenu(dev.address, name) },
                        onClick = {
                            if (targetIsCp) {
                                activeProtocol = Protocol.CARPLAY
                                app.settings.lastHomeProtocol = "carplay"
                                LeapCarPlayPreferences.savePhone(requireContext(), dev.address, name)
                                refreshAll(view)
                                startCarPlayConnection(wireless = currentTransportChoice() != TransportChoice.USB_ONLY)
                            } else {
                                activeProtocol = Protocol.ANDROID_AUTO
                                app.settings.lastHomeProtocol = "aa"
                                connectToBondedAndroid(view, dev, name)
                            }
                        },
                    )
                )
            }
        } else {
            if (isCp) {
                val savedCpName = savedCpAddr?.let { LeapCarPlayPreferences.phoneName(requireContext()) }
                container.addView(
                    createRecentDeviceCard(
                        iconRes = R.drawable.ic_carplay,
                        tintIcon = false,
                        title = savedCpName ?: getString(R.string.cp_paired_choose),
                        subtitle = getString(R.string.cp_paired_choose_sub),
                        highlighted = true,
                        vertical = isVertical,
                        cardAccent = CP_ACCENT,
                        cardDarkBg = CP_DARK_BG,
                        onClick = { showCarPlayPhonePicker() },
                    )
                )
                container.addView(
                    createRecentDeviceCard(
                        iconRes = R.drawable.ic_usb_white,
                        tintIcon = true,
                        title = getString(R.string.cp_paired_usb_title),
                        subtitle = getString(R.string.cp_paired_usb_sub),
                        highlighted = findConnectedUsbPhone()?.second == true,
                        vertical = isVertical,
                        cardAccent = CP_ACCENT,
                        cardDarkBg = CP_DARK_BG,
                        onClick = { startCarPlayConnection(wireless = false, usbDevice = findConnectedUsbPhone()?.takeIf { it.second }?.first) },
                    )
                )
            } else {
                container.addView(
                    createRecentDeviceCard(
                        iconRes = R.drawable.ic_android_auto,
                        tintIcon = true,
                        title = savedAaName ?: getString(R.string.core_paired_fallback_android),
                        subtitle = getString(R.string.core_paired_fallback_aa_sub),
                        highlighted = true,
                        vertical = isVertical,
                        cardAccent = ACCENT,
                        cardDarkBg = ACCENT_DARK_BG,
                        onClick = { onPrimaryConnectTap(view) },
                    )
                )
                container.addView(
                    createRecentDeviceCard(
                        iconRes = R.drawable.ic_carplay,
                        tintIcon = false,
                        title = "iPhone (CarPlay)",
                        subtitle = getString(R.string.core_paired_fallback_cp_sub),
                        highlighted = false,
                        vertical = isVertical,
                        cardAccent = CP_ACCENT,
                        cardDarkBg = CP_DARK_BG,
                        onClick = { selectProtocol(Protocol.CARPLAY, view) },
                    )
                )
            }
        }

        container.addView(
            createRecentDeviceCard(
                iconRes = null,
                tintIcon = true,
                title = getString(if (isCp) R.string.cp_paired_add_title else R.string.core_paired_add_title),
                subtitle = getString(if (isCp) R.string.cp_paired_add_sub else R.string.core_paired_add_sub),
                highlighted = false,
                lastCard = true,
                vertical = isVertical,
                cardAccent = activeAccent(),
                cardDarkBg = activeDarkBg(),
                onClick = { if (isCp && bonded.isNotEmpty()) showCarPlayPhonePicker() else openBluetoothSettings() },
            )
        )
    }

    private fun createRecentDeviceCard(
        iconRes: Int?,
        tintIcon: Boolean,
        title: String,
        subtitle: String,
        highlighted: Boolean,
        lastCard: Boolean = false,
        vertical: Boolean = false,
        cardAccent: Int = ACCENT,
        cardDarkBg: Int = ACCENT_DARK_BG,
        photoAddress: String? = null,
        onLongClick: (() -> Unit)? = null,
        onClick: () -> Unit,
    ): View {
        val ctx = requireContext()
        val boost = homeHeroBoost(ctx)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((dp(20) * boost).roundToInt(), (dp(16) * boost).roundToInt(), (dp(20) * boost).roundToInt(), (dp(16) * boost).roundToInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = (dp(18) * boost)
                setColor(if (HomeLook.brisa) com.headqlink.unit.look.BrisaHome.from(requireView()).device(highlighted) else if (highlighted) cardDarkBg else if (HomeLook.companionStyle) 0xFF121C25.toInt() else CARD_BG)
                if (!HomeLook.brisa && !HomeLook.companionStyle) setStroke(
                    dp(if (highlighted) 2 else 1),
                    if (highlighted) cardAccent else OUTLINE,
                )
            }
            layoutParams = if (vertical) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (!lastCard) bottomMargin = dp(10)
                }
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (!lastCard) marginEnd = dp(12)
                }
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onLongClick()
                    true
                }
            }
        }

        val iconBoxPx = (dp(50) * boost).roundToInt()
        val iconPadPx = (dp(11) * boost).roundToInt()
        val iconContainerBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (dp(14) * boost)
            val iconHighlight = Color.argb(56, Color.red(cardAccent), Color.green(cardAccent), Color.blue(cardAccent))
            setColor(if (HomeLook.brisa) com.headqlink.unit.look.BrisaHome.from(requireView()).material else if (highlighted) iconHighlight else 0xFF1A2534.toInt())
        }
        val deviceIcon = if (!HomeLook.brisa) iconRes else when (iconRes) {
            R.drawable.ic_carplay -> R.drawable.brisa_display
            R.drawable.ic_android_auto -> R.drawable.brisa_arrow
            else -> iconRes
        }
        val photoPx = (dp(58) * boost).roundToInt()
        val photo = com.headqlink.unit.look.DriverPhotos.circle(ctx, photoAddress, photoPx)
        val iconView: View = if (photo != null) {
            // The driver's photo, with the AA / CarPlay mark small in its corner.
            android.widget.FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(photoPx, photoPx).apply { marginEnd = (dp(14) * boost).roundToInt() }
                addView(ImageView(ctx).apply {
                    setImageBitmap(photo)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke(dp(2), if (highlighted) cardAccent else OUTLINE)
                    }
                    setPadding(dp(2), dp(2), dp(2), dp(2))
                }, android.widget.FrameLayout.LayoutParams(photoPx, photoPx))
                if (deviceIcon != null) {
                    val badgePx = (dp(22) * boost).roundToInt()
                    addView(ImageView(ctx).apply {
                        setImageResource(deviceIcon)
                        if (HomeLook.brisa) imageTintList = ColorStateList.valueOf(Color.WHITE)
                        else if (tintIcon) imageTintList = ColorStateList.valueOf(if (highlighted) cardAccent else TEXT_MAIN)
                        scaleType = ImageView.ScaleType.CENTER_INSIDE
                        val pad = dp(3)
                        setPadding(pad, pad, pad, pad)
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(0xFF0E1621.toInt())
                            setStroke(dp(1), if (highlighted) cardAccent else OUTLINE)
                        }
                    }, android.widget.FrameLayout.LayoutParams(badgePx, badgePx, Gravity.BOTTOM or Gravity.END))
                }
            }
        } else if (deviceIcon != null) {
            ImageView(ctx).apply {
                setImageResource(deviceIcon)
                if (HomeLook.brisa) {
                    imageTintList = ColorStateList.valueOf(com.headqlink.unit.look.BrisaHome.from(this).accent)
                } else if (tintIcon) {
                    imageTintList = ColorStateList.valueOf(if (highlighted) cardAccent else TEXT_MAIN)
                }
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(iconPadPx, iconPadPx, iconPadPx, iconPadPx)
                background = iconContainerBg
                layoutParams = LinearLayout.LayoutParams(iconBoxPx, iconBoxPx).apply { marginEnd = (dp(14) * boost).roundToInt() }
            }
        } else {
            TextView(ctx).apply {
                text = "+"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f * boost)
                gravity = Gravity.CENTER
                setTextColor(cardAccent)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                background = iconContainerBg
                layoutParams = LinearLayout.LayoutParams(iconBoxPx, iconBoxPx).apply { marginEnd = (dp(14) * boost).roundToInt() }
            }
        }
        card.addView(iconView)

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(
            TextView(ctx).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19.5f * boost)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(TEXT_MAIN)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        textCol.addView(
            TextView(ctx).apply {
                text = if (HomeLook.companionStyle || HomeLook.brisa) subtitle.drop(com.headqlink.unit.look.LookApplier.leadingEmoji(subtitle)) else subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * boost)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (highlighted) cardAccent else TEXT_DIM)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )
        card.addView(textCol)
        return card
    }

    private fun startPrimaryAaConnection() {
        val root = view ?: return
        stopCarPlayForAndroidAuto()
        val choice = currentTransportChoice()
        if (choice == TransportChoice.USB_ONLY) {
            handleUsbConnectTap(root)
            return
        }

        val bonded = loadBondedDevicesSorted(forCarPlay = false, savedCpAddr = null)
        val savedName = app.settings.autoStartBluetoothDeviceName
        val preferred = bonded.firstOrNull { (it.name ?: "") == savedName }
            ?: bonded.firstOrNull { !(it.name ?: "").contains("iPhone", ignoreCase = true) }
            ?: bonded.firstOrNull()
        val target = preferred?.name?.takeIf { it.isNotBlank() }
            ?: savedName.takeIf { it.isNotBlank() }
            ?: getString(R.string.core_your_android_phone)

        beginConnectingUi(
            view = root,
            targetName = target,
            protocol = "Android Auto",
            transportLabel = currentTransportConnectingLabel(),
        )
        startWirelessScanOrDevice(preferred, target)
    }

    private fun connectToBondedAndroid(root: View, device: BluetoothDevice, devName: String) {
        app.settings.autoStartBluetoothDeviceName = devName
        val missing = missingWirelessPermissions()
        if (missing.isNotEmpty()) {
            wirelessPermissions.launch(missing)
            return
        }
        stopCarPlayForAndroidAuto()
        if (currentTransportChoice() == TransportChoice.USB_ONLY) {
            applyUnifiedTransport(TransportChoice.WIFI_P2P, root)
        }
        beginConnectingUi(
            view = root,
            targetName = devName,
            protocol = "Android Auto",
            transportLabel = currentTransportConnectingLabel(),
        )
        startWirelessScanOrDevice(device, devName)
    }

    private fun startWirelessScanOrDevice(device: BluetoothDevice?, devName: String) {
        val s = app.settings
        // Without a paired phone devName is only the "your Android phone" placeholder: never store it as a name.
        if (device != null) s.autoStartBluetoothDeviceName = devName
        if (device != null && !device.address.isNullOrBlank()) {
            val mac = device.address
            if (mac !in s.autoStartBluetoothDeviceMacs) {
                s.autoStartBluetoothDeviceMacs = s.autoStartBluetoothDeviceMacs + mac
            }
            if (mac in s.autoStartBluetoothDeviceMacsRemoved) {
                s.autoStartBluetoothDeviceMacsRemoved = s.autoStartBluetoothDeviceMacsRemoved - mac
            }
        }
        val choice = currentTransportChoice()
        if (choice == TransportChoice.USB_ONLY) return
        if (choice == TransportChoice.WIFI_P2P) {
            s.nativeApTransport = 0
            s.wifiConnectionMode = 3
            ensureCarWifiEnabled()
        } else {
            s.nativeApTransport = 1
            s.wifiConnectionMode = 3
        }
        if (device != null && !device.address.isNullOrBlank()) {
            ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                action = AapService.ACTION_NATIVE_AA_POKE
                putExtra(AapService.EXTRA_MAC, device.address)
            })
        } else {
            ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                action = AapService.ACTION_START_WIRELESS
            })
        }
        view?.let { updateConnectionModeButtons(it) }
    }

    private fun ensureCarWifiEnabled(): Boolean {
        val wm = requireContext().applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return false
        if (wm.isWifiEnabled) return true
        @Suppress("DEPRECATION")
        return runCatching { wm.setWifiEnabled(true) && wm.isWifiEnabled }.getOrDefault(false)
    }

    private fun openCarHotspotSettings() {
        val hotspot = Intent("com.android.settings.WIFI_TETHER_SETTINGS")
        if (runCatching { startActivity(hotspot) }.isSuccess) return
        runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } }
    }

    private fun showUsbSwitchDialog(deviceName: String) {
        activeDialog?.dismiss()
        activeDialog = com.andrerinas.openheadunit.utils.QonectaCarDialog.show(
            context = requireContext(),
            title = getString(R.string.core_usb_switch_title, deviceName),
            message = getString(R.string.core_usb_switch_message),
            positiveLabel = getString(R.string.core_usb_switch_use_usb),
            onPositive = {
                AapService.usbSwitchPrompt.value = null
                ContextCompat.startForegroundService(requireContext(), Intent(requireContext(), AapService::class.java).apply {
                    action = AapService.ACTION_SWITCH_TO_USB
                })
            },
            negativeLabel = getString(R.string.core_usb_switch_keep_wifi),
            onNegative = { AapService.usbSwitchPrompt.value = null },
            onCancel = { AapService.usbSwitchPrompt.value = null },
            accentColor = activeAccent(),
        )
    }

    private fun openAaProjection() {
        startActivity(AapProjectionActivity.intent(requireContext()).apply {
            putExtra(AapProjectionActivity.EXTRA_FOCUS, true)
        })
    }

    private fun showBluetoothHelp(message: Int) {
        activeDialog?.dismiss()
        activeDialog = com.andrerinas.openheadunit.utils.QonectaCarDialog.show(
            context = requireContext(),
            title = getString(R.string.da_pair),
            message = getString(message),
            positiveLabel = getString(R.string.da_system_settings),
            onPositive = { openBluetoothSettings() },
            negativeLabel = getString(R.string.cancel),
            accentColor = activeAccent(),
        )
    }

    private fun homeRawRatio(ctx: Context): Float {
        val dm = ctx.resources.displayMetrics
        if (dm.density <= 0f) return 1f
        return (com.headqlink.unit.extended.PanelScale.factor(ctx) / dm.density).coerceIn(1.0f, 1.85f)
    }

    private fun homeHeaderBoost(ctx: Context): Float {
        val r = homeRawRatio(ctx)
        return (1f + (r - 1f) * 0.36f).coerceIn(1.0f, 1.32f)
    }

    private fun homeHeroBoost(ctx: Context): Float {
        val r = homeRawRatio(ctx)
        return (1f + (r - 1f) * 0.62f).coerceIn(1.0f, 1.48f)
    }

    /**
     * Escala textos, alturas de botones y el anillo de conexión de la portada en pantallas 2.5K
     * con densidad lógica baja (p. ej. Leapmotor C10 2560×1600 @ 160 dpi), donde los tamaños
     * en `dp`/`sp` estándar salen pequeños a distancia de conducción.
     */
    private fun applyHomePanelScale(root: View) {
        if (root.getTag(R.id.hero_connection_card) == true) return
        root.setTag(R.id.hero_connection_card, true)

        val ctx = requireContext()
        val headerBoost = homeHeaderBoost(ctx)
        val heroBoost = homeHeroBoost(ctx)
        if (heroBoost <= 1.04f) return

        fun scaleTree(v: View, factor: Float) {
            if (v is TextView) {
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * factor)
                val lp = v.layoutParams
                if (lp != null && lp.height > 0) {
                    lp.height = (lp.height * factor).roundToInt()
                    v.layoutParams = lp
                }
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    scaleTree(v.getChildAt(i), factor)
                }
            }
        }

        root.findViewById<View>(R.id.home_header_bar)?.let { scaleTree(it, headerBoost) }
        root.findViewById<View>(R.id.wifi_conflict_banner)?.let { scaleTree(it, heroBoost) }
        root.findViewById<View>(R.id.hero_connection_card)?.let { scaleTree(it, heroBoost) }
        root.findViewById<TextView>(R.id.paired_section_header)?.let {
            it.setTextSize(TypedValue.COMPLEX_UNIT_PX, it.textSize * heroBoost)
        }
        root.findViewById<View>(R.id.connection_ring_view)?.let { ring ->
            val lp = ring.layoutParams
            if (lp != null && lp.width > 0 && lp.height > 0) {
                val ringScale = (1f + (heroBoost - 1f) * 0.72f).coerceIn(1.0f, 1.32f)
                lp.width = (lp.width * ringScale * if (HomeLook.companionStyle || HomeLook.brisa) 1.65f else 1f).roundToInt()
                lp.height = (lp.height * ringScale).roundToInt()
                ring.layoutParams = lp
            }
        }
    }

    private fun openBluetoothSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        } catch (_: android.content.ActivityNotFoundException) {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    override fun onPause() {
        stopConnectingUi()
        activity?.let { com.headqlink.unit.update.LinkBanner.hide(it) }
        activity?.let { com.headqlink.unit.update.CarMessages.hide(it) }
        activity?.let { com.headqlink.unit.update.NewVersionNotice.hide(it) }
        activeDialog?.dismiss()
        activeDialog = null
        super.onPause()
    }

    companion object {
        // Follow the theme's accent (the original turquoise unless the driver picked another).
        private val ACCENT: Int get() = com.headqlink.unit.look.LookApplier.accentNow()
        private val ACCENT_DARK_BG: Int get() = com.headqlink.unit.look.LookApplier.accentBgNow()
        private val ON_ACCENT: Int get() = com.headqlink.unit.look.LookApplier.onAccentNow()
        private const val CP_ACCENT = 0xFF3B9BFF.toInt()
        private const val CP_DARK_BG = 0xFF102440.toInt()
        private const val CP_ON_ACCENT = 0xFFFFFFFF.toInt()
        private const val HERO_AA_BG = 0xFF0E1B24.toInt()
        private const val HERO_AA_STROKE = 0xFF1B4A4D.toInt()
        private const val HERO_CP_BG = 0xFF0E1728.toInt()
        private const val HERO_CP_STROKE = 0xFF234E87.toInt()
        // Languages with their own core_your_android_phone text (the rest fall back to English).
        private val PLACEHOLDER_NAME_LOCALES = listOf("en", "es", "de", "it", "pt", "zh-CN")
        private const val AMBER = 0xFFFFB547.toInt()
        private const val AMBER_BG = 0x24FFB547.toInt()
        private const val OK_GREEN = 0xFF3AD29F.toInt()
        private const val CARD_BG = 0xFF101824.toInt()
        private const val SURFACE_HI = 0xFF15202E.toInt()
        private const val SURFACE_TOP = 0xFF1A2736.toInt()
        private const val OUTLINE = 0xFF223246.toInt()
        private const val OUTLINE_STRONG = 0xFF2E4259.toInt()
        private const val TEXT_MAIN = 0xFFEAF2F7.toInt()
        private const val TEXT_DIM = 0xFF9EB3C7.toInt()
        private const val TEXT_FAINT = 0xFF70859B.toInt()

        private var autoOpenedFavoriteCarThisLaunch = false
        var forceSelfModeLaunch = false
        fun resetAutoStart() { forceSelfModeLaunch = false }
    }
}
