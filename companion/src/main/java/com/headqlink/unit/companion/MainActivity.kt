package com.headqlink.unit.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.headqlink.unit.bridge.CompanionQrPayload
import com.headqlink.unit.bridge.ShareLocationParser
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionCarOrders
import com.headqlink.unit.companion.widget.CompanionWidgetUpdater

/**
 * Pantalla principal de Qonecta Companion (ES / EN / DE / IT / PT):
 * 5 pestañas limpias: Coche (por defecto) · Ruta · Viajes · Casa · Conexión.
 */
class MainActivity : Activity() {

    companion object {
        private const val PAIR_INPUT_TAG = "qonecta_pair_code"
        /** Ko-fi was off from 2026-12-02 while the page was being verified; back on 2026-12-14 (page live again). */
        private const val KOFI_ENABLED = true
        private const val REQ_PERMS = 11
        private const val REQ_QR_SCAN = 12
        private const val REQ_PICK_OTA_APK = 4103

        const val EXTRA_OPEN_TAB = "open_tab"

        const val TAB_CAR = 0
        const val TAB_ROUTE = 1
        const val TAB_TRIPS = 2
        const val TAB_HOME = 3
        const val TAB_CONNECT = 4
        /** Charges and tariffs. Numbered after the others: shortcuts and widgets open tabs by number. */
        const val TAB_ENERGY = 5

        private val BG: Int get() = CompanionLook.c.bg
        private val SURFACE: Int get() = CompanionLook.c.surface
        private val SURFACE_TOP: Int get() = CompanionLook.c.surfaceTop
        private val OUTLINE: Int get() = CompanionLook.c.outline
        private val TEXT: Int get() = CompanionLook.c.text
        private val DIM: Int get() = CompanionLook.c.dim
        private val FAINT: Int get() = CompanionLook.c.faint
        private val ACCENT: Int get() = CompanionLook.c.accent
        private val ON_ACCENT: Int get() = CompanionLook.c.onAccent
        private val OK: Int get() = CompanionLook.c.ok
        private val WARN: Int get() = CompanionLook.c.warn
        private val BAD: Int get() = CompanionLook.c.bad
    }

    private lateinit var prefs: CompanionPrefs
    private lateinit var root: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var scrollView: ScrollView
    private var draftPairCode: String = ""
    private var activeTab: Int = TAB_CAR
    private var availableAppUpdate: CompanionAppUpdater.ReleaseInfo? = null
    private var appUpdateStatusText: String = ""
    private var appUpdateChecking: Boolean = false
    private var pendingInstallApk: java.io.File? = null
    private var waitingInstallPermission: Boolean = false
    private var activeUpdateDialog: AlertDialog? = null

    /** What the screen shows of the bridge state; counters left out (they change with every request). */
    private var lastStateKey: BridgeState.Snapshot? = null
    private val stateListener: (BridgeState.Snapshot) -> Unit = { s ->
        CompanionCloud.setConnectedToUnit(s.phase == BridgeState.Phase.CONNECTED)
        if (s.phase == BridgeState.Phase.CONNECTED && s.carAppVersion.isNotBlank() &&
            s.carAppVersion != UnitUpdateNotice.carVersion(this)
        ) {
            UnitUpdateNotice.rememberCarVersion(this, s.carAppVersion)
            maybeShowUnitUpdate()
        }
        // Foro #122: while pairing, the bridge reports its state again and again; repainting the whole screen each
        // time made it jump up and down and closed the keyboard of the PIN field. Only when something visible changes.
        val key = s.copy(dataRequestsServed = 0, lastDataHost = "", lastRoute = "")
        if (key != lastStateKey) {
            val prev = lastStateKey
            lastStateKey = key
            if (!updateBridgeStatusInPlace(prev, key)) render()
        }
    }
    private val cloudListener: (CompanionCloud.Snapshot) -> Unit = { snap ->
        snap.data?.let { d ->
            if (!d.socPct.isNaN() && !d.rangeKm.isNaN()) {
                CompanionVehicleState.update { it.copy(socPct = d.socPct.toInt(), rangeKm = d.rangeKm.toInt()) }
            }
            if (BridgeState.current.phase == BridgeState.Phase.CONNECTED) {
                BridgeService.pushCloudEnrichToCar(this, d)
            }
        }
        if (activeTab == TAB_CAR || activeTab == TAB_ROUTE) render()
    }
    private val unitListener: (UnitTelemetry.Data?) -> Unit = {
        if (activeTab in setOf(TAB_CAR, TAB_ROUTE, TAB_TRIPS, TAB_CONNECT)) render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CompanionLook.applyTheme(this)
        super.onCreate(savedInstanceState)
        CompanionLook.applyBars(this)
        prefs = CompanionPrefs(this)
        CompanionVehicleState.load(this)
        CompanionCloud.init(this)
        CompanionWidgetUpdater.init(this)
        kotlin.concurrent.thread(name = "companion-log-mirror", isDaemon = true) {
            CompanionLogStore.syncExistingToExternal(this)
        }
        activeTab = intent?.getIntExtra(EXTRA_OPEN_TAB, TAB_CAR)?.coerceIn(TAB_CAR, TAB_ENERGY) ?: TAB_CAR

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        scrollView = ScrollView(this).apply {
            setBackgroundColor(BG)
            isFillViewport = true
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        scrollView.addView(root)
        outer.addView(scrollView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = 4f
            background = GradientDrawable().apply {
                setColor(if (CompanionLook.isBrisa) androidx.core.graphics.ColorUtils.setAlphaComponent(SURFACE, 238) else SURFACE)
            }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val bottomDivider = View(this).apply { setBackgroundColor(OUTLINE) }
        outer.addView(bottomDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)))
        outer.addView(bottomBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        outer.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(0, insets.systemWindowInsetTop, 0, 0)
            @Suppress("DEPRECATION")
            bottomBar.setPadding(dp(6), dp(6), dp(6), dp(6) + insets.systemWindowInsetBottom)
            insets
        }
        setContentView(outer)
        showLegalDisclaimerIfNeeded()
        CompanionAppUpdater.consumeWhatsNewIfJustUpdated(this)?.let { showWhatsNewDialog(it) }
        runCompanionUpdateCheck(force = false)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            handleIncomingIntent(intent)
            render()
        }
    }

    private fun handleIncomingIntent(i: Intent?) {
        if (i == null) return
        val scOrder = i.getStringExtra("shortcut_order")?.trim().orEmpty()
        if (scOrder.isNotEmpty()) {
            i.removeExtra("shortcut_order")
            activeTab = TAB_CAR
            startActivity(
                Intent(this, com.headqlink.unit.companion.widget.WidgetActionActivity::class.java).apply {
                    action = com.headqlink.unit.companion.widget.WidgetActionActivity.ACTION_CAR_ORDER
                    putExtra(com.headqlink.unit.companion.widget.WidgetActionActivity.EXTRA_WHAT, scOrder)
                },
            )
            return
        }
        if (i.hasExtra(EXTRA_OPEN_TAB)) {
            activeTab = i.getIntExtra(EXTRA_OPEN_TAB, TAB_CAR).coerceIn(TAB_CAR, TAB_ENERGY)
            scrollView.scrollTo(0, 0)
        }
        val raw = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            Intent.ACTION_VIEW -> i.dataString?.trim()
            else -> null
        } ?: return

        // Si el usuario escaneó el QR de Qonecta Unit con la cámara nativa del móvil (qonecta-pair://v1?...)
        if (CompanionQrPayload.decode(raw) != null && raw.startsWith("qonecta-pair://", ignoreCase = true)) {
            applyPairingInput(raw, fromQr = true)
            return
        }

        val parsed = ShareLocationParser.parse(raw) ?: return
        val label = parsed.label.ifBlank { parsed.query }.ifBlank { "Destino" }
        val sentNow = BridgeService.sendPlanDestinationToCar(
            context = this,
            name = label,
            query = parsed.query.ifBlank { label },
            lat = if (parsed.hasCoordinates) parsed.lat else Double.NaN,
            lon = if (parsed.hasCoordinates) parsed.lon else Double.NaN,
        )
        activeTab = TAB_ROUTE
        toast(
            if (sentNow) {
                tr(
                    "🚗 Destino «$label» enviado al planificador del C10",
                    "🚗 Destination '$label' sent to your C10 EV planner",
                    "🚗 Ziel „$label“ an den C10-Routenplaner gesendet",
                    "🚗 Destino «$label» enviado para o planeador do C10",
                )
            } else {
                tr(
                    "📌 Destino «$label» guardado en cola: se enviará al C10 en cuanto conectes",
                    "📌 Destination '$label' queued: will be sent to your C10 as soon as it connects",
                    "📌 Ziel „$label“ vorgemerkt: wird bei Verbindung an den C10 gesendet",
                    "📌 Destino «$label» guardado em fila: será enviado ao C10 assim que ligar",
                )
            },
        )
    }

    @Suppress("DEPRECATION")
    private fun launchQrScanner() {
        startActivityForResult(Intent(this, QrScannerActivity::class.java), REQ_QR_SCAN)
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun applyPairingInput(raw: String, fromQr: Boolean) {
        // Leave the PIN field first, so the screen can show how the pairing goes.
        currentFocus?.let { f ->
            (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                ?.hideSoftInputFromWindow(f.windowToken, 0)
            f.clearFocus()
        }
        if (renderWaitingForPin) render()
        val decoded = CompanionQrPayload.decode(raw)
        val code = decoded?.pairCode ?: raw.filter { it.isDigit() }
        if (code.length != 6) {
            toast(tr(
                "Escribe las 6 cifras o escanea el QR de la pantalla del coche",
                "Enter the 6-digit PIN or scan the QR code on the car screen",
                "Gib die 6-stellige PIN ein oder scanne den QR-Code im Fahrzeug",
                "Introduz os 6 dígitos ou lê o QR no ecrã do carro",
            ))
            return
        }
        prefs.pairQrCarKey = decoded?.carKey.orEmpty()
        if (decoded != null) {
            if (decoded.ips.isNotEmpty()) {
                prefs.carIps = (decoded.ips + prefs.carIps).distinct()
            }
            // QR de OTRO coche (p. ej. un B10 tras haber usado un C10): olvidar la dirección Bluetooth del coche
            // anterior, o el puente seguiría llamando al coche viejo. Se vuelve a buscar abajo por el nombre del QR.
            if (CompanionPairing.isOtherCar(prefs.carBtName, decoded.btName, prefs.carKeyPin, decoded.carKey)) {
                android.util.Log.i("BridgeService", "QR of another car: forgetting the previous car's Bluetooth address")
                prefs.carBtAddress = null
                prefs.carBtName = decoded.btName.ifBlank { null }
            }
            if (decoded.btMac.isNotBlank() && prefs.carBtAddress.isNullOrBlank()) {
                prefs.carBtAddress = decoded.btMac
            }
            if (decoded.btName.isNotBlank()) {
                if (prefs.carBtName.isNullOrBlank()) prefs.carBtName = decoded.btName
                // Intentar emparejar el nombre BT del QR con los dispositivos Bluetooth ya vinculados en el móvil
                if (prefs.carBtAddress.isNullOrBlank() && (Build.VERSION.SDK_INT < 31 || has(Manifest.permission.BLUETOOTH_CONNECT))) {
                    val needle = decoded.btName.lowercase()
                    val adapter = getSystemService(BluetoothManager::class.java)?.adapter
                    val matched = runCatching {
                        adapter?.bondedDevices?.firstOrNull { d ->
                            val dn = d.name?.lowercase().orEmpty()
                            dn.isNotBlank() && (dn == needle || dn.contains(needle) || needle.contains(dn))
                        }
                    }.getOrNull()
                    if (matched != null) {
                        prefs.carBtAddress = matched.address
                        prefs.carBtName = matched.name ?: decoded.btName
                    }
                }
            }
        }
        draftPairCode = ""
        activeTab = TAB_CONNECT
        if (!prefs.useBluetooth && !prefs.useWifi) {
            prefs.useBluetooth = true
            prefs.useWifi = true
        }
        prefs.enabled = true
        BridgeService.pair(this, code)
        toast(
            if (fromQr) {
                tr(
                    "📷 QR leído · Vinculando con tu coche…",
                    "📷 QR scanned · Pairing with your car…",
                    "📷 QR erkannt · Kopple mit Fahrzeug…",
                    "📷 QR lido · A emparelhar com o carro…",
                )
            } else {
                tr(
                    "🔗 Enviando PIN al coche…",
                    "🔗 Sending PIN to car…",
                    "🔗 Sende PIN ans Fahrzeug…",
                    "🔗 A enviar PIN ao carro…",
                )
            }
        )
        render()
    }

    override fun onResume() {
        super.onResume()
        BridgeState.addListener(stateListener)
        CompanionCloud.addListener(cloudListener)
        UnitTelemetry.addListener(unitListener)
        CompanionCloud.startPolling()
        if (prefs.isPaired && prefs.enabled && BridgeState.current.phase == BridgeState.Phase.STOPPED) {
            if (!prefs.bluetoothTriggeredScan || !prefs.useBluetooth) {
                BridgeService.start(this)
            } else {
                CarBluetoothMonitor.checkCarConnectedAsync(this, prefs) { connected ->
                    if (connected &&
                        prefs.isPaired &&
                        prefs.enabled &&
                        BridgeState.current.phase == BridgeState.Phase.STOPPED
                    ) {
                        BridgeService.startOnCarBluetooth(this)
                    }
                }
            }
        }
        CompanionWidgetUpdater.poke(this)
        maybeOfferCarAssociation()
        maybeShowUnitUpdate()
        if (waitingInstallPermission &&
            pendingInstallApk?.exists() == true &&
            CompanionAppUpdater.canInstallPackages(this)
        ) {
            waitingInstallPermission = false
            val apk = pendingInstallApk
            pendingInstallApk = null
            if (apk != null) {
                activeUpdateDialog?.dismiss()
                CompanionAppUpdater.launchSystemInstaller(this, apk)
            }
        }
        render()
    }

    override fun onPause() {
        BridgeState.removeListener(stateListener)
        CompanionCloud.removeListener(cloudListener)
        UnitTelemetry.removeListener(unitListener)
        CompanionCloud.stopPolling()
        super.onPause()
    }

    // ------------------------------------------------------------------------------------------
    // Navegación inferior y contenido
    // ------------------------------------------------------------------------------------------

    /** Four tabs. Route lives inside Trips and Connection opens from the Car tab and from ⚙️ Ajustes. */
    private fun renderBottomNav() {
        bottomBar.removeAllViews()
        val tabs = listOf(
            Triple(TAB_CAR, NavIcon.Kind.CAR, tr("Coche", "Car", "Fahrzeug", "Auto", "Carro")),
            Triple(TAB_ENERGY, NavIcon.Kind.ENERGY, tr("Energía", "Energy", "Energie", "Energia", "Energia", "能耗")),
            Triple(TAB_TRIPS, NavIcon.Kind.TRIPS, tr("Viajes", "Trips", "Fahrten", "Viaggi", "Viagens")),
            Triple(TAB_HOME, NavIcon.Kind.HOME, tr("Casa", "Home", "Zuhause", "Casa", "Casa")),
        )
        tabs.forEach { (idx, icon, label) ->
            val selected = activeTab == idx || (idx == TAB_TRIPS && activeTab == TAB_ROUTE)
            val color = if (selected) ACCENT else FAINT
            val tabBtn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                maxLines = 1
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(color)
                setCompoundDrawablesWithIntrinsicBounds(null, NavIcon(icon, color, dp(24)), null, null)
                compoundDrawablePadding = dp(2)
                background = if (selected) GradientDrawable().apply {
                    setColor(CompanionLook.c.accentSoft)
                    cornerRadius = dp(20).toFloat()
                } else null
                setPadding(dp(2), dp(7), dp(2), dp(6))
                applyActionFeedback()
                contentDescription = label
                isClickable = true
                setOnClickListener {
                    if (activeTab != idx) {
                        activeTab = idx
                        render()
                        scrollView.scrollTo(0, 0)
                    }
                }
            }
            tabBtn.isSelected = selected
            tabBtn.minHeight = dp(56) // taller with Android's large text, so the letters are not cut
            bottomBar.addView(tabBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(3)
                rightMargin = dp(3)
            })
        }
    }

    /** «Viajes | Planificar ruta» at the top of the Trips tab: the route planner used to be a tab of its own. */
    private fun tripsSwitcher() = LookViews.sections(this,
        listOf(tr("Viajes", "Trips", "Fahrten", "Viaggi", "Viagens"),
            tr("Planificar ruta", "Plan a route", "Route planen", "Pianifica percorso", "Planear rota", "规划路线")),
        if (activeTab == TAB_TRIPS) 0 else 1
    ) { openTab(if (it == 0) TAB_TRIPS else TAB_ROUTE) }

    /** The Connection screen has no tab of its own any more: a way back at its top. */
    private fun backToCarRow(): View = TextView(this).apply {
        text = "←  " + tr("Coche", "Car", "Fahrzeug", "Auto", "Carro")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(ACCENT)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(44)
        isClickable = true
        setOnClickListener { openTab(TAB_CAR) }
    }

    private fun openTab(tab: Int) {
        if (tab == TAB_CONNECT) connectionPage = 0
        activeTab = tab
        render()
        scrollView.scrollTo(0, 0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (activeTab == TAB_CONNECT || activeTab == TAB_ROUTE) {
            openTab(if (activeTab == TAB_ROUTE) TAB_TRIPS else TAB_CAR)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private var lastRenderedTab = -1
    private var renderWaitingForPin = false

    /**
     * Repaints the tab. Same tab: keeps the scroll position (it used to jump to the top) and, while the PIN field
     * has the keyboard, waits until the field is left so the keyboard doesn't close under the user's fingers (#122).
     */
    private fun render() {
        val sameTab = lastRenderedTab == activeTab
        if (sameTab && (currentFocus as? EditText)?.tag == PAIR_INPUT_TAG) {
            renderWaitingForPin = true
            return
        }
        renderWaitingForPin = false
        val keepY = if (sameTab) scrollView.scrollY else 0
        renderNow()
        lastRenderedTab = activeTab
        if (keepY > 0) scrollView.post { scrollView.scrollTo(0, keepY) }
    }

    private fun renderNow() {
        // Los textos dicen «C10»: con otro modelo vinculado, el suyo (B10, T03, B05…).
        CompanionI18n.carModel = runCatching {
            val store = runCatching { com.headqlink.unit.companion.cloud.CarCloudStore(this) }.getOrNull()
            LeapmotorVehicleCatalog.resolveEffective(
                profileId = prefs.vehicleProfileId,
                cloudCarType = store?.carType(),
                cloudStoreProfile = store?.profile(),
            ).family
        }.getOrDefault("C10")
        renderBottomNav()
        root.removeAllViews()
        val garage = activeTab == TAB_CAR && CompanionLook.home == CompanionLook.HOME_CLASSIC
        root.clipToPadding = !garage
        root.setPadding(dp(16), if (garage) 0 else dp(12), dp(16), dp(24))
        when (activeTab) {
            TAB_CAR -> {
                MyCarTab.build(
                    activity = this,
                    root = root,
                    onRefresh = { render() },
                    onOpenConnect = { openTab(TAB_CONNECT) },
                    onSendApk = { launchOtaApkPicker() },
                    onOpenEnergy = { openTab(TAB_ENERGY) },
                    onOpenLanguage = { showLanguagePickerDialog() },
                    onOpenSupport = { showSupportDialog() },
                )
                return
            }
            TAB_ROUTE -> {
                root.addView(tripsSwitcher())
                LeapCompanionHub.buildRouteTab(this, root) { render() }
                return
            }
            TAB_TRIPS -> {
                root.addView(tripsSwitcher())
                LeapCompanionHub.buildTripsTab(this, root, LeapCompanionHub.TRIPS_ONLY) { render() }
                return
            }
            TAB_ENERGY -> {
                LeapCompanionHub.buildTripsTab(this, root, LeapCompanionHub.ENERGY_ONLY) { render() }
                return
            }
            TAB_HOME -> {
                LeapCompanionHub.buildHomeTab(this, root) { render() }
                return
            }
        }
        root.addView(backToCarRow())
        renderConnectTab()
    }

    // ------------------------------------------------------------------------------------------
    // Pestaña 🔗 Conexión (limpia, amigable y sin opciones caducas ni OTA)
    // ------------------------------------------------------------------------------------------

    private fun bridgeMeta(s: BridgeState.Snapshot): String = buildList {
        if (s.transport.isNotBlank()) add(s.transport)
        if (s.carAppVersion.isNotBlank()) add("Qonecta Unit v${s.carAppVersion}")
    }.joinToString("  ·  ")

    private fun bridgeDetailIsError(d: String): Boolean =
        d.contains("⚠️") || d.contains("incorrecto", true) ||
            d.contains("rechazó", true) || d.contains("no dejó", true) ||
            d.contains("no está esperando", true) || d.contains("no reconoce", true) ||
            d.contains("Elige el Bluetooth", true) || d.contains("blocked", true) ||
            d.contains("rejected", true)

    /** Views of the bridge state in the «Tu coche» card (Connection tab), for in-place updates while searching. */
    private var statusTitleView: TextView? = null
    private var statusMetaView: TextView? = null
    private var statusDetailView: TextView? = null

    /**
     * #122: while pairing or searching, the bridge goes SEARCHING → CONNECTING → SEARCHING every few seconds. Repainting
     * the whole screen each time made it jump up and down and threw away the PIN field (and its keyboard). Between those
     * phases only the texts of the state card change, so they are changed in place. false: a full repaint is needed.
     */
    private fun updateBridgeStatusInPlace(prev: BridgeState.Snapshot?, s: BridgeState.Snapshot): Boolean {
        if (!BridgeStatusRefresh.onlyTextsChange(prev, s)) return false
        if (activeTab != TAB_CONNECT) return true
        val title = statusTitleView ?: return false
        val meta = statusMetaView ?: return false
        val detail = statusDetailView ?: return false
        if (!title.isAttachedToWindow) return false
        val (t, c) = bridgeStatusTitle(s)
        title.text = LookViews.caption(t)
        title.setTextColor(c)
        val m = bridgeMeta(s)
        meta.text = m
        meta.visibility = if (m.isEmpty()) View.GONE else View.VISIBLE
        val isErr = bridgeDetailIsError(s.detail)
        detail.text = s.detail
        detail.setTextColor(if (isErr) WARN else DIM)
        detail.typeface = if (isErr) Typeface.create("sans-serif-medium", Typeface.BOLD) else Typeface.DEFAULT
        return true
    }

    /** Title and colour of the bridge state in the «Tu coche» card (also updated in place while searching, #122). */
    private fun bridgeStatusTitle(s: BridgeState.Snapshot): Pair<String, Int> {
        val defaultCarLabel = tr("tu Leapmotor C10", "your Leapmotor C10", "deinem Leapmotor C10", "la tua Leapmotor C10", "o teu Leapmotor C10")
        val carDisplay = s.carName.ifBlank { prefs.carName ?: prefs.carBtName ?: defaultCarLabel }
        return when (s.phase) {
            BridgeState.Phase.CONNECTED -> tr(
                "🟢 Conectado con $carDisplay",
                "🟢 Connected to $carDisplay",
                "🟢 Verbunden mit $carDisplay",
                "🟢 Ligado a $carDisplay",
            ) to OK
            BridgeState.Phase.CONNECTING -> tr(
                "🔵 Conectando con $carDisplay…",
                "🔵 Connecting to $carDisplay…",
                "🔵 Verbinde mit $carDisplay…",
                "🔵 A ligar a $carDisplay…",
            ) to ACCENT
            BridgeState.Phase.PAIRING -> tr(
                "🔵 Emparejando con tu coche…",
                "🔵 Pairing with your car…",
                "🔵 Kopple mit deinem Fahrzeug…",
                "🔵 A emparelhar com o carro…",
            ) to ACCENT
            BridgeState.Phase.SEARCHING -> tr(
                "🟡 Buscando el coche…",
                "🟡 Looking for your car…",
                "🟡 Suche nach dem Fahrzeug…",
                "🟡 À procura do carro…",
            ) to WARN
            BridgeState.Phase.STOPPED -> when {
                !prefs.isPaired -> tr("🚗 Vincula tu Leapmotor C10", "🚗 Pair your Leapmotor C10", "🚗 Leapmotor C10 koppeln", "🚗 Associa la tua Leapmotor C10", "🚗 Emparelha o teu Leapmotor C10") to ACCENT
                prefs.enabled && prefs.bluetoothTriggeredScan && prefs.useBluetooth -> tr(
                    "🔵 En espera del Bluetooth del coche",
                    "🔵 Waiting for car Bluetooth",
                    "🔵 Warte auf Fahrzeug-Bluetooth",
                    "🔵 In attesa del Bluetooth auto",
                    "🔵 À espera do Bluetooth do carro",
                ) to ACCENT
                else -> tr("⚪ En espera", "⚪ Standby", "⚪ Bereitschaft", "⚪ In attesa", "⚪ Em espera") to FAINT
            }
        }
    }

    private var connectionPage = 0

    private fun renderConnectTab() {
        val s = BridgeState.current
        val appVer = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "0.2.10"
        val lg = CompanionI18n.currentLang()

        // --- Cabecera ---
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(tr("Conexión", "Connect", "Verbindung", "Connetti", "Ligação"), 23f, TEXT, bold = true))
                addView(text("Qonecta Companion v$appVer · CharlysEV", 12f, FAINT))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        headerRow.addView(
            TextView(this).apply {
                contentDescription = tr("Mando", "Gamepad", "Gamepad", "Controller", "Comando", "手柄")
                setCompoundDrawablesWithIntrinsicBounds(NavIcon(NavIcon.Kind.PAD,ACCENT,dp(22)),null,null,null)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(ACCENT)
                background = rounded(SURFACE_TOP, dp(20), ACCENT)
                setPadding(dp(10), dp(7), dp(10), dp(7))
                isClickable = true
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, CompanionGamepadActivity::class.java))
                }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            },
        )
        headerRow.addView(
            TextView(this).apply {
                text = lg.badge
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(ACCENT)
                background = rounded(SURFACE_TOP, dp(20), ACCENT)
                setPadding(dp(9), dp(7), dp(9), dp(7))
                isClickable = true
                setOnClickListener { showLanguagePickerDialog() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(6)
            },
        )
        // ⚙️ Ajustes (tarifas, cuenta, avisos y apoyar): el mismo botón que en Coche.
        headerRow.addView(MyCarTab.settingsButton(this) { MyCarTab.showSettingsScreen(this, { render() }, { showSupportDialog() }, onSendApk = { launchOtaApkPicker() }) })
        root.addView(headerRow)
        val tabs = LookViews.sections(this, listOf(
            tr("Enlace","Link","Kopplung","Link","Ligação","连接"),
            tr("Actualizar","Updates","Updates","Aggiorna","Atualizar","更新"),
            tr("Más","More","Mehr","Altro","Mais","更多"),
        ), connectionPage) { index ->
            connectionPage = index
            render()
            scrollView.scrollTo(0,0)
        }
        root.addView(tabs, LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(16) })

        // ======================================================================================
        // TARJETA 1 · TU COCHE (ESTADO · TRANSPORTE · VINCULACIÓN)
        // ======================================================================================
        root.addView(card().apply {
            visibility = if (connectionPage == 0) View.VISIBLE else View.GONE
            val (statusTitle, statusColor) = bridgeStatusTitle(s)
            addView(text(LookViews.caption(statusTitle), 20f, statusColor, bold = true).also { statusTitleView = it })

            val meta = bridgeMeta(s)
            // Siempre está (oculta si no hay nada): al buscar el coche se cambia sin repintar la pestaña (#122).
            addView(text(meta, 13f, ACCENT, bold = true).apply {
                setPadding(0, dp(3), 0, 0)
                visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE
                statusMetaView = this
            })
            statusDetailView = null
            if (s.detail.isNotBlank()) {
                val isErr = bridgeDetailIsError(s.detail)
                addView(text(s.detail, 13f, if (isErr) WARN else DIM, bold = isErr).apply {
                    setPadding(0, dp(5), 0, 0)
                    statusDetailView = this
                })
            } else if (!prefs.isPaired) {
                addView(text(
                    tr(
                        "Conecta el móvil con la pantalla del coche para ver telemetría en vivo, viajes y enviar destinos.",
                        "Link your phone to the car screen for live telemetry, trip history and sending destinations.",
                        "Verbinde dein Smartphone mit dem Fahrzeug für Live-Telemetrie, Fahrten und Zielversand.",
                        "Liga o telemóvel ao ecrã do carro para telemetria em direto, viagens e envio de destinos.",
                    ),
                    13f, DIM,
                ).apply { setPadding(0, dp(4), 0, 0) })
            } else if (s.phase == BridgeState.Phase.STOPPED && prefs.enabled && prefs.bluetoothTriggeredScan && prefs.useBluetooth) {
                addView(text(
                    tr(
                        "Sin notificación fija: empezará a buscar automáticamente en cuanto el móvil conecte al Bluetooth del coche.",
                        "No sticky notification: scanning starts automatically as soon as your phone connects to the car's Bluetooth.",
                        "Keine Dauerbenachrichtigung: die Suche startet automatisch, sobald das Smartphone das Fahrzeug-Bluetooth erkennt.",
                        "Nessuna notifica fissa: la ricerca parte automaticamente appena il telefono si collega al Bluetooth dell'auto.",
                        "Sem notificação fixa: a procura começa automaticamente assim que o telemóvel ligar ao Bluetooth do carro.",
                    ),
                    13f, DIM,
                ).apply { setPadding(0, dp(5), 0, 0) })
            }

            // Selector limpio de transporte (sincronizado con el widget)
            val currentMode = BridgePrefsMode.from(prefs.useBluetooth, prefs.useWifi)
            val modeTrack = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                background = rounded(BG, dp(14), OUTLINE)
                setPadding(dp(4), dp(4), dp(4), dp(4))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(12)
                }
            }
            listOf(
                BridgePrefsMode.BT_ONLY to "Bluetooth",
                BridgePrefsMode.BT_AND_WIFI to "BT + Wi-Fi",
                BridgePrefsMode.WIFI_ONLY to "Wi-Fi",
            ).forEachIndexed { i, (m, lbl) ->
                val sel = currentMode == m
                val seg = TextView(this@MainActivity).apply {
                    text = lbl
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (sel) ACCENT else DIM)
                    background = if (sel) rounded(SURFACE_TOP, dp(10), ACCENT) else rounded(Color.TRANSPARENT, dp(10))
                    setPadding(dp(6), dp(9), dp(6), dp(9))
                    isClickable = true
                    setOnClickListener {
                        prefs.useBluetooth = m.useBluetooth
                        prefs.useWifi = m.useWifi
                        if (prefs.isPaired && prefs.enabled &&
                            (BridgeState.current.phase != BridgeState.Phase.STOPPED || !prefs.bluetoothTriggeredScan || !prefs.useBluetooth)
                        ) {
                            BridgeService.reconnectNow(this@MainActivity)
                        }
                        CompanionWidgetUpdater.forceRefresh(this@MainActivity)
                        render()
                    }
                }
                modeTrack.addView(seg, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) leftMargin = dp(4)
                })
            }
            addView(modeTrack)

            if (prefs.useBluetooth) {
                val chosenBt = prefs.carBtName ?: prefs.carBtAddress
                val btRow = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(BG, dp(12), OUTLINE)
                    setPadding(dp(12), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(8)
                    }
                }
                btRow.addView(
                    text(
                        if (chosenBt != null) "🔵 Bluetooth: $chosenBt"
                        else tr("🔵 Elige el Bluetooth de tu coche", "🔵 Pick your car's Bluetooth", "🔵 Fahrzeug-Bluetooth wählen", "🔵 Scegli il Bluetooth della tua auto", "🔵 Escolhe o Bluetooth do carro"),
                        13f,
                        if (chosenBt != null) OK else WARN,
                        bold = true,
                    ),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
                btRow.addView(TextView(this@MainActivity).apply {
                    text = if (chosenBt != null) tr("Cambiar", "Change", "Ändern", "Cambia", "Mudar") else tr("Elegir", "Pick", "Wählen", "Scegli", "Escolher")
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (chosenBt == null) ON_ACCENT else TEXT)
                    background = if (chosenBt == null) rounded(ACCENT, dp(14)) else rounded(SURFACE_TOP, dp(14), OUTLINE)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    isClickable = true
                    setOnClickListener { pickBondedDevice() }
                })
                addView(btRow)

                val btAutoOn = prefs.bluetoothTriggeredScan
                val btAutoRow = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rounded(BG, dp(12), if (btAutoOn) ACCENT else OUTLINE)
                    setPadding(dp(12), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(8)
                    }
                    isClickable = true
                    setOnClickListener {
                        val next = !prefs.bluetoothTriggeredScan
                        prefs.bluetoothTriggeredScan = next
                        if (next && BridgeState.current.phase == BridgeState.Phase.SEARCHING &&
                            !CarBluetoothMonitor.isCarBtConnectedSync(this@MainActivity, prefs)
                        ) {
                            BridgeService.stop(this@MainActivity)
                            BridgeState.update {
                                it.copy(
                                    phase = BridgeState.Phase.STOPPED,
                                    transport = "",
                                    detail = tr(
                                        "En espera · Se conectará automáticamente al detectar el Bluetooth del coche.",
                                        "Standby · Will connect automatically when car Bluetooth is detected.",
                                        "Bereitschaft · Verbindet automatisch, sobald Fahrzeug-Bluetooth erkannt wird.",
                                        "In attesa · Si connetterà automaticamente al rilevamento del Bluetooth auto.",
                                        "Em espera · Liga automaticamente ao detetar o Bluetooth do carro.",
                                    ),
                                )
                            }
                        } else if (!next && prefs.isPaired && prefs.enabled &&
                            BridgeState.current.phase == BridgeState.Phase.STOPPED
                        ) {
                            BridgeService.start(this@MainActivity)
                        }
                        CompanionWidgetUpdater.forceRefresh(this@MainActivity)
                        render()
                    }
                }
                val btAutoTextCol = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                }
                btAutoTextCol.addView(text(
                    tr(
                        "🔋 Auto-buscar solo por Bluetooth",
                        "🔋 Auto-scan only on car Bluetooth",
                        "🔋 Nur bei Auto-Bluetooth suchen",
                        "🔋 Cerca solo con Bluetooth auto",
                        "🔋 Procurar só com Bluetooth do carro",
                    ),
                    13f,
                    if (btAutoOn) OK else TEXT,
                    bold = true,
                ))
                btAutoTextCol.addView(text(
                    tr(
                        "Sin notificación fija en casa: arranca al subir al coche y se para al bajar.",
                        "No sticky notification at home: starts in the car and stops when you leave.",
                        "Keine Dauerbenachrichtigung: startet im Auto und stoppt beim Aussteigen.",
                        "Nessuna notifica fissa: si avvia in auto e si ferma quando scendi.",
                        "Sem notificação fixa em casa: inicia no carro e para ao sair.",
                    ),
                    11f,
                    DIM,
                ).apply { setPadding(0, dp(2), dp(8), 0) })
                btAutoRow.addView(btAutoTextCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                btAutoRow.addView(TextView(this@MainActivity).apply {
                    text = if (btAutoOn) "ON" else "OFF"
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(if (btAutoOn) ON_ACCENT else DIM)
                    background = if (btAutoOn) rounded(ACCENT, dp(12)) else rounded(SURFACE_TOP, dp(12), OUTLINE)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                })
                addView(btAutoRow)
            }

            // Permisos pendientes: solo aparece si falta alguno
            val missingNotif = Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)
            val missingBt = Build.VERSION.SDK_INT >= 31 && !has(Manifest.permission.BLUETOOTH_CONNECT)
            val missingOverlay = !Settings.canDrawOverlays(this@MainActivity)
            val pm = getSystemService(PowerManager::class.java)
            val missingBattery = pm?.isIgnoringBatteryOptimizations(packageName) != true

            if (missingBt || missingNotif || missingOverlay || missingBattery) {
                val permBox = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(BG, dp(14), WARN)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(10)
                    }
                }
                permBox.addView(text(
                    tr("⚠️ Permisos recomendados:", "⚠️ Recommended permissions:", "⚠️ Empfohlene Berechtigungen:", "⚠️ Permessi consigliati:", "⚠️ Permissões recomendadas:"),
                    13f, WARN, bold = true,
                ))
                if (missingBt) {
                    permBox.addView(permRow(tr("Bluetooth cercano", "Nearby Bluetooth", "Bluetooth in der Nähe", "Bluetooth nelle vicinanze", "Bluetooth próximo"), false) {
                        val btPerms = if (Build.VERSION.SDK_INT >= 31) {
                            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                        } else {
                            arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                        requestPermissions(btPerms, REQ_PERMS)
                    })
                }
                if (missingNotif) {
                    permBox.addView(permRow(tr("Notificaciones", "Notifications", "Benachrichtigungen", "Notifiche", "Notificações"), false) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_PERMS)
                    })
                }
                if (missingOverlay) {
                    permBox.addView(permRow(tr("Abrir Maps automático", "Auto-open Maps", "Maps automatisch öffnen", "Apri Maps automaticamente", "Abrir Maps automático"), false) {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    })
                }
                if (missingBattery) {
                    permBox.addView(permRow(tr("Sin ahorro batería", "Unrestricted battery", "Keine Akku-Optimierung", "Batteria senza restrizioni", "Sem poupança bateria"), false) {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                        }.onFailure { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                    })
                }
                addView(permBox)
            }

            if (!prefs.isPaired) {
                addView(text(
                    tr(
                        "En el coche pulsa «📱 Companion» y escanea el QR (recomendado) o escribe el PIN de 6 cifras:",
                        "In your car tap «📱 Companion» and scan the QR code (recommended) or enter the 6-digit PIN:",
                        "Tippe im Auto auf «📱 Companion» und scanne den QR-Code (empfohlen) oder gib die 6-stellige PIN ein:",
                        "No carro toca em «📱 Companion» e lê o código QR (recomendado) ou introduz o PIN de 6 dígitos:",
                    ),
                    13f, DIM,
                ).apply { setPadding(0, dp(12), 0, dp(8)) })

                addView(pill(
                    tr("📷 Escanear QR del coche", "📷 Scan car QR code", "📷 Fahrzeug-QR scannen", "📷 Scansiona il QR dell'auto", "📷 Ler QR do carro"),
                    primary = true,
                ) {
                    launchQrScanner()
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(10) })

                val codeInput = buildPairCodeInput()
                addView(codeInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))
                addView(pill(
                    tr("🔗 Vincular con PIN", "🔗 Pair with PIN", "🔗 Mit PIN koppeln", "🔗 Associa con PIN", "🔗 Emparelhar com PIN"),
                    primary = false,
                ) {
                    applyPairingInput(codeInput.text?.toString()?.trim().orEmpty(), fromQr = false)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply { topMargin = dp(8) })
            } else {
                addView(row(
                    pill(
                        if (s.phase == BridgeState.Phase.STOPPED) {
                            tr("▶ Conectar", "▶ Connect", "▶ Verbinden", "▶ Connetti", "▶ Ligar")
                        } else {
                            tr("🔄 Reconectar", "🔄 Reconnect", "🔄 Neu verbinden", "🔄 Riconnetti", "🔄 Religar")
                        },
                        primary = s.phase != BridgeState.Phase.CONNECTED,
                    ) {
                        if (!prefs.useBluetooth && !prefs.useWifi) prefs.useBluetooth = true
                        prefs.enabled = true
                        BridgeService.reconnectNow(this@MainActivity)
                        CompanionWidgetUpdater.forceRefresh(this@MainActivity)
                        render()
                    },
                    pill(tr("⏸ Pausar", "⏸ Pause", "⏸ Pausieren", "⏸ Pausa", "⏸ Pausar")) {
                        prefs.enabled = false
                        BridgeService.stop(this@MainActivity)
                        CompanionWidgetUpdater.forceRefresh(this@MainActivity)
                        render()
                    },
                ).apply { setPadding(0, dp(12), 0, 0) })

                addView(
                    pill(
                        tr(
                            "🛋️ Configurar C10 desde el sofá",
                            "🛋️ Configure C10 from the couch",
                            "🛋️ C10 vom Sofa aus einrichten",
                            "🛋️ Configurar C10 do sofá",
                        ),
                    ) { showConfigSyncDialog() },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(8)
                    },
                )
                addView(text(
                    tr(
                        "Envía Home Assistant, tu lista IPTV y el color de barra lateral al coche sin teclear en la pantalla.",
                        "Send Home Assistant, your IPTV playlist and sidebar color to the car without typing on the car screen.",
                        "Sende Home Assistant, IPTV-Liste und Seitenleistenfarbe ans Auto, ohne dort zu tippen.",
                        "Envia Home Assistant, a tua lista IPTV e a cor da barra lateral sem digitar no ecrã do carro.",
                    ),
                    11.5f, FAINT,
                ).apply { setPadding(dp(4), dp(4), dp(4), 0) })

                addView(row(
                    pill(tr("📷\nLeer QR", "📷\nScan QR", "📷\nQR-Code", "📷\nLeggi QR", "📷\nLer QR")) { launchQrScanner() }.apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                    },
                    pill(tr("🔑\nPIN manual", "🔑\nManual PIN", "🔑\nPIN", "🔑\nPIN manuale", "🔑\nPIN manual")) { showManualRepairDialog() }.apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                    },
                    pill(tr("🗑\nOlvidar", "🗑\nForget", "🗑\nEntfernen", "🗑\nDimentica", "🗑\nEsquecer")) { confirmForget() }.apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                        setPadding(dp(8), dp(10), dp(8), dp(10))
                    },
                ).apply { setPadding(0, dp(10), 0, 0) })
            }
        })

        // ======================================================================================
        // TARJETA 1B · ACTUALIZAR QONECTA UNIT EN EL COCHE (OTA 1 TOQUE)
        // ======================================================================================
        root.addView(card().apply {
            visibility = if (connectionPage == 1) View.VISIBLE else View.GONE
            addView(text(
                tr(
                    "🚀 Actualizar Qonecta Unit (en el coche)",
                    "🚀 Update Qonecta Unit (in the car)",
                    "🚀 Qonecta Unit aktualisieren (im Auto)",
                    "🚀 Aggiorna Qonecta Unit (in auto)",
                    "🚀 Atualizar Qonecta Unit (no carro)",
                ),
                16.5f, ACCENT, bold = true,
            ))

            val verInfo = if (s.phase == BridgeState.Phase.CONNECTED && s.carAppVersion.isNotBlank()) {
                tr(
                    "Versión actual en el coche: v${s.carAppVersion}. ",
                    "Current car version: v${s.carAppVersion}. ",
                    "Aktuelle Version im Fahrzeug: v${s.carAppVersion}. ",
                    "Versione attuale in auto: v${s.carAppVersion}. ",
                    "Versão atual no carro: v${s.carAppVersion}. ",
                )
            } else {
                ""
            }
            val pendingUnit = UnitUpdateNotice.pendingUpdate(this@MainActivity)
            if (pendingUnit.isNotEmpty()) {
                addView(text(
                    tr(
                        "⬆️ Nueva en qonecta.app: v$pendingUnit (en el coche: v${UnitUpdateNotice.carVersion(this@MainActivity)})",
                        "⬆️ New on qonecta.app: v$pendingUnit (in the car: v${UnitUpdateNotice.carVersion(this@MainActivity)})",
                        "⬆️ Neu auf qonecta.app: v$pendingUnit (im Auto: v${UnitUpdateNotice.carVersion(this@MainActivity)})",
                        "⬆️ Nuova su qonecta.app: v$pendingUnit (in auto: v${UnitUpdateNotice.carVersion(this@MainActivity)})",
                        "⬆️ Nova em qonecta.app: v$pendingUnit (no carro: v${UnitUpdateNotice.carVersion(this@MainActivity)})",
                        "⬆️ qonecta.app 有新版本：v$pendingUnit（车上：v${UnitUpdateNotice.carVersion(this@MainActivity)}）",
                    ),
                    13f, OK, bold = true,
                ).apply { setPadding(0, dp(6), 0, 0) })
            }
            addView(text(
                verInfo + tr(
                    "Envía el .apk por Wi-Fi Direct (~2 s) o Bluetooth al coche, verifica SHA-256, lo guarda en Descargas/QonectaUnit/ y abre Archivos en la pantalla para instalar con un toque.",
                    "Beams the .apk via Wi-Fi Direct (~2 s) or Bluetooth to your car, verifies SHA-256, saves it to Downloads/QonectaUnit/ and opens the car's File Explorer to install.",
                    "Sendet die .apk per Wi-Fi Direct (~2 s) oder Bluetooth ans Auto, prüft SHA-256, speichert sie unter Downloads/QonectaUnit/ und öffnet den Datei-Explorer zur Installation.",
                    "Invia il file .apk via Wi-Fi Direct (~2 s) o Bluetooth all'auto, verifica SHA-256, lo salva in Download/QonectaUnit/ e apre il File Explorer per l'installazione.",
                    "Envia o .apk por Wi-Fi Direct (~2 s) ou Bluetooth para o carro, verifica SHA-256, guarda em Transferências/QonectaUnit/ e abre o Explorador para instalar.",
                ),
                12.5f, DIM,
            ).apply { setPadding(0, dp(4), 0, dp(10)) })

            if (s.otaStatusMessage.isNotBlank()) {
                val msgColor = when {
                    s.otaInProgress -> ACCENT
                    s.otaLastOk == true -> OK
                    s.otaLastOk == false -> WARN
                    else -> TEXT
                }
                addView(text(s.otaStatusMessage, 13f, msgColor, bold = true).apply {
                    background = rounded(BG, dp(12), msgColor)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(10) }
                })
            }

            if (s.otaInProgress) {
                addView(row(
                    pill(
                        tr(
                            "✖ Cancelar envío",
                            "✖ Cancel transfer",
                            "✖ Übertragung abbrechen",
                            "✖ Annulla invio",
                            "✖ Cancelar envio",
                            "✖ 取消发送",
                        ),
                    ) { BridgeService.cancelApkPush() },
                ))
            }

            addView(row(
                pill(
                    tr(
                        "📦 Enviar APK del móvil",
                        "📦 Send APK from phone",
                        "📦 APK vom Handy senden",
                        "📦 Invia APK dal telefono",
                        "📦 Enviar APK do telemóvel",
                    ),
                    primary = s.phase == BridgeState.Phase.CONNECTED && !s.otaInProgress,
                ) { launchOtaApkPicker() },
                pill(
                    tr(
                        "🌐 Buscar en qonecta.app",
                        "🌐 Check qonecta.app",
                        "🌐 Auf qonecta.app suchen",
                        "🌐 Cerca su qonecta.app",
                        "🌐 Procurar em qonecta.app",
                    ),
                ) { showOtaHubDialog() },
            ))
        })

        // ======================================================================================
        // TARJETA 1C · ACTUALIZACIONES DE QONECTA COMPANION (MÓVIL · OTA DESDE qonecta.app)
        // ======================================================================================
        root.addView(card().apply {
            visibility = if (connectionPage == 1) View.VISIBLE else View.GONE
            addView(text(
                tr(
                    "📲 Actualizaciones de Qonecta Companion",
                    "📲 Qonecta Companion Updates",
                    "📲 Qonecta-Companion-Updates",
                    "📲 Aggiornamenti Qonecta Companion",
                    "📲 Atualizações Qonecta Companion",
                ),
                16.5f, ACCENT, bold = true,
            ))
            addView(text(
                tr(
                    "Versión instalada: v$appVer · Comprueba automáticamente en qonecta.app cada 6 h y descarga sin entrar en la web.",
                    "Installed: v$appVer · Checks qonecta.app automatically every 6 h and downloads right here.",
                    "Installiert: v$appVer · Prüft alle 6 Std. automatisch auf qonecta.app und lädt direkt herunter.",
                    "Installata: v$appVer · Controlla automaticamente ogni 6 ore su qonecta.app e scarica in-app.",
                    "Instalada: v$appVer · Verifica automaticamente em qonecta.app a cada 6 h e transfere aqui.",
                ),
                12.5f, DIM,
            ).apply { setPadding(0, dp(4), 0, dp(10)) })

            val pendingRel = availableAppUpdate
            if (pendingRel != null) {
                addView(text(
                    tr(
                        "✨ Nueva versión v${pendingRel.cleanVersion} disponible (${String.format(java.util.Locale.getDefault(), "%.1f", pendingRel.sizeMb)} MB)",
                        "✨ New version v${pendingRel.cleanVersion} available (${String.format(java.util.Locale.getDefault(), "%.1f", pendingRel.sizeMb)} MB)",
                        "✨ Neue Version v${pendingRel.cleanVersion} verfügbar (${String.format(java.util.Locale.getDefault(), "%.1f", pendingRel.sizeMb)} MB)",
                        "✨ Nuova versione v${pendingRel.cleanVersion} disponibile (${String.format(java.util.Locale.getDefault(), "%.1f", pendingRel.sizeMb)} MB)",
                        "✨ Nova versão v${pendingRel.cleanVersion} disponível (${String.format(java.util.Locale.getDefault(), "%.1f", pendingRel.sizeMb)} MB)",
                    ),
                    13f, ACCENT, bold = true,
                ).apply {
                    background = rounded(BG, dp(12), ACCENT)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(10) }
                    isClickable = true
                    setOnClickListener { showCompanionUpdateDialog(pendingRel) }
                })
            } else if (appUpdateStatusText.isNotBlank()) {
                val stColor = when {
                    appUpdateChecking -> ACCENT
                    appUpdateStatusText.startsWith("✓") -> OK
                    else -> WARN
                }
                addView(text(appUpdateStatusText, 12.5f, stColor, bold = true).apply {
                    background = rounded(BG, dp(12), stColor)
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = dp(10) }
                })
            }

            val checkLabel = if (appUpdateChecking) {
                tr("⏳ Buscando…", "⏳ Checking…", "⏳ Suche…", "⏳ Controllo…", "⏳ A procurar…")
            } else {
                tr("🔄 Buscar actualizaciones", "🔄 Check for updates", "🔄 Nach Updates suchen", "🔄 Cerca aggiornamenti", "🔄 Procurar atualizações")
            }
            if (pendingRel != null) {
                addView(row(
                    pill(
                        tr(
                            "⬇ Instalar v${pendingRel.cleanVersion}",
                            "⬇ Install v${pendingRel.cleanVersion}",
                            "⬇ v${pendingRel.cleanVersion} installieren",
                            "⬇ Installa v${pendingRel.cleanVersion}",
                            "⬇ Instalar v${pendingRel.cleanVersion}",
                        ),
                        primary = true,
                    ) { showCompanionUpdateDialog(pendingRel) },
                    pill(checkLabel) { if (!appUpdateChecking) runCompanionUpdateCheck(force = true) },
                ))
            } else {
                addView(pill(checkLabel, primary = !appUpdateChecking) {
                    if (!appUpdateChecking) runCompanionUpdateCheck(force = true)
                })
            }
        })

        // ======================================================================================
        // TARJETA 2 · WIDGET DE PANTALLA DE INICIO (COMO QONECTA+)
        // ======================================================================================
        root.addView(card().apply {
            visibility = if (connectionPage == 2) View.VISIBLE else View.GONE
            addView(text(
                tr("📱 Widget en tu pantalla de inicio", "📱 Home Screen Widget", "📱 Startbildschirm-Widget", "📱 Widget per la schermata Home", "📱 Widget no ecrã inicial"),
                16.5f, ACCENT, bold = true,
            ))
            addView(text(
                tr(
                    "Controla tu C10 sin abrir la app: botón de conexión, batería en vivo, cerrar/abrir inteligente, maletero, clima, localizar y órdenes por voz (4×3, 4×2 y 2×2).",
                    "Control your C10 right from your home screen: live battery, link toggle, smart lock/unlock, trunk, climate, locate & voice commands (4×3, 4×2 & 2×2).",
                    "Steuere deinen C10 direkt vom Startbildschirm: Akku, Verbindung, Schloss, Kofferraum, Klima, Ortung & Sprache (4×3, 4×2 & 2×2).",
                    "Controla o teu C10 no ecrã inicial: bateria em direto, ligação, trancar/abrir, bagageira, clima, localizar e voz (4×3, 4×2 e 2×2).",
                ),
                13f, DIM,
            ).apply { setPadding(0, dp(4), 0, dp(10)) })

            addView(pill(
                tr("➕ Añadir widget a la pantalla de inicio", "➕ Add widget to home screen", "➕ Widget zum Startbildschirm hinzufügen", "➕ Aggiungi widget alla schermata Home", "➕ Adicionar widget ao ecrã inicial"),
                primary = true,
            ) {
                CompanionWidgetUpdater.requestPin(this@MainActivity)
            })
        })

        // ======================================================================================
        // TARJETA 3 · SOPORTE, LOGS Y COMUNIDAD (qonecta.app)
        // ======================================================================================
        root.addView(card().apply {
            visibility = if (connectionPage == 2) View.VISIBLE else View.GONE
            addView(text(
                tr("📋 Soporte, Logs y Comunidad", "📋 Support, Logs & Community", "📋 Support, Logs & Community", "📋 Supporto, Log e Community", "📋 Suporte, Logs e Comunidade"),
                16.5f, TEXT, bold = true,
            ))
            addView(text(
                tr(
                    "Si necesitas reportar un fallo en qonecta.app, exporta los registros privados (sin contraseñas ni VIN) en un toque:",
                    "Need to report an issue on qonecta.app? Export redacted logs (no passwords or VIN) in one tap:",
                    "Fehler auf qonecta.app melden? Exportiere bereinigte Logs (ohne Passwörter/FIN) mit einem Tipp:",
                    "Precisas de reportar uma falha em qonecta.app? Exporta registos privados (sem palavras-passe nem VIN) num toque:",
                ),
                12.5f, DIM,
            ).apply { setPadding(0, dp(4), 0, dp(8)) })

            val quickLogsStatusTv = text("", 13f, ACCENT, bold = true).apply {
                visibility = View.GONE
                setPadding(0, 0, 0, dp(8))
            }
            addView(quickLogsStatusTv)

            addView(row(
                pill(
                    tr("📥 Logs del coche", "📥 Car logs", "📥 Auto-Logs", "📥 Log auto", "📥 Logs carro"),
                    primary = s.phase == BridgeState.Phase.CONNECTED,
                ) {
                    quickLogsStatusTv.visibility = View.VISIBLE
                    if (s.phase == BridgeState.Phase.CONNECTED) {
                        quickLogsStatusTv.text = tr(
                            "⏳ Solicitando registros en vivo a Qonecta Unit…",
                            "⏳ Requesting live logs from Qonecta Unit…",
                            "⏳ Fordere Live-Protokolle von Qonecta Unit an…",
                            "⏳ A solicitar registos em direto ao Qonecta Unit…",
                        )
                        quickLogsStatusTv.setTextColor(ACCENT)
                        BridgeService.requestUnitLogs(this@MainActivity, maxLines = 800) { res ->
                            res.onSuccess { (file, msg) ->
                                val kb = (file.length() / 1024L).coerceAtLeast(1L)
                                quickLogsStatusTv.text = "✓ ${msg.fileName} ($kb KB)"
                                quickLogsStatusTv.setTextColor(OK)
                                showUnitLogsDialog(file, msg.logText)
                            }.onFailure { err ->
                                quickLogsStatusTv.text = "⚠️ ${err.message}"
                                quickLogsStatusTv.setTextColor(WARN)
                            }
                        }
                    } else {
                        val cached = CompanionLogStore.loadLastSavedUnitLog(this@MainActivity)
                        if (cached != null) {
                            val text = runCatching { cached.readText(Charsets.UTF_8) }.getOrDefault("")
                            val kb = (cached.length() / 1024L).coerceAtLeast(1L)
                            val whenStr = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault())
                                .format(java.util.Date(cached.lastModified()))
                            quickLogsStatusTv.text = tr(
                                "✓ Último log guardado del coche ($whenStr · $kb KB)",
                                "✓ Last saved car log ($whenStr · $kb KB)",
                                "✓ Letztes gespeichertes Auto-Log ($whenStr · $kb KB)",
                                "✓ Último log guardado do carro ($whenStr · $kb KB)",
                            )
                            quickLogsStatusTv.setTextColor(OK)
                            showUnitLogsDialog(cached, text)
                        } else {
                            quickLogsStatusTv.text = tr(
                                "⚠️ Sin conexión con el coche ni logs previos guardados. Conéctate una vez al C10 y se sincronizarán solos.",
                                "⚠️ Car offline and no previous logs saved yet. Connect once to your C10 and they will auto-sync.",
                                "⚠️ Fahrzeug offline und noch keine gespeicherten Logs. Einmal mit dem C10 verbinden.",
                                "⚠️ Carro offline e sem logs guardados. Liga-te uma vez ao C10 para sincronizar.",
                            )
                            quickLogsStatusTv.setTextColor(WARN)
                        }
                    }
                },
                pill(tr("📱 Log Companion", "📱 Companion log", "📱 Companion-Log", "📱 Log Companion", "📱 Log Companion")) {
                    exportCompanionOwnLogs(quickLogsStatusTv)
                },
            ))

            val liveLabRow = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(BG, dp(12), OUTLINE)
                setPadding(dp(12), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) }
            }
            val liveCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            liveCol.addView(text(
                "📡 Logs en vivo al PC (Tailscale · 25 s)",
                12.5f, TEXT, bold = true,
            ))
            val liveStatusDetail = if (TailscaleLabLogger.lastStatus.isNotBlank()) {
                "${prefs.labLiveLogUrl} · ${TailscaleLabLogger.lastStatus}"
            } else {
                prefs.labLiveLogUrl
            }
            liveCol.addView(text(liveStatusDetail, 11f, DIM))
            liveLabRow.addView(liveCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            })
            val pingBtn = TextView(this@MainActivity).apply {
                text = "Ping PC"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(ACCENT)
                background = rounded(SURFACE_TOP, dp(10), ACCENT)
                setPadding(dp(9), dp(5), dp(9), dp(5))
                isClickable = true
                setOnClickListener {
                    TailscaleLabLogger.pingAsync(this@MainActivity) { _, msg ->
                        toast(msg)
                        render()
                    }
                }
            }
            liveLabRow.addView(pingBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = dp(6) })
            @Suppress("DEPRECATION")
            val liveSwitch = android.widget.Switch(this@MainActivity).apply {
                isChecked = prefs.labLiveLogEnabled
                thumbTintList = android.content.res.ColorStateList.valueOf(if (isChecked) ACCENT else DIM)
                trackTintList = android.content.res.ColorStateList.valueOf(if (isChecked) CompanionLook.c.accentSoft else OUTLINE)
                setOnCheckedChangeListener { _, checked ->
                    prefs.labLiveLogEnabled = checked
                    thumbTintList = android.content.res.ColorStateList.valueOf(if (checked) ACCENT else DIM)
                    trackTintList = android.content.res.ColorStateList.valueOf(if (checked) CompanionLook.c.accentSoft else OUTLINE)
                }
            }
            liveLabRow.addView(liveSwitch)
            if (TailscaleLabLogger.AVAILABLE) addView(liveLabRow)
            if (TailscaleLabLogger.AVAILABLE) {
                addView(row(
                    pill("🔬 Laboratorio del coche", primary = s.phase == BridgeState.Phase.CONNECTED) {
                        CarLabDialog(this@MainActivity).show()
                    },
                ).apply { setPadding(0, dp(10), 0, 0) })
            }

            addView(row(
                pill("🌐 qonecta.app") { openExternalUrl("https://qonecta.app") },
                // #105: this used to open the Unit+ Extended manual. There is no Companion manual;
                // the Companion page (modes, comparison, linking steps) is its guide.
                pill("📖 " + tr("Guía Companion", "Companion guide", "Companion-Anleitung", "Guida Companion", "Guia Companion")) {
                    openExternalUrl("https://qonecta.app/companion")
                },
            ).apply { setPadding(0, dp(10), 0, 0) })

            addView(row(
                pill("💙 PayPal") { openExternalUrl(SupportLook.PAYPAL_URL) },
                *(if (KOFI_ENABLED) arrayOf<View>(pill("☕ Ko-fi") { openExternalUrl(SupportLook.KOFI_URL) }) else emptyArray()),
            ).apply { setPadding(0, dp(8), 0, 0) })

            addView(TextView(this@MainActivity).apply {
                text = "⚠️ " + legalDisclaimerTitle() + "  ·  " + tr("Ver aviso →", "Read disclaimer →", "Hinweis lesen →", "Leggi l'avvertenza →", "Ver aviso →")
                setTextColor(WARN)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(2))
                isClickable = true
                setOnClickListener { showLegalDisclaimerReadOnlyDialog() }
            })
        })
    }

    // ------------------------------------------------------------------------------------------
    // Diálogos y acciones
    // ------------------------------------------------------------------------------------------

    private fun showManualRepairDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }
        var dlgRef: AlertDialog? = null
        box.addView(pill(
            tr("📷 Escanear QR del coche", "📷 Scan car QR code", "📷 Fahrzeug-QR scannen", "📷 Scansiona il QR dell'auto", "📷 Ler QR do carro"),
            primary = true,
        ) {
            dlgRef?.dismiss()
            launchQrScanner()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply { bottomMargin = dp(12) })
        box.addView(text(
            tr(
                "O introduce el PIN de 6 cifras mostrado en Qonecta Unit del coche:",
                "Or enter the 6-digit PIN shown in Qonecta Unit on the car:",
                "Oder gib die 6-stellige PIN aus Qonecta Unit im Fahrzeug ein:",
                "Ou introduz o PIN de 6 dígitos do Qonecta Unit no carro:",
            ),
            13f, DIM,
        ).apply { setPadding(0, 0, 0, dp(8)) })
        val codeInput = buildPairCodeInput()
        box.addView(codeInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)))
        dlgRef = AlertDialog.Builder(this)
            .setTitle(tr("🔑 Re-emparejar con el coche", "🔑 Re-pair with car", "🔑 Neu koppeln", "🔑 Associa di nuovo l'auto", "🔑 Reemparelhar com o carro"))
            .setView(box)
            .setPositiveButton(tr("Vincular", "Pair", "Koppeln", "Associa", "Emparelhar")) { _, _ ->
                applyPairingInput(codeInput.text?.toString()?.trim().orEmpty(), fromQr = false)
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    private fun showLegalDisclaimerReadOnlyDialog() {
        AlertDialog.Builder(this)
            .setTitle("⚠️ " + legalDisclaimerTitle())
            .setMessage(legalDisclaimerBody())
            .setPositiveButton(tr("Entendido", "OK", "Verstanden", "OK", "Entendido"), null)
            .show()
    }

    private fun buildPairCodeInput(): EditText = EditText(this).apply {
        tag = PAIR_INPUT_TAG
        setOnFocusChangeListener { _, has -> if (!has && renderWaitingForPin) root.post { render() } }
        hint = "000000"
        setHintTextColor(FAINT)
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        typeface = Typeface.MONOSPACE
        letterSpacing = 0.16f
        gravity = Gravity.CENTER
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        filters = arrayOf(InputFilter.LengthFilter(220))
        background = rounded(SURFACE_TOP, dp(14), OUTLINE)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        if (draftPairCode.isNotEmpty()) {
            setText(draftPairCode)
            setSelection(draftPairCode.length)
        }
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                draftPairCode = s?.toString().orEmpty()
            }
        })
    }

    private fun showLanguagePickerDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, dp(20), OUTLINE)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        box.addView(text("🌐 Idioma · Language · Sprache", 18.5f, ACCENT, bold = true))
        box.addView(text(
            tr(
                "Elige el idioma de Qonecta Companion y del widget de pantalla de inicio:",
                "Choose the language for Qonecta Companion and the home screen widget:",
                "Wähle die Sprache für Qonecta Companion und das Startbildschirm-Widget:",
                "Escolhe o idioma do Qonecta Companion e do widget de ecrã inicial:",
            ),
            13.5f, DIM,
        ).apply { setPadding(0, dp(6), 0, dp(12)) })

        val sys = CompanionI18n.systemLang()
        val isAuto = CompanionI18n.isAutoMode()
        val cur = CompanionI18n.currentLang()

        data class LangOption(val code: String, val label: String, val active: Boolean)
        val options = listOf(
            LangOption(
                "",
                "🌐 ${tr("Automático (sistema)", "Automatic (system)", "Automatisch (System)", "Automatico (sistema)", "Automático (sistema)")} · ${sys.flag} ${sys.nativeName}",
                isAuto,
            ),
            LangOption("es", "🇪🇸 Español", !isAuto && cur == CompanionI18n.Lang.ES),
            LangOption("en", "🇬🇧 English", !isAuto && cur == CompanionI18n.Lang.EN),
            LangOption("de", "🇩🇪 Deutsch", !isAuto && cur == CompanionI18n.Lang.DE),
            LangOption("it", "🇮🇹 Italiano", !isAuto && cur == CompanionI18n.Lang.IT),
            LangOption("pt", "🇵🇹 Português", !isAuto && cur == CompanionI18n.Lang.PT),
            LangOption("zh", "🇨🇳 简体中文", !isAuto && cur == CompanionI18n.Lang.ZH),
            LangOption("fr", "🇫🇷 Français", !isAuto && cur == CompanionI18n.Lang.FR),
        )

        var dialogRef: AlertDialog? = null
        options.forEachIndexed { idx, opt ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (opt.active) rounded(SURFACE_TOP, dp(14), ACCENT) else rounded(BG, dp(14), OUTLINE)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) topMargin = dp(8)
                }
                isClickable = true
                setOnClickListener {
                    prefs.appLang = opt.code
                    CompanionCloud.refreshMeta()
                    MyCarTab.push3d()
                    CompanionWidgetUpdater.forceRefresh(this@MainActivity)
                    dialogRef?.dismiss()
                    render()
                    toast(
                        tr(
                            "🇪🇸 Idioma configurado en Español",
                            "🇬🇧 Language set to English",
                            "🇩🇪 Sprache auf Deutsch eingestellt",
                            "🇮🇹 Lingua impostata su Italiano",
                            "🇵🇹 Idioma definido para Português",
                            "🇨🇳 语言已设为简体中文",
                        ),
                    )
                }
            }
            item.addView(
                text(opt.label, 15f, if (opt.active) ACCENT else TEXT, bold = true),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (opt.active) item.addView(text("✓", 17f, ACCENT, bold = true))
            box.addView(item)
        }

        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setNegativeButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .create()
        dialogRef = dlg
        dlg.window?.setBackgroundDrawable(rounded(SURFACE, dp(20), OUTLINE))
        dlg.show()
    }

    @Deprecated("Deprecated in Java")
    private var carAssociationOfferedThisSession = false

    /**
     * Offers, once, to associate the car with Android so the Companion connects by itself when the
     * car's Bluetooth appears, with the app closed. Re-arms presence observation when it already exists.
     */
    private fun maybeOfferCarAssociation() {
        if (!CarAssociation.isSupported() || !prefs.isPaired) return
        val address = prefs.carBtAddress?.takeIf { it.isNotBlank() } ?: return
        if (CarAssociation.isAssociated(this, address)) {
            CarAssociation.ensureObserving(this, address)
            return
        }
        if (carAssociationOfferedThisSession) return
        val declinedAgo = System.currentTimeMillis() - prefs.carAssociationDeclinedAtMs
        if (prefs.carAssociationDeclinedAtMs > 0L && declinedAgo < 7L * 24 * 3600_000L) return
        carAssociationOfferedThisSession = true
        val car = prefs.carBtName?.takeIf { it.isNotBlank() } ?: tr("tu coche", "your car", "dein Fahrzeug", "la tua auto", "o teu carro")
        AlertDialog.Builder(this)
            .setTitle(tr("🔗 Conexión automática", "🔗 Automatic connection", "🔗 Automatische Verbindung", "🔗 Connessione automatica", "🔗 Ligação automática"))
            .setMessage(
                tr(
                    "Para que Companion se conecte solo con Qonecta Unit al subir al coche, aunque la app esté cerrada, Android necesita que asocies «$car» con Companion. Solo se pide una vez.",
                    "For Companion to connect to Qonecta Unit by itself when you get in the car, even with the app closed, Android needs you to associate «$car» with Companion. Asked only once.",
                    "Damit Companion sich beim Einsteigen von selbst mit Qonecta Unit verbindet, auch bei geschlossener App, musst du «$car» einmalig mit Companion verknüpfen.",
                    "Para o Companion se ligar sozinho ao Qonecta Unit ao entrar no carro, mesmo com a app fechada, o Android precisa que associes «$car» ao Companion. Só é pedido uma vez.",
                )
            )
            .setPositiveButton(tr("Asociar", "Associate", "Verknüpfen", "Associa", "Associar")) { _, _ ->
                CarAssociation.request(this, address) { ok -> runOnUiThread { onCarAssociationResult(ok) } }
            }
            .setNegativeButton(tr("Ahora no", "Not now", "Nicht jetzt", "Non ora", "Agora não")) { _, _ ->
                prefs.carAssociationDeclinedAtMs = System.currentTimeMillis()
            }
            .show()
    }

    private fun onCarAssociationResult(ok: Boolean) {
        if (ok) {
            prefs.carAssociationDeclinedAtMs = 0L
            toast(tr(
                "✅ Coche asociado: Companion se conectará solo al subir al coche",
                "✅ Car associated: Companion will connect by itself in the car",
                "✅ Fahrzeug verknüpft: Companion verbindet sich im Auto von selbst",
                "✅ Carro associado: o Companion liga-se sozinho no carro",
            ))
        } else {
            prefs.carAssociationDeclinedAtMs = System.currentTimeMillis()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CarAssociation.REQ_ASSOCIATE) {
            val address = prefs.carBtAddress
            // Android 13+ also reports through onAssociationCreated; this covers Android 12 and a cancel.
            if (!address.isNullOrBlank()) {
                val ok = CarAssociation.onActivityResult(this, address, resultCode)
                if (Build.VERSION.SDK_INT < 33 || !ok) onCarAssociationResult(ok)
            }
            return
        }
        if (requestCode == REQ_QR_SCAN && resultCode == RESULT_OK) {
            val qrRaw = data?.getStringExtra(QrScannerActivity.EXTRA_QR_RAW)?.trim().orEmpty()
            if (qrRaw.isNotEmpty()) {
                applyPairingInput(qrRaw, fromQr = true)
            }
            return
        }
        if (OwnCarPhoto.onResult(this, requestCode, resultCode, data) { render() }) return
        if (requestCode == MyCarTab.REQ_CERT && resultCode == RESULT_OK) {
            MyCarTab.onCertPicked(this, data) { render() }
            return
        }
        if (requestCode == ChargeSessionJournal.REQ_RESTORE_BACKUP) {
            if (resultCode == RESULT_OK) LeapCompanionHub.onChargeBackupPicked(this, data?.data) { render() }
            return
        }
        if (requestCode == REQ_PICK_OTA_APK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            sendPickedUriToCar(uri)
        }
    }

    private fun pickBondedDevice() {
        if (Build.VERSION.SDK_INT >= 31 && !has(Manifest.permission.BLUETOOTH_CONNECT)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_PERMS)
            toast(tr(
                "Da permiso de Dispositivos cercanos y vuelve a pulsar",
                "Grant Nearby devices permission and tap again",
                "Bitte Berechtigung „Geräte in der Nähe“ erteilen und erneut tippen",
                "Conceda permissão de Dispositivos próximos e toque novamente",
            ))
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        val bonded = runCatching { adapter?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        if (bonded.isEmpty()) {
            toast(tr(
                "No hay dispositivos Bluetooth emparejados en el móvil",
                "No paired Bluetooth devices found on this phone",
                "Keine gekoppelten Bluetooth-Geräte auf diesem Smartphone gefunden",
                "Não há dispositivos Bluetooth emparelhados neste telemóvel",
            ))
            return
        }
        val unnamed = tr("Sin nombre", "Unnamed", "Unbenannt", "Senza nome", "Sem nome")
        val labels = bonded.map { d -> "${runCatching { d.name }.getOrNull() ?: unnamed}\n${d.address}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(tr("¿Cuál es tu coche?", "Which one is your car?", "Welches Gerät ist dein Fahrzeug?", "Qual è la tua auto?", "Qual é o teu carro?"))
            .setItems(labels) { _, i ->
                val d = bonded[i]
                prefs.carBtAddress = d.address
                prefs.carBtName = runCatching { d.name }.getOrNull()
                render()
                CompanionWidgetUpdater.forceRefresh(this)
                if (prefs.isPaired && prefs.enabled &&
                    (BridgeState.current.phase != BridgeState.Phase.STOPPED ||
                        !prefs.bluetoothTriggeredScan ||
                        CarBluetoothMonitor.isCarBtConnectedSync(this, prefs))
                ) {
                    BridgeService.reconnectNow(this)
                }
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    private fun showSupportDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, dp(20), OUTLINE)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        box.addView(text(
            tr(
                "Apoyar Qonecta · por CharlysEV",
                "Support Qonecta · by CharlysEV",
                "Qonecta unterstützen · von CharlysEV",
                "Sostieni Qonecta · di CharlysEV",
                "Apoiar o Qonecta · por CharlysEV",
                "支持 Qonecta · 作者 CharlysEV",
            ),
            19f, SupportLook.text, bold = true,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(10)
            setCompoundDrawablesWithIntrinsicBounds(BeatingHeart(SupportLook.heart, dp(28)), null, null, null)
        })
        box.addView(text(
            tr(
                "Qonecta Unit y Companion son gratis, sin anuncios y sin suscripciones.\n\nSi te sirven, un aporte del tamaño que quieras ayuda a que sigan creciendo:",
                "Qonecta Unit and Companion are free, with no ads and no subscriptions.\n\nIf they are useful to you, a contribution of any size helps them keep growing:",
                "Qonecta Unit und Companion sind kostenlos, ohne Werbung und ohne Abo.\n\nWenn sie dir helfen, bringt jeder Beitrag, egal wie groß, das Projekt weiter:",
                "Qonecta Unit e Companion sono gratis, senza pubblicità e senza abbonamenti.\n\nSe ti sono utili, un contributo della cifra che vuoi li aiuta a crescere:",
                "O Qonecta Unit e o Companion são grátis, sem anúncios e sem subscrições.\n\nSe te são úteis, um contributo do valor que quiseres ajuda-os a continuar a crescer:",
                "Qonecta Unit 和 Companion 完全免费，没有广告，也没有订阅。\n\n如果它们对你有帮助，无论金额多少，你的支持都能帮助项目继续成长：",
            ),
            14f, TEXT,
        ).apply { setPadding(0, dp(8), 0, dp(14)) })

        if (KOFI_ENABLED) box.addView(pill(
            tr("☕ Invitar a un café en Ko-fi", "☕ Buy a coffee on Ko-fi", "☕ Einen Kaffee auf Ko-fi spendieren", "☕ Offri un caffè su Ko-fi", "☕ Oferecer um café no Ko-fi", "☕ 在 Ko-fi 请杯咖啡"),
            primary = true,
        ) { openExternalUrl(SupportLook.KOFI_URL) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        box.addView(pill(
            tr("💙 Aportar por PayPal", "💙 Contribute with PayPal", "💙 Mit PayPal beitragen", "💙 Contribuisci con PayPal", "💙 Contribuir por PayPal", "💙 通过 PayPal 支持"),
            primary = true,
        ) { openExternalUrl(SupportLook.PAYPAL_URL) }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        box.addView(pill("🌐 " + tr("qonecta.app · Descargas y foro", "qonecta.app · Downloads and forum", "qonecta.app · Downloads und Forum", "qonecta.app · Download e forum", "qonecta.app · Descargas e fórum", "qonecta.app · 下载与论坛")) {
            openExternalUrl("https://qonecta.app")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setNegativeButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .create()
        dlg.window?.setBackgroundDrawable(rounded(SURFACE, dp(20), OUTLINE))
        dlg.show()
    }

    private fun openExternalUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            toast("URL: $url")
        }
    }

    private fun exportCompanionOwnLogs(statusTv: TextView?) {
        statusTv?.visibility = View.VISIBLE
        statusTv?.text = tr(
            "⏳ Generando informe privado de Qonecta Companion…",
            "⏳ Building privacy-redacted Qonecta Companion report…",
            "⏳ Erstelle bereinigten Qonecta-Companion-Bericht…",
            "⏳ A gerar relatório privado do Qonecta Companion…",
        )
        statusTv?.setTextColor(ACCENT)
        kotlin.concurrent.thread(name = "companion-self-logs", isDaemon = true) {
            val res = runCatching {
                val appVer = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
                val s = BridgeState.current
                val cloud = CompanionCloud.current
                val unit = UnitTelemetry.current
                val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())
                val sb = StringBuilder()
                sb.appendLine("=== Qonecta Companion Diagnostic Report (Redacted) ===")
                sb.appendLine("Timestamp: $stamp")
                sb.appendLine("App: $packageName v$appVer")
                sb.appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
                sb.appendLine("Paired: ${prefs.isPaired} · Enabled: ${prefs.enabled} · BT=${prefs.useBluetooth} · WiFi=${prefs.useWifi}")
                sb.appendLine("Car BT: ${prefs.carBtName ?: "-"} · IPs=${prefs.carIps.size} · Model=${prefs.vehicleProfileId.ifBlank { "auto" }}")
                sb.appendLine("Bridge: phase=${s.phase} · transport=${s.transport.ifBlank { "none" }} · carApp=${s.carAppVersion.ifBlank { "-" }} (${s.carVersionCode})")
                sb.appendLine("Bridge detail: ${s.detail}")
                sb.appendLine("Cloud state: ${cloud.state} · hasPin=${cloud.hasPin} · hasData=${cloud.data != null}")
                if (cloud.message.isNotBlank()) sb.appendLine("Cloud detail: ${cloud.message}")
                cloud.data?.chargeSignals?.takeIf { it.isNotBlank() }?.let { sb.appendLine("Cloud charge signals: $it") }
                sb.appendLine("UnitTelemetry live: ${unit != null} · soc=${unit?.socPct} · range=${unit?.rangeKm} · gear=${unit?.gear}")
                sb.appendLine("PIN: screen lock=${com.headqlink.unit.companion.cloud.CompanionCloud.savingPinNeedsUser(this@MainActivity)} · without fingerprint=${com.headqlink.unit.companion.cloud.CompanionCloud.pinUserLockOff(this@MainActivity)}")
                // Some phones (Honor) encrypt logcat: Android's own record of how the app last closed tells us crashes.
                if (Build.VERSION.SDK_INT >= 30) {
                    runCatching {
                        val am = getSystemService(android.app.ActivityManager::class.java)
                        val exits = am?.getHistoricalProcessExitReasons(packageName, 0, 4).orEmpty()
                        if (exits.isNotEmpty()) {
                            sb.appendLine("--- Last app exits ---")
                            val fmt = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                            for (x in exits) {
                                sb.appendLine("${fmt.format(java.util.Date(x.timestamp))} reason=${x.reason} status=${x.status} ${x.description.orEmpty().take(300)}")
                            }
                        }
                    }
                }
                sb.appendLine()
                sb.appendLine(CompanionLogStore.buildSyncedTripsSummary(this@MainActivity))
                val todaySession = CompanionLogStore.readTodaySessionLog(this@MainActivity)
                if (todaySession.isNotBlank()) {
                    sb.appendLine("--- Today's session timeline ---")
                    sb.appendLine(todaySession.takeLast(8_000))
                }
                sb.appendLine("--- Recent Logcat (filtered & redacted) ---")
                val rawLog = runCatching {
                    val proc = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "2000"))
                    val out = proc.inputStream.bufferedReader().use { it.readText() }
                    proc.destroy()
                    out
                }.getOrDefault("(logcat unavailable)")
                val uiNoise = listOf(
                    "VRI[",
                    "InsetsController",
                    "InsetsSourceConsumer",
                    "ImeTracker",
                    "BLASTBufferQueue",
                    "SurfaceComposerClient",
                    "setRequestedFrameRate",
                    "BufferQueueProducer",
                    "InputMethodManager",
                    "WindowOnBackDispatcher",
                    "ViewPostIme",
                    "CameraManagerGlobal",
                )
                val meaningfulLines = rawLog.lineSequence()
                    .filter { line -> uiNoise.none { n -> line.contains(n) } }
                    .toList()
                    .takeLast(300)
                    .joinToString("\n")
                val redacted = meaningfulLines
                    .replace(Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}"), "<email>")
                    .replace(Regex("Bearer\\s+[A-Za-z0-9._-]+"), "Bearer <token>")
                    .replace(Regex("\\b[A-HJ-NPR-Z0-9]{17}\\b"), "<VIN>")
                sb.appendLine(redacted)
                val dir = java.io.File(cacheDir, "unit_logs").apply { mkdirs() }
                val file = java.io.File(dir, "qonecta-companion-diag-${System.currentTimeMillis()}.txt")
                val textOut = sb.toString()
                file.writeText(textOut, Charsets.UTF_8)
                file to textOut
            }
            runOnUiThread {
                res.onSuccess { (file, textOut) ->
                    val kb = (file.length() / 1024L).coerceAtLeast(1L)
                    statusTv?.text = "✓ ${file.name} ($kb KB)"
                    statusTv?.setTextColor(OK)
                    showUnitLogsDialog(file, textOut)
                }.onFailure { err ->
                    statusTv?.text = "⚠️ ${err.message}"
                    statusTv?.setTextColor(BAD)
                }
            }
        }
    }

    private fun launchOtaApkPicker() {
        if (BridgeState.current.otaInProgress) {
            toast(tr(
                "Ya hay una transferencia OTA en curso.",
                "An OTA transfer is already in progress.",
                "Eine OTA-Übertragung läuft bereits.",
                "Un trasferimento OTA è già in corso.",
                "Já existe uma transferência OTA em curso.",
            ))
            return
        }
        if (BridgeState.current.phase != BridgeState.Phase.CONNECTED) {
            toast(tr(
                "⚠️ Conecta primero Companion con el coche (arriba debe poner «● Conectado»).",
                "⚠️ Connect Companion to the car first (status above must say «● Connected»).",
                "⚠️ Bitte zuerst Companion mit dem Fahrzeug verbinden («● Verbunden»).",
                "⚠️ Collega prima Companion all'auto (lo stato deve mostrare «● Connesso»).",
                "⚠️ Liga primeiro o Companion ao carro (acima deve indicar «● Ligado»).",
            ))
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf("application/vnd.android.package-archive", "application/octet-stream"),
            )
        }
        runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_PICK_OTA_APK)
        }.onFailure {
            toast(tr(
                "No se pudo abrir el selector de archivos.",
                "Could not open the file picker.",
                "Dateiauswahl konnte nicht geöffnet werden.",
                "Impossibile aprire il selettore file.",
                "Não foi possível abrir o seletor de ficheiros.",
            ))
        }
    }

    private fun resolvePickedDisplayName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)?.trim().orEmpty()
                        if (name.isNotEmpty()) return name
                    }
                }
            }
        }
        return "QonectaUnit_update.apk"
    }

    private fun sendPickedUriToCar(uri: Uri) {
        val displayName = resolvePickedDisplayName(uri)
        BridgeState.update {
            it.copy(
                otaInProgress = false,
                otaLastOk = null,
                otaStatusMessage = tr(
                    "⏳ Preparando $displayName desde el móvil…",
                    "⏳ Preparing $displayName from phone…",
                    "⏳ Bereite $displayName vom Handy vor…",
                    "⏳ Preparazione di $displayName dal telefono…",
                    "⏳ A preparar $displayName no telemóvel…",
                ),
            )
        }
        kotlin.concurrent.thread(name = "ota-pick-copy", isDaemon = true) {
            val saved = runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    GitHubReleaseUpdater.savePickedCarApk(this, displayName, input)
                } ?: error("Cannot read URI")
            }
            runOnUiThread {
                saved.onSuccess { apkFile ->
                    BridgeService.pushApkUpdateToCar(this, apkFile)
                }.onFailure { err ->
                    BridgeState.update {
                        it.copy(
                            otaInProgress = false,
                            otaLastOk = false,
                            otaStatusMessage = "⚠️ ${err.message}",
                        )
                    }
                }
            }
        }
    }

    private fun showOtaHubDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, dp(20), OUTLINE)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        box.addView(text(
            tr(
                "🌐 Versiones en qonecta.app",
                "🌐 Releases on qonecta.app",
                "🌐 Versionen auf qonecta.app",
                "🌐 Versioni su qonecta.app",
                "🌐 Versões em qonecta.app",
            ),
            18f, ACCENT, bold = true,
        ))
        box.addView(text(
            tr(
                "Las versiones públicas (CORE) se pueden descargar y enviar al coche en 1 toque desde aquí. Las betas privadas (Unit+ Extended) descárgalas primero en tu móvil desde qonecta.app y luego envíalas con «📦 Enviar APK del móvil».",
                "Public (CORE) releases can be downloaded and beamed in 1 tap right here. Private Beta builds (Unit+ Extended) must be downloaded on your phone from qonecta.app first, then sent via «📦 Send APK from phone».",
                "Öffentliche (CORE-)Versionen lassen sich direkt hier mit 1 Tipp senden. Private Betas (Unit+ Extended) zuerst auf qonecta.app herunterladen und über «📦 APK vom Handy senden» ans Auto schicken.",
                "Le versioni pubbliche (CORE) si scaricano e inviano in 1 tocco da qui. Le Beta private (Unit+ Extended) vanno prima scaricate da qonecta.app e poi inviate con «📦 Invia APK dal telefono».",
                "As versões públicas (CORE) podem ser transferidas e enviadas num toque a partir daqui. As Betas privadas (Unit+ Extended) descarregam-se primeiro em qonecta.app e enviam-se por «📦 Enviar APK do telemóvel».",
            ),
            12.5f, DIM,
        ).apply { setPadding(0, dp(6), 0, dp(12)) })

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val loadingTv = text(
            tr(
                "⏳ Consultando qonecta.app/api/releases…",
                "⏳ Checking qonecta.app/api/releases…",
                "⏳ Frage qonecta.app/api/releases ab…",
                "⏳ Controllo qonecta.app/api/releases…",
                "⏳ A consultar qonecta.app/api/releases…",
            ),
            13f, ACCENT, bold = true,
        )
        listBox.addView(loadingTv)
        box.addView(listBox)

        box.addView(pill(
            tr(
                "🌐 Abrir qonecta.app (Beta Extended)",
                "🌐 Open qonecta.app (Beta Extended)",
                "🌐 qonecta.app öffnen (Beta Extended)",
                "🌐 Apri qonecta.app (Beta Extended)",
                "🌐 Abrir qonecta.app (Beta Extended)",
            ),
        ) {
            openExternalUrl("https://qonecta.app")
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setNegativeButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .create()
        dlg.window?.setBackgroundDrawable(rounded(SURFACE, dp(20), OUTLINE))
        dlg.show()

        GitHubReleaseUpdater.fetchQonectaHubReleases { status ->
            listBox.removeAllViews()
            val carAssets = status.assets.filter { it.isCarApk }
            if (carAssets.isEmpty()) {
                val errDetail = status.errorMessage?.let { " ($it)" }.orEmpty()
                listBox.addView(text(
                    tr(
                        "⚠️ No hay versiones públicas disponibles ahora mismo$errDetail. Usa «🌐 Abrir qonecta.app» para descargar el APK.",
                        "⚠️ No public releases available right now$errDetail. Use «🌐 Open qonecta.app» to download the APK.",
                        "⚠️ Derzeit keine öffentlichen Versionen verfügbar$errDetail. Nutze «🌐 qonecta.app öffnen».",
                        "⚠️ Nessuna versione pubblica disponibile ora$errDetail. Usa «🌐 Apri qonecta.app» per scaricare l'APK.",
                        "⚠️ Sem versões públicas disponíveis agora$errDetail. Usa «🌐 Abrir qonecta.app» para descarregar o APK.",
                    ),
                    12.5f, WARN,
                ))
                return@fetchQonectaHubReleases
            }

            carAssets.forEachIndexed { idx, asset ->
                val sizeStr = String.format(java.util.Locale.US, "%.1f MB", asset.sizeMb)
                val cardRow = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(BG, dp(14), OUTLINE)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { if (idx > 0) topMargin = dp(8) }
                }
                cardRow.addView(text("${asset.tagName} · ${asset.assetName} ($sizeStr)", 14f, TEXT, bold = true))
                cardRow.addView(text(asset.releaseName, 12f, DIM).apply { setPadding(0, dp(2), 0, dp(8)) })
                cardRow.addView(pill(
                    tr(
                        "⬇ Descargar y enviar al coche",
                        "⬇ Download & beam to car",
                        "⬇ Laden & ans Auto senden",
                        "⬇ Scarica e invia all'auto",
                        "⬇ Descarregar e enviar para o carro",
                    ),
                    primary = BridgeState.current.phase == BridgeState.Phase.CONNECTED,
                ) {
                    if (BridgeState.current.phase != BridgeState.Phase.CONNECTED) {
                        toast(tr(
                            "⚠️ Conecta primero Companion con el coche para poder enviárselo.",
                            "⚠️ Connect Companion to the car first before beaming the APK.",
                            "⚠️ Verbinde Companion zuerst mit dem Auto.",
                            "⚠️ Collega prima Companion all'auto prima di inviare l'APK.",
                            "⚠️ Liga primeiro o Companion ao carro antes de enviar o APK.",
                        ))
                        return@pill
                    }
                    dlg.dismiss()
                    // «Cancelar» durante la descarga: no seguir con el envío al coche al terminar.
                    val otaGen = BridgeService.currentOtaGeneration()
                    BridgeState.update {
                        it.copy(
                            otaInProgress = true,
                            otaLastOk = null,
                            otaStatusMessage = "⬇ ${asset.tagName} (${asset.assetName})…",
                        )
                    }
                    GitHubReleaseUpdater.downloadAsset(
                        context = this,
                        asset = asset,
                        onProgress = { msg ->
                            if (BridgeService.currentOtaGeneration() == otaGen) {
                                BridgeState.update { it.copy(otaInProgress = true, otaStatusMessage = msg) }
                            }
                        },
                        onDone = { res ->
                            if (BridgeService.currentOtaGeneration() != otaGen) return@downloadAsset
                            BridgeState.update { it.copy(otaInProgress = false) }
                            res.onSuccess { file ->
                                BridgeService.pushApkUpdateToCar(this, file)
                            }.onFailure { err ->
                                BridgeState.update {
                                    it.copy(
                                        otaInProgress = false,
                                        otaLastOk = false,
                                        otaStatusMessage = "⚠️ ${err.message}",
                                    )
                                }
                            }
                        },
                    )
                })
                listBox.addView(cardRow)
            }
        }
    }

    private fun confirmForget() {
        AlertDialog.Builder(this)
            .setTitle(tr("¿Olvidar el coche?", "Forget paired car?", "Gekoppeltes Fahrzeug entfernen?", "Dimenticare l'auto associata?", "Esquecer o carro?"))
            .setMessage(tr(
                "Tendrás que volver a emparejar con un código nuevo.",
                "You will need to pair again using a new 6-digit code.",
                "Du musst das Fahrzeug anschließend mit einem neuen 6-stelligen Code koppeln.",
                "Terás de emparelhar novamente com um novo código de 6 dígitos.",
            ))
            .setPositiveButton(tr("Olvidar", "Forget", "Entfernen", "Dimentica", "Esquecer")) { _, _ ->
                prefs.forgetCar()
                BridgeService.stop(this)
                BridgeState.update { BridgeState.Snapshot() }
                CompanionCarOrders.forgetLock(this)
                CompanionWidgetUpdater.forceRefresh(this)
                render()
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (OwnCarPhoto.onPermission(this, requestCode, grantResults)) return
        render()
    }

    // ------------------------------------------------------------------------------------------
    // Piezas de interfaz
    // ------------------------------------------------------------------------------------------

    private fun has(perm: String) = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = LookViews.caption(CompanionUnits.cur(s))
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun rounded(fill: Int, radius: Int, stroke: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius.toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = LookViews.panel(this@MainActivity)
        setPadding(dp(18), dp(16), dp(18), dp(16))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        }
    }

    private fun pill(label: String, primary: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = LookViews.caption(CompanionUnits.cur(label))
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (primary) ON_ACCENT else TEXT)
        background = if (primary) rounded(ACCENT, dp(15)) else rounded(SURFACE_TOP, dp(15))
        applyActionFeedback()
        setPadding(dp(16), dp(12), dp(16), dp(12))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) leftMargin = dp(10)
            })
        }
    }

    private fun permRow(label: String, granted: Boolean, onFix: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(6), 0, dp(6))
        addView(text((if (granted) "✓ " else "✗ ") + label, 15f, if (granted) OK else BAD),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (!granted) addView(pill(tr("Dar", "Grant", "Erteilen", "Consenti", "Conceder")) { onFix() })
    }

    private fun showUnitLogsDialog(file: java.io.File, logText: String) {
        val preview = if (logText.length > 6000) {
            tr(
                "… (mostrando últimos 6.000 caracteres de ${logText.length})\n\n",
                "… (showing last 6,000 characters of ${logText.length})\n\n",
                "… (zeige die letzten 6.000 Zeichen von ${logText.length})\n\n",
                "… (a mostrar os últimos 6.000 caracteres de ${logText.length})\n\n",
            ) + logText.takeLast(6000)
        } else {
            logText
        }
        AlertDialog.Builder(this)
            .setTitle("📋 ${file.name}")
            .setMessage(preview)
            .setPositiveButton(tr("📤 Compartir registros", "📤 Share logs", "📤 Protokolle teilen", "📤 Condividi log", "📤 Partilhar registos")) { _, _ ->
                shareUnitLogText(file, logText)
            }
            .setNeutralButton(tr("📋 Copiar", "📋 Copy", "📋 Kopieren", "📋 Copia", "📋 Copiar")) { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm?.setPrimaryClip(android.content.ClipData.newPlainText(file.name, logText))
                toast(tr(
                    "Registros copiados al portapapeles (${file.name})",
                    "Logs copied to clipboard (${file.name})",
                    "Protokolle in die Zwischenablage kopiert (${file.name})",
                    "Registos copiados para a área de transferência (${file.name})",
                ))
            }
            .setNegativeButton(tr("Cerrar", "Close", "Schließen", "Chiudi", "Fechar"), null)
            .show()
    }

    /** #216: on opening, a notice when the car runs an older Qonecta Unit than qonecta.app (once a day per version). */
    private fun maybeShowUnitUpdate() {
        UnitUpdateNotice.check(this) { car, latest ->
            if (isFinishing || isDestroyed) return@check
            AlertDialog.Builder(this)
                .setTitle(tr(
                    "⬆️ Nueva versión de Qonecta Unit",
                    "⬆️ New Qonecta Unit version",
                    "⬆️ Neue Qonecta Unit Version",
                    "⬆️ Nuova versione di Qonecta Unit",
                    "⬆️ Nova versão do Qonecta Unit",
                    "⬆️ Qonecta Unit 新版本",
                ))
                .setMessage(tr(
                    "En el coche: v$car\nEn qonecta.app: v$latest",
                    "In the car: v$car\nOn qonecta.app: v$latest",
                    "Im Auto: v$car\nAuf qonecta.app: v$latest",
                    "In auto: v$car\nSu qonecta.app: v$latest",
                    "No carro: v$car\nEm qonecta.app: v$latest",
                    "车上：v$car\nqonecta.app：v$latest",
                ))
                .setPositiveButton(tr("Actualizar", "Update", "Aktualisieren", "Aggiorna", "Atualizar", "更新")) { _, _ ->
                    activeTab = TAB_CONNECT
                    connectionPage = 1
                    render()
                    scrollView.scrollTo(0, 0)
                }
                .setNegativeButton(tr("Más tarde", "Later", "Später", "Più tardi", "Mais tarde", "稍后"), null)
                .show()
        }
    }

    private fun showConfigSyncDialog() {
        val st = CompanionVehicleState.current
        val sp = getSharedPreferences("companion_vehicle_state", MODE_PRIVATE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
        }
        fun field(label: String, hintStr: String, initVal: String, isSecret: Boolean = false): EditText {
            box.addView(text(label, 12.5f, ACCENT, bold = true).apply { setPadding(0, dp(8), 0, dp(3)) })
            return EditText(this).apply {
                hint = hintStr
                setText(initVal)
                setSingleLine(true)
                if (isSecret) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setTextColor(TEXT)
                setHintTextColor(FAINT)
                background = rounded(SURFACE_TOP, dp(10), OUTLINE)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                box.addView(this)
            }
        }
        val haUrlEt = field("🏠 Home Assistant URL", "https://tu-casa.ui.nabu.casa", st.haUrl)
        val haTokEt = field("🔑 Home Assistant Token", tr("Token de larga duración", "Long-lived access token", "Langlebiges Zugriffstoken", "Token di lunga durata", "Token de longa duração", "长期访问令牌"), st.haToken, isSecret = true)
        val iptvEt = field(tr("📺 IPTV M3U URL (vacío = TDTChannels)", "📺 IPTV M3U URL (empty = TDTChannels)", "📺 IPTV-M3U-URL (leer = TDTChannels)", "📺 URL M3U IPTV (vuoto = TDTChannels)", "📺 URL M3U IPTV (vazio = TDTChannels)", "📺 IPTV M3U 地址（留空 = TDTChannels）"), "https://.../lista.m3u8", sp.getString("custom_iptv_url", "").orEmpty())
        val radioEt = field(
            "📻 " + tr("Radio: tu lista M3U (pestaña «Mi lista»)", "Radio: your M3U list (\"My list\" tab)", "Radio: deine M3U-Liste (Reiter „Meine Liste“)", "Radio: la tua lista M3U (scheda «La mia lista»)", "Rádio: a tua lista M3U (separador «A minha lista»)"),
            "https://.../radio.m3u",
            sp.getString("custom_radio_m3u_url", "").orEmpty(),
        )
        val railEt = field(tr("🎨 Color barra lateral (#RRGGBB, vacío = tema)", "🎨 Side bar colour (#RRGGBB, empty = theme)", "🎨 Farbe der Seitenleiste (#RRGGBB, leer = Design)", "🎨 Colore barra laterale (#RRGGBB, vuoto = tema)", "🎨 Cor da barra lateral (#RRGGBB, vazio = tema)", "🎨 侧边栏颜色（#RRGGBB，留空 = 跟随主题）"), "#0D1B2A", sp.getString("extended_rail_color_hex", "").orEmpty())

        AlertDialog.Builder(this)
            .setTitle("🛋️ " + tr("Configurar C10 desde el sofá", "Configure C10 from the couch", "C10 vom Sofa einrichten", "Configura la C10 dal divano", "Configurar C10 do sofá"))
            .setView(box)
            .setPositiveButton(tr("Enviar al coche", "Send to car", "Ans Auto senden", "Invia all'auto", "Enviar ao carro")) { _, _ ->
                val haU = haUrlEt.text.toString().trim().trimEnd('/')
                val haT = haTokEt.text.toString().trim()
                val iptv = iptvEt.text.toString().trim()
                val radioM3u = radioEt.text.toString().trim()
                val rail = railEt.text.toString().trim()
                CompanionVehicleState.update(this) { it.copy(haUrl = haU, haToken = haT) }
                sp.edit()
                    .putString("custom_iptv_url", iptv)
                    .putString("custom_radio_m3u_url", radioM3u)
                    .putString("extended_rail_color_hex", rail)
                    .apply()
                val sentNow = BridgeService.sendConfigSyncToCar(
                    context = this,
                    haUrl = haU.takeIf { it.startsWith("http") },
                    haToken = haT.takeIf { it.isNotEmpty() },
                    customIptvUrl = iptv,
                    car3dColor = CompanionVehicleState.current.paintHex,
                    extendedRailColorHex = rail,
                    customRadioM3uUrl = radioM3u,
                )
                toast(
                    if (sentNow) tr("✓ Configuración aplicada en tu Qonecta Unit del C10", "✓ Settings applied on your C10", "✓ Einstellungen auf dem C10 übernommen", "✓ Impostazioni applicate sulla tua C10", "✓ Definições aplicadas no C10")
                    else tr("📌 Guardada en cola: se aplicará en tu C10 en cuanto conectes", "📌 Queued: will apply as soon as your C10 connects", "📌 Vorgemerkt: wird bei Verbindung übernommen", "📌 In coda: verranno applicate appena la tua C10 si connette", "📌 Em fila: será aplicado ao ligar ao C10"),
                )
                render()
            }
            .setNegativeButton(tr("Cancelar", "Cancel", "Abbrechen", "Annulla", "Cancelar"), null)
            .show()
    }

    private fun shareUnitLogText(file: java.io.File, logText: String) {
        runCatching {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                file,
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Qonecta Logs (${file.name})")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Qonecta Logs"))
        }.onFailure {
            runCatching {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Qonecta Logs (${file.name})")
                    putExtra(Intent.EXTRA_TEXT, logText.takeLast(80_000))
                }
                startActivity(Intent.createChooser(send, "Qonecta Logs"))
            }.onFailure { e ->
                toast(tr(
                    "No se pudo compartir: ${e.message}",
                    "Could not share: ${e.message}",
                    "Teilen fehlgeschlagen: ${e.message}",
                    "Não foi possível partilhar: ${e.message}",
                ))
            }
        }
    }

    private fun runCompanionUpdateCheck(force: Boolean) {
        if (force) {
            appUpdateChecking = true
            appUpdateStatusText = tr(
                "⏳ Comprobando última versión en qonecta.app…",
                "⏳ Checking latest release on qonecta.app…",
                "⏳ Prüfe neueste Version auf qonecta.app…",
                "⏳ Verifica ultima versione su qonecta.app…",
                "⏳ A verificar última versão em qonecta.app…",
            )
            if (activeTab == TAB_CONNECT) render()
        }
        CompanionAppUpdater.checkForUpdate(this, force = force) { res ->
            appUpdateChecking = false
            when (res) {
                is CompanionAppUpdater.CheckResult.Skipped -> Unit
                is CompanionAppUpdater.CheckResult.UpdateAvailable -> {
                    availableAppUpdate = res.release
                    appUpdateStatusText = ""
                    if (force || res.release.cleanVersion != prefs.dismissedUpdateVersion) {
                        showCompanionUpdateDialog(res.release)
                    }
                    if (activeTab == TAB_CONNECT) render()
                }
                is CompanionAppUpdater.CheckResult.UpToDate -> {
                    availableAppUpdate = null
                    if (force) {
                        appUpdateStatusText = tr(
                            "✓ Ya tienes la última versión (v${res.installedVersion}).",
                            "✓ You are already on the latest version (v${res.installedVersion}).",
                            "✓ Du nutzt bereits die neueste Version (v${res.installedVersion}).",
                            "✓ Hai già l'ultima versione (v${res.installedVersion}).",
                            "✓ Já tens a versão mais recente (v${res.installedVersion}).",
                        )
                    }
                    if (activeTab == TAB_CONNECT) render()
                }
                is CompanionAppUpdater.CheckResult.Error -> {
                    if (force) {
                        appUpdateStatusText = "⚠️ ${res.message}"
                        if (activeTab == TAB_CONNECT) render()
                    }
                }
            }
        }
    }

    private fun showCompanionUpdateDialog(release: CompanionAppUpdater.ReleaseInfo) {
        activeUpdateDialog?.dismiss()
        val mbStr = String.format(java.util.Locale.getDefault(), "%.1f", release.sizeMb)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(16))
            background = rounded(SURFACE, dp(20), ACCENT)
        }
        box.addView(text(
            tr(
                "✨ Nueva versión v${release.cleanVersion}",
                "✨ New version v${release.cleanVersion}",
                "✨ Neue Version v${release.cleanVersion}",
                "✨ Nuova versione v${release.cleanVersion}",
                "✨ Nova versão v${release.cleanVersion}",
            ),
            18f, ACCENT, bold = true,
        ))
        box.addView(text(
            "${release.title} · $mbStr MB",
            13f, DIM, bold = true,
        ).apply { setPadding(0, dp(4), 0, dp(10)) })

        val notesText = CompanionAppUpdater.formatChangelogPlain(release.changelogMd).ifBlank {
            tr(
                "• Actualización disponible directamente desde qonecta.app sin entrar en la web.",
                "• Update ready directly from qonecta.app without opening the website.",
                "• Update direkt über qonecta.app verfügbar.",
                "• Aggiornamento disponibile direttamente da qonecta.app.",
                "• Atualização disponível diretamente a partir de qonecta.app.",
            )
        }
        val notesScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            addView(text(notesText, 13.5f, TEXT).apply {
                setPadding(dp(2), dp(2), dp(2), dp(6))
            })
        }
        box.addView(
            notesScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(190)).apply {
                bottomMargin = dp(10)
            },
        )

        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(ACCENT)
        }
        box.addView(progressBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)).apply {
            bottomMargin = dp(6)
        })

        val progressTv = text("", 12.5f, ACCENT, bold = true).apply {
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }
        box.addView(progressTv)

        var dlgRef: AlertDialog? = null
        lateinit var installBtn: TextView
        lateinit var laterBtn: TextView
        var downloading = false

        installBtn = pill(
            tr(
                "⬇ Descargar e instalar",
                "⬇ Download & install",
                "⬇ Laden & installieren",
                "⬇ Scarica e installa",
                "⬇ Transferir e instalar",
            ),
            primary = true,
        ) {
            if (downloading) return@pill
            downloading = true
            installBtn.isEnabled = false
            installBtn.alpha = 0.55f
            progressBar.visibility = View.VISIBLE
            progressBar.progress = 0
            progressTv.visibility = View.VISIBLE
            progressTv.setTextColor(ACCENT)
            progressTv.text = tr(
                "⏳ Iniciando descarga desde qonecta.app…",
                "⏳ Starting download from qonecta.app…",
                "⏳ Starte Download von qonecta.app…",
                "⏳ Avvio download da qonecta.app…",
                "⏳ A iniciar transferência de qonecta.app…",
            )
            CompanionAppUpdater.downloadAndVerify(
                context = this,
                release = release,
                onProgress = { pct ->
                    progressBar.progress = pct
                    progressTv.text = tr(
                        "⬇ Descargando y verificando SHA-256: $pct%",
                        "⬇ Downloading & verifying SHA-256: $pct%",
                        "⬇ Lade & prüfe SHA-256: $pct%",
                        "⬇ Download e verifica SHA-256: $pct%",
                        "⬇ A transferir e verificar SHA-256: $pct%",
                    )
                },
                onDone = { res ->
                    downloading = false
                    installBtn.isEnabled = true
                    installBtn.alpha = 1f
                    res.onSuccess { apkFile ->
                        progressBar.progress = 100
                        progressTv.setTextColor(OK)
                        progressTv.text = tr(
                            "✓ Verificado (SHA-256 OK). Abriendo instalador…",
                            "✓ Verified (SHA-256 OK). Opening installer…",
                            "✓ Verifiziert (SHA-256 OK). Öffne Installer…",
                            "✓ Verificato (SHA-256 OK). Apro installer…",
                            "✓ Verificado (SHA-256 OK). A abrir instalador…",
                        )
                        if (CompanionAppUpdater.canInstallPackages(this)) {
                            dlgRef?.dismiss()
                            CompanionAppUpdater.launchSystemInstaller(this, apkFile)
                        } else {
                            pendingInstallApk = apkFile
                            waitingInstallPermission = true
                            toast(tr(
                                "Permite «Instalar aplicaciones desconocidas» para Qonecta Companion y vuelve atrás",
                                "Allow «Install unknown apps» for Qonecta Companion and return",
                                "Erlaube «Unbekannte Apps installieren» für Qonecta Companion",
                                "Consenti «Installa app sconosciute» per Qonecta Companion e torna indietro",
                                "Permite «Instalar aplicações desconhecidas» para o Qonecta Companion",
                            ))
                            CompanionAppUpdater.openUnknownSourcesSetting(this)
                        }
                    }.onFailure { err ->
                        progressTv.setTextColor(BAD)
                        progressTv.text = "⚠️ ${err.message}"
                    }
                },
            )
        }

        laterBtn = pill(
            tr("Más tarde", "Later", "Später", "Più tardi", "Mais tarde"),
        ) {
            if (!downloading) {
                prefs.dismissedUpdateVersion = release.cleanVersion
                dlgRef?.dismiss()
            }
        }

        box.addView(row(installBtn, laterBtn))

        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setCancelable(true)
            .create()
        dlgRef = dlg
        activeUpdateDialog = dlg
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.setOnDismissListener {
            if (activeUpdateDialog === dlg) activeUpdateDialog = null
        }
        dlg.show()
    }

    private fun showWhatsNewDialog(wn: CompanionAppUpdater.WhatsNew) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(16))
            background = rounded(SURFACE, dp(20), OK)
        }
        box.addView(text(
            tr(
                "🎉 Novedades en v${wn.version}",
                "🎉 What's new in v${wn.version}",
                "🎉 Neu in v${wn.version}",
                "🎉 Novità nella v${wn.version}",
                "🎉 Novidades na v${wn.version}",
            ),
            18f, OK, bold = true,
        ))
        if (wn.title.isNotBlank()) {
            box.addView(text(wn.title, 13f, DIM, bold = true).apply {
                setPadding(0, dp(4), 0, dp(8))
            })
        }
        val notesScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            addView(text(CompanionAppUpdater.formatChangelogPlain(wn.notes), 13.5f, TEXT))
        }
        box.addView(
            notesScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(190)).apply {
                bottomMargin = dp(12)
            },
        )
        var dlgRef: AlertDialog? = null
        box.addView(
            pill(tr("✓ Entendido", "✓ Got it", "✓ Verstanden", "✓ Capito", "✓ Entendido"), primary = true) {
                dlgRef?.dismiss()
            },
        )
        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .create()
        dlgRef = dlg
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.show()
    }

    private fun legalDisclaimerTitle(): String = tr(
        "Aviso legal y uso experimental",
        "Legal Disclaimer & Experimental Use",
        "Rechtlicher Hinweis & Haftungsausschluss",
        "Avviso legale ed esclusione di responsabilità",
        "Aviso legal e uso experimental",
    )

    private fun legalDisclaimerBody(): String = tr(
        "Qonecta Companion y Qonecta Unit son proyectos gratuitos, independientes, de código abierto y carácter experimental creados por la comunidad. No tienen relación, patrocinio ni autorización de Leapmotor, Stellantis, Google ni Apple. El software se ofrece «tal cual» (AS IS) sin garantías; los autores no se hacen responsables de desperfectos, fallos o pérdida de garantía. Cada usuario actúa voluntariamente bajo su propio criterio y exclusiva responsabilidad.",
        "Qonecta Companion and Qonecta Unit are free, independent, open-source, experimental community projects with no affiliation, sponsorship, or endorsement from Leapmotor, Stellantis, Google, or Apple. Provided AS IS without warranty; authors accept no liability for damage, malfunction, or warranty impact. Every user installs and uses them at their own discretion and sole risk.",
        "Qonecta Companion und Qonecta Unit sind kostenlose, unabhängige, experimentelle Open-Source-Projekte ohne Verbindung zu Leapmotor, Stellantis, Google oder Apple. Bereitstellung „wie besehen“ (AS IS) ohne Garantie; keinerlei Haftung für Schäden oder Garantieverluste. Nutzung auf eigenes Risiko.",
        "Qonecta Companion e Qonecta Unit sono progetti comunitari gratuiti, indipendenti, open-source e sperimentali non affiliati a Leapmotor, Stellantis, Google o Apple. Forniti «così com'è» (AS IS) senza garanzie; nessuna responsabilità per danni o perdita di garanzia. Uso a proprio esclusivo rischio.",
        "Qonecta Companion e Qonecta Unit são projetos comunitários gratuitos, independentes, de código aberto e experimentais sem relação com Leapmotor, Stellantis, Google ou Apple. Fornecidos «tal como estão» (AS IS) sem garantias; sem responsabilidade por danos ou perda de garantia. Uso sob critério e risco próprios.",
    )

    private fun showLegalDisclaimerIfNeeded() {
        if (prefs.legalDisclaimerAccepted) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(16))
            background = rounded(SURFACE, dp(24))
        }
        box.addView(text("QONECTA  /  COMPANION", 11f, ACCENT, true).apply {
            letterSpacing = 0.12f
            setPadding(0, 0, 0, dp(10))
        })
        box.addView(text(legalDisclaimerTitle(), 20f, TEXT, bold = true))
        val bodyScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = true
            addView(text(legalDisclaimerBody(), 14f, DIM).apply {
                setLineSpacing(0f, 1.18f)
                setPadding(0, dp(10), 0, dp(12))
            })
        }
        box.addView(
            bodyScroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        var dlgRef: AlertDialog? = null
        box.addView(
            pill(
                tr(
                    "✓ Entiendo y acepto",
                    "✓ I understand and accept",
                    "✓ Verstanden & akzeptieren",
                    "✓ Ho capito e accetto",
                    "✓ Entendo e aceito",
                ),
                primary = true,
            ) {
                prefs.legalDisclaimerAccepted = true
                dlgRef?.dismiss()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )
        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setCancelable(false)
            .create()
        dlgRef = dlg
        dlg.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dlg.setCanceledOnTouchOutside(false)
        dlg.show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
