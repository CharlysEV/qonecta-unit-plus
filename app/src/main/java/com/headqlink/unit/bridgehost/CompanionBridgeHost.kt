package com.headqlink.unit.bridgehost

import com.andrerinas.openheadunit.R
import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothServerSocket
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.BluetoothHelper
import com.andrerinas.openheadunit.utils.DiagnosticReport
import com.andrerinas.openheadunit.utils.Settings
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.headqlink.unit.bridge.BridgeConstants
import com.headqlink.unit.bridge.BridgeMessage
import com.headqlink.unit.bridge.BridgeServerSession
import com.headqlink.unit.bridge.CompanionQrPayload
import com.headqlink.unit.bridge.LineChannel
import com.headqlink.unit.bridge.NavPoint
import com.headqlink.unit.bridge.PairingRegistry
import com.headqlink.unit.bridge.BridgeCrypto
import com.headqlink.unit.bridge.TokenStore
import com.headqlink.unit.extended.SafeLeapBatteryProbe
import com.headqlink.unit.files.CarFiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Servidor del puente **Qonecta Companion** dentro de Qonecta Unit+ (Extended).
 *
 * Garantías de seguridad y estabilidad en LeapOS:
 * - **100 % opt-in y bajo demanda**: nunca se inicia en `App.onCreate()`. Solo arranca mediante
 *   [acquire] cuando la UI está activa y `settings.btCompanionEnabled == true` (o mientras el modal
 *   de emparejamiento está abierto) y se detiene al instante cuando las referencias vuelven a 0.
 * - **TCP `:5299` prioritario**: aprovecha el enlace Wi-Fi Direct 5 GHz de Android Auto (o Hotspot)
 *   sin tocar la radio Bluetooth. Si no hay Wi-Fi, acepta RFCOMM en el UUID exclusivo de Companion
 *   respetando el handshake Bluetooth de AA/CarPlay.
 * - **OTA sin permisos invasivos**: recibe el APK, verifica SHA-256, lo guarda en
 *   `Descargas/QonectaUnit/` y abre [CarFiles.open] (explorador nativo DocumentsUI).
 */
object CompanionBridgeHost {

    private const val PREFS_BRIDGE = "qu_companion_bridge"
    private const val KEY_TOKENS_JSON = "paired_tokens_v1"
    private const val KEY_BRIDGE_PRIVATE = "bridge_key_private_v1"
    private const val KEY_BRIDGE_PUBLIC = "bridge_key_public_v1"
    private const val TELEMETRY_PUSH_INTERVAL_MS = 2_500L
    private const val RELEASE_GRACE_MS = 15_000L

    enum class Phase { DISABLED, LISTENING, PAIRING, CONNECTED }

    data class BridgeStatus(
        val phase: Phase = Phase.DISABLED,
        val transport: String = "",
        val deviceName: String = "",
        val pairedCount: Int = 0,
        val dataRequestsServed: Int = 0,
        val otaMessage: String = "",
        val lastError: String = "",
        val localIps: List<String> = emptyList(),
        val tcpListening: Boolean = false,
        val btListening: Boolean = false,
    ) {
        val isConnected: Boolean get() = phase == Phase.CONNECTED
    }

    data class PairingTicket(
        val code: String,
        val qrUri: String,
        val qrBitmap: Bitmap?,
        val expiresAtMs: Long,
        val localIps: List<String> = emptyList(),
    )

    sealed class RouteSendResult {
        data class Sent(val viaSent: Int) : RouteSendResult()
        data class NeedsTap(val viaSent: Int) : RouteSendResult()
        object NoMaps : RouteSendResult()
        object NoWaze : RouteSendResult()
        object NotConnected : RouteSendResult()
        data class Error(val message: String) : RouteSendResult()
    }

    const val SOURCE_COMPANION = "companion"
    const val SOURCE_UNIT_CLOUD = "unit_cloud"

    /** Enriquecimiento opcional recibido desde Cloud directo en Unit+ o Companion Cloud (puertas, maletero, TPMS, odómetro, clima). */
    data class CloudEnrichSnapshot(
        val doors: BooleanArray = BooleanArray(4),
        val boot: Boolean = false,
        val tyresBar: DoubleArray = DoubleArray(4) { Double.NaN },
        val tyresWarn: BooleanArray = BooleanArray(4),
        val tyresTempC: DoubleArray = DoubleArray(4) { Double.NaN },
        val odometerKm: Double = Double.NaN,
        val batTempMinC: Double = Double.NaN,
        val interiorTempC: Double = Double.NaN,
        val cloudPowerKw: Double = Double.NaN,
        val chargeEtaMin: Int = -1,
        val preciseSocPct: Double = Double.NaN,
        val batteryVoltageV: Double = Double.NaN,
        val batteryCurrentA: Double = Double.NaN,
        val batteryThermalRequest: Int = -1,
        val acCharging: Boolean? = null,
        val dcCharging: Boolean? = null,
        val chargeCompleted: Boolean? = null,
        val fuelLiters: Double = Double.NaN,
        val combinedRangeKm: Double = Double.NaN,
        val speedLimitKmh: Double = Double.NaN,
        val speedLimitActive: Boolean? = null,
        val locked: Boolean? = null,
        val powerOn: Boolean? = null,
        val receivedAtMs: Long = 0L,
        val source: String = SOURCE_COMPANION,
    ) {
        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
            receivedAtMs > 0L && (nowMs - receivedAtMs) in 0L..(6 * 60 * 60_000L)

        val hasTyres: Boolean get() = tyresBar.any { !it.isNaN() && it > 0.5 }
    }

    /** Destino enviado desde el móvil (Share Sheet de Google Maps / Companion → Coche). */
    data class IncomingDestination(
        val id: Long,
        val name: String,
        val query: String,
        val lat: Double = Double.NaN,
        val lon: Double = Double.NaN,
    ) {
        val hasCoords: Boolean
            get() = !lat.isNaN() && !lon.isNaN() && lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
    }

    private val _status = MutableStateFlow(BridgeStatus())
    val status: StateFlow<BridgeStatus> = _status.asStateFlow()

    @Volatile
    private var directCloudEnrich: CloudEnrichSnapshot? = null

    @Volatile
    private var companionCloudEnrich: CloudEnrichSnapshot? = null

    private val _cloudEnrich = MutableStateFlow<CloudEnrichSnapshot?>(null)
    val cloudEnrich: StateFlow<CloudEnrichSnapshot?> = _cloudEnrich.asStateFlow()

    private fun publishMergedCloudEnrich() {
        _cloudEnrich.value = directCloudEnrich ?: companionCloudEnrich
    }

    fun publishDirectCloudEnrich(snap: CloudEnrichSnapshot) {
        directCloudEnrich = if (snap.source == SOURCE_UNIT_CLOUD) snap else snap.copy(source = SOURCE_UNIT_CLOUD)
        publishMergedCloudEnrich()
    }

    fun clearDirectCloudEnrich() {
        directCloudEnrich = null
        publishMergedCloudEnrich()
    }

    private val _incomingDestination = MutableStateFlow<IncomingDestination?>(null)
    val incomingDestination: StateFlow<IncomingDestination?> = _incomingDestination.asStateFlow()

    private val _configSyncVersion = MutableStateFlow(0L)
    val configSyncVersion: StateFlow<Long> = _configSyncVersion.asStateFlow()

    /** A setting synced with the phone changed in the car (e.g. the energy prices): screens that use it refresh. */
    fun notifyLocalConfigChanged() {
        _configSyncVersion.value = _configSyncVersion.value + 1L
    }

    private val refCount = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val pairingActive = AtomicBoolean(false)
    private val dataReqCounter = AtomicInteger(0)
    private val destSeq = AtomicLong(1L)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingStopRunnable = Runnable {
        if (refCount.get() == 0 && !pairingActive.get()) {
            stopServers()
        }
    }
    private val telemetryExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "QonectaBridge-Telem").apply { isDaemon = true }
    }

    @Volatile private var appContext: Context? = null
    @Volatile private var registry: PairingRegistry? = null
    @Volatile private var activeSession: BridgeServerSession? = null
    @Volatile private var tcpServer: ServerSocket? = null
    @Volatile private var udpSocket: java.net.DatagramSocket? = null
    @Volatile private var btServer: BluetoothServerSocket? = null
    @Volatile private var btInsecureServer: BluetoothServerSocket? = null
    @Volatile private var tcpThread: Thread? = null
    @Volatile private var udpThread: Thread? = null
    @Volatile private var btThread: Thread? = null
    @Volatile private var btInsecureThread: Thread? = null
    @Volatile private var tcpReady: Boolean = false
    @Volatile private var btReady: Boolean = false
    @Volatile private var lastErrorText: String = ""
    @Volatile private var lastTelemetryPushMs: Long = 0L
    @Volatile private var lastTelemetrySocInt: Int = -1
    @Volatile private var lastTelemetryGear: Int = -99
    @Volatile private var lastTelemetryCharging: Int = -99
    @Volatile private var lastTripsSentMs: Long = 0L

    /** Trips whose GPS track already went to the phone on this connection (the phone keeps them). */
    private val tracksSentThisSession: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet())

    val isConnected: Boolean
        get() = activeSession?.let { !it.channel.isClosed } == true

    val canProxyHttp: Boolean
        get() {
            val ctx = appContext ?: return false
            return isConnected && Settings(ctx).companionDataProxyEnabled
        }

    fun acquire(context: Context) {
        val app = context.applicationContext
        appContext = app
        mainHandler.removeCallbacks(pendingStopRunnable)
        UnitHttpBridge.init(app)
        ensureRegistry(app)
        refCount.incrementAndGet()
        syncRunningState(app)
        com.headqlink.unit.cloud.UnitDirectCloud.acquire(app)
    }

    fun release() {
        com.headqlink.unit.cloud.UnitDirectCloud.release()
        val remaining = refCount.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0 && !pairingActive.get()) {
            mainHandler.removeCallbacks(pendingStopRunnable)
            mainHandler.postDelayed(pendingStopRunnable, RELEASE_GRACE_MS)
        }
    }

    /** Llamar tras cambiar el interruptor `btCompanionEnabled` en Ajustes › Conexión. */
    fun onSettingChanged(context: Context) {
        val app = context.applicationContext
        appContext = app
        UnitHttpBridge.init(app)
        ensureRegistry(app)
        syncRunningState(app)
        CompanionListenService.syncWithSettings(app)
    }

    /** Abre ventana de emparejamiento de 5 min con PIN de 6 dígitos + QR escaneable. */
    @SuppressLint("MissingPermission")
    fun startPairing(context: Context): PairingTicket {
        val app = context.applicationContext
        appContext = app
        mainHandler.removeCallbacks(pendingStopRunnable)
        UnitHttpBridge.init(app)
        val reg = ensureRegistry(app)
        val code = reg.startPairing()
        pairingActive.set(true)
        syncRunningState(app)

        val settings = Settings(app)
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val realBtName = if (hasBtPerm) {
            runCatching { BluetoothHelper.getBluetoothAdapter(app)?.name?.trim() }.getOrNull().orEmpty()
        } else ""
        // Sin nombre real, «Leapmotor» a secas: con «Leapmotor C10» un B10 se presentaba como C10 y el móvil buscaba ese.
        val carName = realBtName.ifBlank { settings.vehicleDisplayName.ifBlank { "Leapmotor" } }
        val localIps = collectLocalIpv4Addresses()
        val qrUri = CompanionQrPayload.encode(
            CompanionQrPayload.Payload(
                pairCode = code,
                btName = carName,
                btMac = "",
                channel = "extended",
                carVersion = BuildConfig.VERSION_NAME,
                ips = localIps,
                carKey = runCatching { BridgeCrypto.fingerprint(BridgeCrypto.publicB64(carKey(app))) }.getOrDefault(""),
            ),
        )
        val bmp = generateQrBitmap(qrUri, 420)
        refreshStatus()
        return PairingTicket(
            code = code,
            qrUri = qrUri,
            qrBitmap = bmp,
            expiresAtMs = System.currentTimeMillis() + BridgeConstants.PAIR_CODE_VALIDITY_MS,
            localIps = localIps,
        )
    }

    fun cancelPairing() {
        pairingActive.set(false)
        registry?.cancelPairing()
        appContext?.let { syncRunningState(it) } ?: refreshStatus()
    }

    fun forgetAll(context: Context) {
        val app = context.applicationContext
        ensureRegistry(app).forgetAll()
        activeSession?.channel?.close()
        activeSession = null
        companionCloudEnrich = null
        publishMergedCloudEnrich()
        refreshStatus()
        CompanionListenService.syncWithSettings(app)
    }

    fun pairedDevices(context: Context): Map<String, String> =
        ensureRegistry(context.applicationContext).pairedDevices()

    fun consumeIncomingDestination(id: Long) {
        val cur = _incomingDestination.value
        if (cur != null && cur.id == id) {
            _incomingDestination.value = null
        }
    }

    /** Envía una ruta EV (destino + paradas de carga) a Google Maps o Waze en el móvil emparejado. */
    fun sendRoute(
        dest: NavPoint,
        via: List<NavPoint> = emptyList(),
        app: String = BridgeConstants.NAV_APP_MAPS,
    ): RouteSendResult {
        val s = activeSession
        if (s == null || s.channel.isClosed) return RouteSendResult.NotConnected
        val res = runCatching { s.navigate(dest, via, app = app) }.getOrNull()
            ?: return RouteSendResult.Error(com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_phone_timeout))
        return when {
            res.ok -> RouteSendResult.Sent(res.viaSent)
            res.error == BridgeMessage.NavResult.ERR_NEEDS_TAP -> RouteSendResult.NeedsTap(res.viaSent)
            res.error == BridgeMessage.NavResult.ERR_NO_WAZE -> RouteSendResult.NoWaze
            res.error == BridgeMessage.NavResult.ERR_NO_MAPS -> RouteSendResult.NoMaps
            else -> RouteSendResult.Error(res.error ?: "error")
        }
    }

    /** Ejecuta una petición HTTP/HTTPS a través de los datos móviles de Qonecta Companion. */
    fun httpFetch(
        url: String,
        method: String = "GET",
        body: String? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 12_000,
    ): BridgeMessage.HttpResult? {
        val s = activeSession ?: return null
        if (s.channel.isClosed) return null
        val res = runCatching {
            s.httpFetch(
                url = url,
                method = method,
                body = body,
                contentType = contentType,
                timeoutMs = timeoutMs,
                headers = headers,
            )
        }.getOrNull()
        if (res != null && res.status in 200..299) {
            dataReqCounter.incrementAndGet()
            refreshStatus()
        }
        return res
    }

    /** Envía al instante las preferencias locales (redes de carga, app de navegación) al móvil conectado. */
    /** Sends the phone a lab result the driver produced on the car's screen. False without a phone. */
    fun sendLabResult(msg: com.headqlink.unit.bridge.BridgeMessage.LabResult): Boolean {
        val s = activeSession ?: return false
        if (s.channel.isClosed) return false
        return s.sendLabResult(msg)
    }

    fun pushPreferencesNow() {
        val s = activeSession ?: return
        val app = appContext ?: return
        if (s.channel.isClosed) return
        telemetryExecutor.execute {
            if (activeSession !== s || s.channel.isClosed) return@execute
            runCatching {
                val settings = Settings(app)
                val snap = SafeLeapBatteryProbe.snapshot.value
                val payload = buildOutboundTelemetryJson(settings, snap, includeTrips = false)
                s.sendTelemetry(payload)
            }
        }
    }

    /** Publica telemetría en vivo hacia el móvil (limitada a 1 paquete cada ~2,5 s). */
    fun onVehicleSnapshot(context: Context, snap: SafeLeapBatteryProbe.VehicleSnapshot) {
        val s = activeSession ?: return
        if (s.channel.isClosed) return
        val now = SystemClock.elapsedRealtime()
        val socInt = if (snap.hasBatteryData) snap.socPct.toInt() else -1
        val changedImportant = socInt != lastTelemetrySocInt ||
            snap.gear != lastTelemetryGear ||
            snap.chargingStatus != lastTelemetryCharging
        if (!changedImportant && (now - lastTelemetryPushMs) < TELEMETRY_PUSH_INTERVAL_MS) return

        lastTelemetryPushMs = now
        lastTelemetrySocInt = socInt
        lastTelemetryGear = snap.gear
        lastTelemetryCharging = snap.chargingStatus

        val app = context.applicationContext
        val includeTrips = (now - lastTripsSentMs) > 30_000L
        if (includeTrips) lastTripsSentMs = now

        telemetryExecutor.execute {
            if (activeSession !== s || s.channel.isClosed) return@execute
            runCatching {
                val settings = Settings(app)
                val payload = buildOutboundTelemetryJson(settings, snap, includeTrips)
                if (!s.sendTelemetry(payload)) {
                    s.channel.close()
                }
            }
        }
    }

    // ------------------------------------------------------------------ Ciclo de vida interno

    @Volatile
    private var bridgeKey: java.security.KeyPair? = null

    /**
     * The car's fixed key for the encrypted bridge (#134): made once and kept in the app's private storage (not in
     * backups). Phones pin its fingerprint, shown in the pairing QR.
     */
    @Synchronized
    private fun carKey(app: Context): java.security.KeyPair {
        bridgeKey?.let { return it }
        val prefs = app.getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
        val priv = prefs.getString(KEY_BRIDGE_PRIVATE, "").orEmpty()
        val pub = prefs.getString(KEY_BRIDGE_PUBLIC, "").orEmpty()
        val loaded = if (priv.isNotEmpty() && pub.isNotEmpty()) runCatching { BridgeCrypto.loadKeyPair(priv, pub) }.getOrNull() else null
        val kp = loaded ?: BridgeCrypto.newKeyPair().also {
            prefs.edit()
                .putString(KEY_BRIDGE_PRIVATE, BridgeCrypto.privateB64(it))
                .putString(KEY_BRIDGE_PUBLIC, BridgeCrypto.publicB64(it))
                .commit()
            AppLog.i("[CompanionBridge] new bridge key ${BridgeCrypto.fingerprint(BridgeCrypto.publicB64(it))}")
        }
        bridgeKey = kp
        return kp
    }

    @Synchronized
    private fun ensureRegistry(app: Context): PairingRegistry {
        registry?.let { return it }
        val prefs = app.getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
        val store = object : TokenStore {
            override fun loadTokens(): Map<String, String> {
                val raw = prefs.getString(KEY_TOKENS_JSON, "{}") ?: "{}"
                return runCatching {
                    val obj = JSONObject(raw)
                    val map = LinkedHashMap<String, String>()
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        map[k] = obj.optString(k, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_phone_cap))
                    }
                    map
                }.getOrDefault(emptyMap())
            }

            override fun saveTokens(tokens: Map<String, String>) {
                val obj = JSONObject()
                for ((k, v) in tokens) obj.put(k, v)
                prefs.edit().putString(KEY_TOKENS_JSON, obj.toString()).apply()
            }
        }
        return PairingRegistry(store).also { registry = it }
    }

    @Synchronized
    private fun syncRunningState(app: Context) {
        val enabled = Settings(app).btCompanionEnabled
        val stillPairing = pairingActive.get() && (registry?.isPairing() == true)
        if (pairingActive.get() && !stillPairing) pairingActive.set(false)
        val wantRunning = (enabled && refCount.get() > 0) || stillPairing
        if (wantRunning && !running.get()) {
            startServers(app)
        } else if (!wantRunning && running.get()) {
            stopServers()
        } else {
            refreshStatus()
        }
    }

    @Synchronized
    private fun startServers(app: Context) {
        if (!running.compareAndSet(false, true)) return
        tcpReady = false
        btReady = false
        lastErrorText = ""
        AppLog.i("[CompanionBridge] Starting on-demand TCP :${BridgeConstants.TCP_PORT} + UDP :${BridgeConstants.UDP_DISCOVERY_PORT} + BT RFCOMM (secure + insecure)")
        tcpThread = Thread({ runTcpAcceptLoop(app) }, "QonectaBridge-TCP").apply {
            isDaemon = true
            start()
        }
        udpThread = Thread({ runUdpDiscoveryLoop(app) }, "QonectaBridge-UDP").apply {
            isDaemon = true
            start()
        }
        btInsecureThread = Thread({ runBtAcceptLoop(app, insecure = true) }, "QonectaBridge-BT-Insec").apply {
            isDaemon = true
            start()
        }
        btThread = Thread({ runBtAcceptLoop(app, insecure = false) }, "QonectaBridge-BT").apply {
            isDaemon = true
            start()
        }
        refreshStatus()
    }

    @Synchronized
    private fun stopServers() {
        running.set(false)
        tcpReady = false
        btReady = false
        runCatching { tcpServer?.close() }
        tcpServer = null
        runCatching { udpSocket?.close() }
        udpSocket = null
        runCatching { btServer?.close() }
        btServer = null
        runCatching { btInsecureServer?.close() }
        btInsecureServer = null
        runCatching { activeSession?.channel?.close() }
        activeSession = null
        com.headqlink.unit.extended.emu.EmuInput.clearRemotePads()
        tcpThread?.interrupt()
        tcpThread = null
        udpThread?.interrupt()
        udpThread = null
        btThread?.interrupt()
        btThread = null
        btInsecureThread?.interrupt()
        btInsecureThread = null
        refreshStatus()
    }

    private fun runTcpAcceptLoop(app: Context) {
        while (running.get()) {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(java.net.InetSocketAddress(BridgeConstants.TCP_PORT))
                    soTimeout = 2_000
                }
                tcpServer = ss
                tcpReady = true
                refreshStatus()
                while (running.get() && !ss.isClosed) {
                    val sock = try {
                        ss.accept()
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    Thread({
                        runCatching {
                            sock.tcpNoDelay = true
                            sock.keepAlive = true
                            sock.soTimeout = BridgeConstants.READ_TIMEOUT_MS
                            val ch = LineChannel(sock.getInputStream(), sock.getOutputStream()) {
                                runCatching { sock.close() }
                            }
                            handleClientChannel(app, ch, transport = "Wi-Fi")
                        }.onFailure { runCatching { sock.close() } }
                    }, "QonectaBridge-TcpClient").apply { isDaemon = true }.start()
                }
            } catch (e: Exception) {
                tcpReady = false
                if (running.get()) {
                    AppLog.w("[CompanionBridge] TCP listener retry: ${e.message}")
                    refreshStatus()
                    sleepQuietly(3_000L)
                }
            } finally {
                tcpReady = false
                runCatching { tcpServer?.close() }
                tcpServer = null
            }
        }
    }

    /** Emite un beacon UDP :5298 anunciando que Qonecta Unit está arriba para despertar al Companion al instante. */
    private fun broadcastReadyBeacon(app: Context) {
        runCatching {
            val settings = Settings(app)
            val carName = settings.vehicleDisplayName.ifBlank { "Leapmotor C10" }
            val ipsArr = JSONArray()
            collectLocalIpv4Addresses().forEach { ipsArr.put(it) }
            val payload = JSONObject()
                .put("magic", BridgeConstants.UDP_DISCOVERY_REPLY_MAGIC)
                .put("port", BridgeConstants.TCP_PORT)
                .put("car", carName)
                .put("ver", BuildConfig.VERSION_NAME)
                .put("pairing", pairingActive.get())
                .put("ips", ipsArr)
                .toString()
                .toByteArray(Charsets.UTF_8)

            val targets = LinkedHashSet<java.net.InetAddress>()
            runCatching {
                val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
                while (ifaces != null && ifaces.hasMoreElements()) {
                    val nif = ifaces.nextElement()
                    if (!nif.isUp || nif.isLoopback) continue
                    for (ia in nif.interfaceAddresses) {
                        val addr = ia.address
                        if (addr is java.net.Inet4Address && !addr.isLoopbackAddress) {
                            ia.broadcast?.let { targets.add(it) }
                        }
                    }
                }
            }
            runCatching { targets.add(java.net.InetAddress.getByName("255.255.255.255")) }

            java.net.DatagramSocket().use { sock ->
                sock.broadcast = true
                for (t in targets) {
                    runCatching {
                        sock.send(java.net.DatagramPacket(payload, payload.size, t, BridgeConstants.UDP_DISCOVERY_PORT))
                    }
                }
            }
        }
    }

    /** Respondedor UDP :5298 para autodescubrimiento instantáneo en Hotspot móvil, Hotspot coche, Wi-Fi Direct o Wi-Fi local. */
    private fun runUdpDiscoveryLoop(app: Context) {
        while (running.get()) {
            try {
                val ds = java.net.DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(java.net.InetSocketAddress(BridgeConstants.UDP_DISCOVERY_PORT))
                    soTimeout = 2_000
                }
                udpSocket = ds
                Thread({
                    val delays = longArrayOf(0L, 700L, 1_100L)
                    for (delayMs in delays) {
                        if (delayMs > 0L) sleepQuietly(delayMs)
                        if (!running.get() || isConnected) break
                        broadcastReadyBeacon(app)
                    }
                }, "QonectaBridge-UdpBeacon").apply { isDaemon = true }.start()
                val buf = ByteArray(256)
                val pkt = java.net.DatagramPacket(buf, buf.size)
                while (running.get() && !ds.isClosed) {
                    try {
                        pkt.length = buf.size
                        ds.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val req = String(pkt.data, pkt.offset, pkt.length, Charsets.UTF_8).trim()
                    if (req.startsWith(BridgeConstants.UDP_DISCOVERY_PROBE)) {
                        val settings = Settings(app)
                        val carName = settings.vehicleDisplayName.ifBlank { "Leapmotor C10" }
                        val ipsArr = JSONArray()
                        collectLocalIpv4Addresses().forEach { ipsArr.put(it) }
                        val reply = JSONObject()
                            .put("magic", BridgeConstants.UDP_DISCOVERY_REPLY_MAGIC)
                            .put("port", BridgeConstants.TCP_PORT)
                            .put("car", carName)
                            .put("ver", BuildConfig.VERSION_NAME)
                            .put("pairing", pairingActive.get())
                            .put("ips", ipsArr)
                            .toString()
                            .toByteArray(Charsets.UTF_8)
                        runCatching {
                            ds.send(java.net.DatagramPacket(reply, reply.size, pkt.address, pkt.port))
                        }
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    AppLog.w("[CompanionBridge] UDP discovery retry: ${e.message}")
                    sleepQuietly(3_000L)
                }
            } finally {
                runCatching { udpSocket?.close() }
                udpSocket = null
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun runBtAcceptLoop(app: Context, insecure: Boolean) {
        // Pequeño respiro inicial para no competir con el arranque del handshake Bluetooth de AA/CarPlay
        sleepQuietly(if (insecure) 400L else 1_200L)
        while (running.get()) {
            try {
                val hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                if (!hasPerm) {
                    if (insecure) {
                        lastErrorText = "Falta permiso Bluetooth en Qonecta Unit"
                        refreshStatus()
                    }
                    sleepQuietly(5_000L)
                    continue
                }
                val adapter = BluetoothHelper.getBluetoothAdapter(app)
                if (adapter == null || !adapter.isEnabled) {
                    if (insecure) {
                        lastErrorText = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_car_bt_off)
                        refreshStatus()
                    }
                    sleepQuietly(5_000L)
                    continue
                }
                // Si el handshake WPP inalámbrico de Android Auto está en curso, esperar 2 s
                val aaStatus = AapService.wirelessStatusText.value.orEmpty().lowercase()
                if (aaStatus.contains("handshake") || aaStatus.contains("bluetooth")) {
                    sleepQuietly(2_000L)
                }
                val ss = if (insecure) {
                    adapter.listenUsingInsecureRfcommWithServiceRecord(
                        BridgeConstants.RFCOMM_INSECURE_NAME,
                        BridgeConstants.RFCOMM_INSECURE_UUID,
                    )
                } else {
                    adapter.listenUsingRfcommWithServiceRecord(
                        BridgeConstants.RFCOMM_NAME,
                        BridgeConstants.RFCOMM_UUID,
                    )
                }
                if (insecure) btInsecureServer = ss else btServer = ss
                btReady = true
                lastErrorText = ""
                AppLog.i("[CompanionBridge] BT RFCOMM (${if (insecure) "insecure" else "secure"}) listening")
                refreshStatus()
                while (running.get()) {
                    val sock = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    Thread({
                        runCatching {
                            val ch = LineChannel(sock.inputStream, sock.outputStream) {
                                runCatching { sock.close() }
                            }
                            handleClientChannel(app, ch, transport = "Bluetooth")
                        }.onFailure { runCatching { sock.close() } }
                    }, "QonectaBridge-BtClient").apply { isDaemon = true }.start()
                }
            } catch (e: Exception) {
                if (running.get()) {
                    AppLog.w("[CompanionBridge] BT RFCOMM (${if (insecure) "insecure" else "secure"}) retry: ${e.message}")
                    if (insecure && btServer == null) {
                        btReady = false
                        lastErrorText = e.message.orEmpty()
                        refreshStatus()
                    }
                    sleepQuietly(5_000L)
                }
            } finally {
                if (insecure) {
                    runCatching { btInsecureServer?.close() }
                    btInsecureServer = null
                } else {
                    runCatching { btServer?.close() }
                    btServer = null
                }
                if (btServer == null && btInsecureServer == null) {
                    btReady = false
                }
            }
        }
    }

    fun collectLocalIpv4Addresses(): List<String> {
        val found = LinkedHashSet<String>()
        runCatching {
            val ifaces = java.net.NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is java.net.Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        val host = a.hostAddress?.trim().orEmpty()
                        if (host.isNotBlank() && !host.startsWith("127.")) {
                            found.add(host)
                        }
                    }
                }
            }
        }
        return found.sortedByDescending { ip ->
            when {
                ip.startsWith("192.168.49.") -> 4
                ip.startsWith("192.168.") -> 3
                ip.startsWith("10.") -> 2
                ip.startsWith("172.") -> 1
                else -> 0
            }
        }
    }

    private fun handleClientChannel(app: Context, channel: LineChannel, transport: String) {
        val reg = ensureRegistry(app)
        val settings = Settings(app)
        val carName = settings.vehicleDisplayName.ifBlank { "Leapmotor C10" }
        val session = BridgeServerSession(
            channel = channel,
            transport = transport,
            auth = reg,
            carName = carName,
            carAppVersion = BuildConfig.VERSION_NAME,
            carVersionCode = BuildConfig.VERSION_CODE,
            logsProvider = { maxLines -> collectRedactedLogs(app, maxLines) },
            telemetryHandler = { msg -> handleInboundTelemetry(app, msg.payloadJson) },
            apkPushHandler = { startMsg, reply -> handleSafeOtaPush(app, startMsg, reply) },
            gatewayHandler = { msg ->
                PhoneInternetRoute.onOffer(app, msg)
                // #143: tell the phone every local address of the car at once, so its gateway lets the web in too.
                if (msg.hosts.isNotEmpty()) pushPreferencesNow()
            },
            labHandler = { cmd -> com.headqlink.unit.probe.CarLabBridge.handle(app, cmd) },
            carKey = runCatching { carKey(app) }.getOrNull(),
            emuPadHandler = { msg ->
                com.headqlink.unit.extended.emu.EmuInput.applyRemotePad(
                    msg.player,
                    msg.mask,
                    msg.active,
                    msg.deviceName,
                )
            },
        )

        val accepted = runCatching { session.handshake() }.getOrDefault(false)
        if (!accepted) {
            channel.close()
            refreshStatus()
            return
        }
        AppLog.i("[CompanionBridge] phone connected over $transport (${if (session.isEncrypted) "encrypted" else "plain text: older Companion"})")

        // Si acababa de emparejar con éxito, persistir btCompanionEnabled=true y cerrar ventana de emparejamiento
        if (pairingActive.getAndSet(false)) {
            settings.btCompanionEnabled = true
        }
        // #157: keep listening after the driver leaves Unit+, so a dropped link comes back on its own.
        CompanionListenService.start(app)

        // Si ya había una sesión activa: Wi-Fi tiene prioridad sobre Bluetooth (o reemplaza sesión caída)
        val prev = activeSession
        if (prev != null && !prev.channel.isClosed) {
            if (prev.transport == "Wi-Fi" && transport == "Bluetooth") {
                AppLog.i("[CompanionBridge] Keeping faster Wi-Fi session over secondary BT client")
                channel.close()
                return
            }
            runCatching { prev.channel.close() }
        }

        activeSession = session
        lastTelemetryPushMs = 0L
        lastTripsSentMs = 0L
        tracksSentThisSession.clear()
        AppLog.i("[CompanionBridge] Connected: ${session.deviceName} via $transport")
        refreshStatus()

        // Enviar snapshot inicial inmediato
        val snap = SafeLeapBatteryProbe.snapshot.value
        onVehicleSnapshot(app, snap)

        try {
            session.runLoop()
        } finally {
            com.headqlink.unit.extended.emu.EmuInput.clearRemotePads()
            if (activeSession === session) {
                activeSession = null
                com.headqlink.unit.extended.plus.PlusPhoneBatteryBus.clearCompanion()
                refreshStatus()
            }
            AppLog.i("[CompanionBridge] Disconnected: ${session.deviceName} ($transport)")
            PhoneInternetRoute.onBridgeClosed(app)
        }
    }

    // ------------------------------------------------------------------ Telemetría bidireccional

    private const val TRACKS_PER_PAYLOAD = 3
    private const val TRACK_MAX_POINTS = 120

    /** [[lat, lon], …] rounded to ~1 m and thinned to at most [TRACK_MAX_POINTS] (first and last kept). */
    internal fun encodeTrack(points: List<Pair<Double, Double>>): JSONArray {
        val out = JSONArray()
        val n = points.size
        val step = if (n <= TRACK_MAX_POINTS) 1.0 else (n - 1).toDouble() / (TRACK_MAX_POINTS - 1)
        var lastIdx = -1
        var k = 0
        while (true) {
            val idx = if (step == 1.0) k else Math.round(k * step).toInt()
            if (idx >= n) break
            if (idx != lastIdx) {
                val (lat, lon) = points[idx]
                out.put(JSONArray().put(Math.round(lat * 1e5) / 1e5).put(Math.round(lon * 1e5) / 1e5))
                lastIdx = idx
            }
            if (idx == n - 1) break
            k++
        }
        return out
    }

    /** The car's own IPv4 addresses on local links (Wi‑Fi Direct, Wi‑Fi, hotspot), never public ones. */
    internal fun localIpv4Addresses(): List<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet4Address>()
            .filter { it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }
            .distinct()
    }.getOrDefault(emptyList())

    private fun buildOutboundTelemetryJson(
        settings: Settings,
        snap: SafeLeapBatteryProbe.VehicleSnapshot,
        includeTrips: Boolean,
    ): String {
        val o = JSONObject()
        o.put("ts", System.currentTimeMillis())
        // #143: the car's local addresses. The web engine (Chromium) leaves through the car's default network, so it
        // reaches the phone's internet gateway from another address than Wi‑Fi Direct, which the phone refused.
        localIpv4Addresses().takeIf { it.isNotEmpty() }?.let { o.put("carIps", org.json.JSONArray(it)) }
        fun putNum(k: String, v: Double) {
            if (!v.isNaN() && !v.isInfinite()) o.put(k, v)
        }
        putNum("soc", snap.socPct)
        putNum("rangeKm", snap.evRangeKm)
        putNum("fuelPct", snap.fuelPct)
        putNum("fuelRangeKm", snap.fuelRangeKm)
        o.put("isReev", snap.isReev)
        putNum("speedKmh", snap.speedKmh)
        putNum("powerKw", snap.session.instantPowerKw)
        putNum("hvacKw", snap.session.hvacPowerKw)
        putNum("auxKw", 0.35)
        o.put("acOn", snap.acOn == true)
        val cabinAvg = when {
            !snap.tempLeftC.isNaN() && !snap.tempRightC.isNaN() -> (snap.tempLeftC + snap.tempRightC) / 2.0
            !snap.tempLeftC.isNaN() -> snap.tempLeftC
            !snap.tempRightC.isNaN() -> snap.tempRightC
            else -> Double.NaN
        }
        putNum("cabinC", cabinAvg)
        putNum("extC", snap.effectiveExteriorTempC)
        o.put("charging", com.headqlink.unit.extended.ChargeState.isCharging(snap.chargingStatus))
        o.put("gear", snap.gearCode)
        putNum("tripKm", snap.session.tripDistanceKm)
        o.put("tripDurationSec", snap.session.tripDurationSec)
        putNum("tripKwh", snap.session.tripEnergyKwh)
        putNum("avgKwh100", snap.session.tripAvgKwh100)

        o.put(
            "unitConn",
            JSONObject()
                .put("btCompanion", settings.btCompanionEnabled)
                .put("wifi5g", settings.wifi5gEnabled)
                .put("hotspot", settings.hotspotModeEnabled)
                .put("usb", settings.usbModeEnabled)
                .put("aaConnected", !AapService.wirelessStatusText.value.isNullOrBlank()),
        )

        if (settings.tariffUpdatedAtMs > 0L) {
            o.put(
                "pricing",
                JSONObject()
                    .put("homeElecEurKwh", settings.tariffHomeElecEur.toDouble())
                    .put("dcFastElecEurKwh", settings.tariffDcFastEur.toDouble())
                    .put("gasolineEurLiter", settings.tariffPetrolEurL.toDouble())
                    .put("dieselEurLiter", settings.tariffDieselEurL.toDouble())
                    .put("tariffMode", settings.tariffMode)
                    .put("isReevMode", snap.isReev)
                    .put("updatedAtMs", settings.tariffUpdatedAtMs),
            )
        }

        val chargerPrefsCfg = settings.loadChargerPreferences()
        if (chargerPrefsCfg.updatedAtMs > 0L) {
            o.put("chargerPrefs", chargerPrefsCfg.toJson())
        }
        o.put("navApp", settings.preferredNavApp)

        val deletedSet = settings.deletedTripIdSet()
        val hiddenSet = settings.hiddenTripIdSet()
        if (deletedSet.isNotEmpty()) {
            val dArr = JSONArray()
            deletedSet.take(200).forEach { dArr.put(it) }
            o.put("deletedTripIds", dArr)
        }
        if (hiddenSet.isNotEmpty()) {
            val hArr = JSONArray()
            hiddenSet.take(200).forEach { hArr.put(it) }
            o.put("hiddenTripIds", hArr)
        }

        if (includeTrips && snap.session.savedTrips.isNotEmpty()) {
            val arr = JSONArray()
            var trackBudget = TRACKS_PER_PAYLOAD
            for (tr in snap.session.savedTrips.take(30)) {
                if (tr.startTimeMs in deletedSet) continue
                val jo = JSONObject()
                    .put("id", tr.id)
                    .put("startTimeMs", tr.startTimeMs)
                    .put("endTimeMs", tr.endTimeMs)
                    .put("distanceKm", tr.distanceKm)
                    .put("durationSec", tr.durationSec)
                    .put("durationMin", (tr.durationSec / 60L).coerceAtLeast(1L))
                    .put("avgSpeedKmh", tr.avgSpeedKmh)
                    .put("maxSpeedKmh", tr.maxSpeedKmh)
                    .put("energyKwh", tr.energyKwh)
                    .put("recoveredKwh", tr.recoveredKwh)
                    .put("avgKwh100", tr.avgKwh100)
                    .put("elevationGainM", tr.elevationGainM)
                    .put("elevationLossM", tr.elevationLossM)
                    .put("hidden", tr.startTimeMs in hiddenSet)
                if (!tr.startSoc.isNaN()) jo.put("startSoc", tr.startSoc)
                if (!tr.endSoc.isNaN()) jo.put("endSoc", tr.endSoc)
                if (tr.sparkline.isNotEmpty()) {
                    val sp = JSONArray()
                    tr.sparkline.take(40).forEach { sp.put(it.toDouble()) }
                    jo.put("sparkline", sp)
                }
                // GPS route for the phone's trip map: a few trips per packet, each sent once per
                // connection, never for trips the driver hid.
                val hidden = tr.startTimeMs in hiddenSet
                if (!hidden && trackBudget > 0 && tr.gpsTrack.size >= 2 && tr.startTimeMs !in tracksSentThisSession) {
                    jo.put("track", encodeTrack(tr.gpsTrack))
                    tracksSentThisSession.add(tr.startTimeMs)
                    trackBudget--
                }
                arr.put(jo)
            }
            o.put("trips", arr)
        }
        return o.toString()
    }

    private fun handleInboundTelemetry(app: Context, json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        val settings = Settings(app)

        // 0. Batería en vivo del teléfono enviada por Qonecta Companion (BT o Wi-Fi)
        o.optJSONObject("phoneBattery")?.let { pb ->
            val pct = pb.optInt("pct", -1)
            val charging = pb.optBoolean("charging", false)
            if (pct in 0..100) {
                com.headqlink.unit.extended.plus.PlusPhoneBatteryBus.updateFromCompanion(pct, charging)
            }
        }

        // 1. Tarifas de energía/combustible sincronizadas desde el móvil
        o.optJSONObject("pricing")?.let { p ->
            val remoteTs = p.optLong("updatedAtMs", 0L)
            if (remoteTs > settings.tariffUpdatedAtMs) {
                settings.tariffHomeElecEur = p.optDouble("homeElecEurKwh", 0.16).toFloat()
                settings.tariffDcFastEur = p.optDouble("dcFastElecEurKwh", 0.42).toFloat()
                settings.tariffPetrolEurL = p.optDouble("gasolineEurLiter", 1.62).toFloat()
                settings.tariffDieselEurL = p.optDouble("dieselEurLiter", 1.52).toFloat()
                settings.tariffMode = p.optInt("tariffMode", 0)
                settings.tariffUpdatedAtMs = remoteTs
                _configSyncVersion.value = _configSyncVersion.value + 1L
                AppLog.i("[CompanionBridge] Applied pricing sync from phone (mode=${settings.tariffMode})")
            }
        }

        // 1a. Redes y cargadores favoritos/evitados + app de navegación sincronizados desde Companion
        o.optString("navApp", "").trim().takeIf { it == "maps" || it == "waze" }?.let { incomingNav ->
            if (settings.preferredNavApp != incomingNav) {
                settings.preferredNavApp = incomingNav
                _configSyncVersion.value = _configSyncVersion.value + 1L
            }
        }
        o.optJSONObject("chargerPrefs")?.let { cpObj ->
            val incoming = com.headqlink.unit.bridge.ChargerPreferences.Config.fromJson(cpObj)
            val local = settings.loadChargerPreferences()
            if (incoming.updatedAtMs > local.updatedAtMs) {
                settings.saveChargerPreferences(incoming)
                _configSyncVersion.value = _configSyncVersion.value + 1L
                AppLog.i("[CompanionBridge] Applied chargerPrefs sync from phone (nets=${incoming.networkStates.size}, marks=${incoming.stationMarks.size})")
            }
        }

        // 1b. Privacidad y borrado de viajes bidireccional (Companion → Unit+ Extended)
        val incomingDeleted = mutableSetOf<Long>()
        o.optJSONArray("deletedTripIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optLong(i, 0L)
                if (id > 0L) incomingDeleted.add(id)
            }
        }
        if (incomingDeleted.isNotEmpty()) {
            val mergedDeleted = (settings.deletedTripIdSet() + incomingDeleted).take(200)
            settings.deletedTripIdsCsv = mergedDeleted.joinToString(",")
            SafeLeapBatteryProbe.deleteSavedTrips(app, incomingDeleted)
            _configSyncVersion.value = _configSyncVersion.value + 1L
        }
        if (o.has("hiddenTripIds") || o.has("unhiddenTripIds")) {
            val curHidden = if (o.optBoolean("replaceHiddenSet", false)) {
                mutableSetOf()
            } else {
                settings.hiddenTripIdSet().toMutableSet()
            }
            o.optJSONArray("hiddenTripIds")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optLong(i, 0L)
                    if (id > 0L) curHidden.add(id)
                }
            }
            o.optJSONArray("unhiddenTripIds")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optLong(i, 0L)
                    if (id > 0L) curHidden.remove(id)
                }
            }
            curHidden.removeAll(settings.deletedTripIdSet())
            val nextCsv = curHidden.take(200).joinToString(",")
            if (nextCsv != settings.hiddenTripIdsCsv) {
                settings.hiddenTripIdsCsv = nextCsv
                _configSyncVersion.value = _configSyncVersion.value + 1L
            }
        }

        // 2. Configuración «desde el sofá» (Home Assistant, IPTV M3U, color 3D, color barra)
        o.optJSONObject("configSync")?.let { cfg ->
            var changed = false
            cfg.optString("haUrl", "").trim().takeIf { it.startsWith("http") }?.let {
                settings.haUrl = it.trimEnd('/')
                changed = true
            }
            cfg.optString("haToken", "").trim().takeIf { it.isNotEmpty() }?.let {
                settings.haToken = it
                changed = true
            }
            if (cfg.has("customIptvUrl")) {
                settings.customIptvUrl = cfg.optString("customIptvUrl", "").trim()
                changed = true
            }
            if (cfg.has("customRadioM3uUrl")) {
                settings.customRadioM3uUrl = cfg.optString("customRadioM3uUrl", "").trim()
                changed = true
            }
            cfg.optString("car3dColor", "").trim().takeIf { it.matches(Regex("^#[0-9a-fA-F]{6}$")) }?.let {
                settings.car3dColor = it.lowercase()
                changed = true
            }
            if (cfg.has("extendedRailColorHex")) {
                val railHex = cfg.optString("extendedRailColorHex", "").trim()
                if (railHex.isEmpty() || railHex.matches(Regex("^#[0-9a-fA-F]{6}$"))) {
                    settings.extendedRailColorHex = railHex.lowercase()
                    changed = true
                }
            }
            if (changed) {
                _configSyncVersion.value = _configSyncVersion.value + 1L
                AppLog.i("[CompanionBridge] Applied configSync from phone")
            }
        }

        // 3. Destino compartido desde el móvil («Enviar al C10»)
        o.optJSONObject("planDestination")?.let { dest ->
            val lat = if (dest.isNull("lat")) Double.NaN else dest.optDouble("lat", Double.NaN)
            val lon = if (dest.isNull("lon")) Double.NaN else dest.optDouble("lon", Double.NaN)
            val name = dest.optString("name", "").trim()
            val query = dest.optString("query", name).trim()
            if (query.isNotEmpty() || (!lat.isNaN() && !lon.isNaN())) {
                _incomingDestination.value = IncomingDestination(
                    id = destSeq.getAndIncrement(),
                    name = name.ifEmpty { query },
                    query = query,
                    lat = lat,
                    lon = lon,
                )
                AppLog.i("[CompanionBridge] Received planDestination: ${name.ifEmpty { query }}")
            }
        }

        // 4. Enriquecimiento opcional Cloud → C10 3D (puertas, maletero, TPMS, odómetro, clima, ETA carga)
        // Official picture of the car and its exact model (B05, B10…) for the «Car status» card.
        o.optJSONObject("carPhoto")?.let { cp ->
            if (cp.optBoolean("clear")) com.headqlink.unit.extended.CarPhotoStore.clearOwn(app)
            val b64 = cp.optString("b64")
            if (b64.isNotEmpty() && b64.length <= com.headqlink.unit.extended.CarPhotoStore.MAX_PHOTO_BYTES * 4 / 3 + 8) {
                runCatching { android.util.Base64.decode(b64, android.util.Base64.NO_WRAP) }.getOrNull()?.let {
                    com.headqlink.unit.extended.CarPhotoStore.savePhoto(app, cp.optString("model"), it, cp.optBoolean("own"))
                }
            }
        }
        o.optJSONObject("cloudEnrich")?.optString("carModel")?.takeIf { it.isNotBlank() }?.let {
            com.headqlink.unit.extended.CarPhotoStore.setModel(app, it)
        }
        o.optJSONObject("cloudEnrich")?.let { ce ->
            val doors = BooleanArray(4)
            ce.optJSONArray("doors")?.let { arr ->
                for (i in 0 until minOf(4, arr.length())) doors[i] = arr.optBoolean(i, false)
            }
            val tyresBar = DoubleArray(4) { Double.NaN }
            ce.optJSONArray("tyresBar")?.let { arr ->
                for (i in 0 until minOf(4, arr.length())) {
                    if (arr.isNull(i)) continue
                    val raw = arr.optDouble(i, Double.NaN)
                    val bar = when {
                        raw.isNaN() -> Double.NaN
                        raw in 0.5..5.5 -> raw
                        raw in 50.0..550.0 -> raw / 100.0
                        else -> Double.NaN
                    }
                    if (!bar.isNaN()) tyresBar[i] = bar
                }
            }
            val tyresWarn = BooleanArray(4)
            ce.optJSONArray("tyresWarn")?.let { arr ->
                for (i in 0 until minOf(4, arr.length())) tyresWarn[i] = arr.optBoolean(i, false)
            }
            val tyresTemp = DoubleArray(4) { Double.NaN }
            ce.optJSONArray("tyresTempC")?.let { arr ->
                for (i in 0 until minOf(4, arr.length())) {
                    if (arr.isNull(i)) continue
                    val v = arr.optDouble(i, Double.NaN)
                    if (!v.isNaN() && v in -40.0..120.0) tyresTemp[i] = v
                }
            }
            val odo = if (ce.isNull("odometerKm")) Double.NaN else ce.optDouble("odometerKm", Double.NaN)
            val batMin = if (ce.isNull("batTempMinC")) Double.NaN else ce.optDouble("batTempMinC", Double.NaN)
            val interiorT = if (ce.isNull("interiorTempC")) Double.NaN else ce.optDouble("interiorTempC", Double.NaN)
            val cloudKw = if (ce.isNull("powerKw")) Double.NaN else ce.optDouble("powerKw", Double.NaN)
            val eta = ce.optInt("chargeEtaMin", -1)
            fun optNum(key: String): Double = if (ce.isNull(key)) Double.NaN else ce.optDouble(key, Double.NaN)
            fun optBoolNullable(key: String): Boolean? = if (ce.has(key) && !ce.isNull(key)) ce.optBoolean(key) else null
            companionCloudEnrich = CloudEnrichSnapshot(
                doors = doors,
                boot = ce.optBoolean("boot", false),
                tyresBar = tyresBar,
                tyresWarn = tyresWarn,
                tyresTempC = tyresTemp,
                odometerKm = odo,
                batTempMinC = batMin,
                interiorTempC = interiorT,
                cloudPowerKw = cloudKw,
                chargeEtaMin = eta,
                preciseSocPct = optNum("preciseSocPct"),
                batteryVoltageV = optNum("batteryVoltageV"),
                batteryCurrentA = optNum("batteryCurrentA"),
                batteryThermalRequest = ce.optInt("batteryThermalRequest", -1),
                acCharging = optBoolNullable("acCharging"),
                dcCharging = optBoolNullable("dcCharging"),
                chargeCompleted = optBoolNullable("chargeCompleted"),
                fuelLiters = optNum("fuelLiters"),
                combinedRangeKm = optNum("combinedRangeKm"),
                speedLimitKmh = optNum("speedLimitKmh"),
                speedLimitActive = optBoolNullable("speedLimitActive"),
                locked = optBoolNullable("locked"),
                powerOn = optBoolNullable("powerOn"),
                receivedAtMs = System.currentTimeMillis(),
                source = SOURCE_COMPANION,
            )
            publishMergedCloudEnrich()
        }
    }

    // ------------------------------------------------------------------ Logs redactados remotos

    private fun collectRedactedLogs(app: Context, maxLines: Int): Pair<String, String> {
        val base = DiagnosticReport.build(app)
        val combined = buildString {
            append(base)
            val snap = SafeLeapBatteryProbe.snapshot.value
            appendLine()
            appendLine("--- Vehicle Trips & Telemetry Snapshot (read-only) ---")
            appendLine(
                "SoC=${if (snap.hasBatteryData) "${snap.socPct.toInt()}%" else "-"} | " +
                    "Range=${if (!snap.evRangeKm.isNaN()) "${snap.evRangeKm.toInt()} km" else "-"} | " +
                    "NomBat=${if (!snap.nominalBatteryKwh.isNaN()) "${snap.nominalBatteryKwh} kWh" else "-"} | " +
                    "Gear=${snap.gearCode} | Speed=${snap.speedKmh.toInt()} km/h | " +
                    "ExtC=${if (!snap.effectiveExteriorTempC.isNaN()) snap.effectiveExteriorTempC else "-"} | " +
                    "SavedTrips=${snap.session.savedTrips.size}"
            )
            for (tr in snap.session.savedTrips.take(10)) {
                appendLine(
                    String.format(
                        java.util.Locale.US,
                        "  Trip id=%d | %.2f km | %d s | %.1f kWh/100 | avg %.0f / max %.0f km/h | gpsPts=%d",
                        tr.startTimeMs,
                        tr.distanceKm,
                        tr.durationSec,
                        tr.avgKwh100,
                        tr.avgSpeedKmh,
                        tr.maxSpeedKmh,
                        tr.gpsTrack.size,
                    )
                )
            }
            val cpDir = File(app.filesDir, "session_logs")
            val cpLog = com.shilapi.xcertplay.SessionLogFile.REPORT_NAMES
                .map { File(cpDir, it) }
                .firstOrNull { it.isFile && it.length() > 0L }
            if (cpLog != null) {
                runCatching {
                    val tail = cpLog.readLines().takeLast(120)
                    if (tail.isNotEmpty()) {
                        appendLine()
                        appendLine("--- CarPlay Session Log (${cpLog.name}, last ${tail.size} lines) ---")
                        tail.forEach { appendLine(it) }
                    }
                }
            }
        }
        val lines = combined.lines()
        val trimmed = if (lines.size > maxLines) {
            lines.take(80) + listOf("... (${lines.size - maxLines} líneas omitidas) ...") + lines.takeLast(maxLines - 80)
        } else lines
        val name = "qonecta-unit-diag-${System.currentTimeMillis()}.txt"
        return name to (trimmed.joinToString("\n") + labGuestLog(app))
    }

    /** Lab only: the guest apps («Mis apps») and their log lines, which the diagnostic report leaves out. */
    private fun labGuestLog(app: Context): String {
        if (!BuildConfig.CAR_LAB) return ""
        return runCatching {
            val text = Class.forName("com.headqlink.unit.guest.GuestLog")
                .getMethod("build", Context::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(null, app, 700, true) as String
            "\n\n--- Apps invitadas (lab) ---\n$text"
        }.getOrElse { "\n\n--- Apps invitadas (lab): no disponible (${it.javaClass.simpleName}) ---" }
    }

    // ------------------------------------------------------------------ OTA segura sin REQUEST_INSTALL_PACKAGES

    @SuppressLint("MissingPermission")
    private fun handleSafeOtaPush(
        app: Context,
        start: BridgeMessage.ApkPushStart,
        reply: (BridgeMessage) -> Unit,
    ) {
        val safeFileName = start.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "QonectaUnit_update.apk" }
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val expectedSha = start.sha256.trim().lowercase()
        val cacheDir = File(app.cacheDir, "ota_apks").apply { mkdirs() }
        val tmpFile = OtaInputGuard.tempFile(cacheDir, start.id, safeFileName) ?: run {
            AppLog.w("[CompanionBridge] OTA rejected: unsafe file name from the phone")
            reply(BridgeMessage.ApkPushStatus(start.id, "error", 0, "invalid file name", done = true, ok = false))
            return
        }

        val otaStartedMs = android.os.SystemClock.elapsedRealtime()
        fun emitStatus(stage: String, pct: Int, msg: String, done: Boolean = false, ok: Boolean = false) {
            if (done || stage != "receiving" || pct <= 10) {
                AppLog.i("[CompanionBridge] OTA $stage $pct% after ${android.os.SystemClock.elapsedRealtime() - otaStartedMs} ms: $msg")
            }
            updateOtaMessage(msg)
            reply(BridgeMessage.ApkPushStatus(start.id, stage, pct, msg, done = done, ok = ok))
        }

        // Comprobar si ya está en caché con el mismo SHA-256
        val cachedSame = if (expectedSha.length == 64) {
            cacheDir.listFiles()?.firstOrNull { it.isFile && it.length() == start.sizeBytes && sha256Of(it) == expectedSha }
        } else null

        if (cachedSame != null) {
            reply(BridgeMessage.ApkPushReady(start.id, tcpPort = 0, rfcommAvailable = false, alreadyCached = true))
            val savedPath = saveApkToDownloads(app, cachedSame, safeFileName)
            trimOtaCache(app, keep = cachedSame)
            emitStatus("ready", 100, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_apk_ready, savedPath), done = true, ok = true)
            mainHandler.post { CarFiles.openUpdatesFolder(app) }
            return
        }

        val tcpOtaServer = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(java.net.InetSocketAddress(BridgeConstants.APK_PUSH_TCP_PORT))
                soTimeout = 18_000
            }
        }.getOrNull()

        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val btAdapter = if (hasBtPerm) BluetoothHelper.getBluetoothAdapter(app) else null
        val btOtaServer = if (btAdapter != null && btAdapter.isEnabled) {
            runCatching {
                btAdapter.listenUsingRfcommWithServiceRecord(
                    BridgeConstants.APK_PUSH_RFCOMM_NAME,
                    BridgeConstants.APK_PUSH_RFCOMM_UUID,
                )
            }.getOrNull()
        } else null

        reply(
            BridgeMessage.ApkPushReady(
                id = start.id,
                tcpPort = if (tcpOtaServer != null) BridgeConstants.APK_PUSH_TCP_PORT else 0,
                rfcommAvailable = btOtaServer != null,
                alreadyCached = false,
            ),
        )
        emitStatus("waiting", 5, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_apk_waiting, safeFileName))

        var receivedOk = false
        try {
            // Vía 1: TCP directo :5300 (rápido sobre Wi-Fi Direct / Hotspot)
            if (tcpOtaServer != null) {
                val sock = runCatching { tcpOtaServer.accept() }.getOrNull()
                if (sock != null) {
                    sock.use { s ->
                        s.soTimeout = 30_000
                        val bis = BufferedInputStream(s.getInputStream())
                        skipHeaderLine(bis)
                        receivedOk = streamToFileWithProgress(bis, tmpFile, start.sizeBytes) { pct ->
                            emitStatus("receiving", pct, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_wifi, pct.toString()))
                        }
                    }
                }
            }

            // Vía 2: HTTP Pull desde el servidor :8788 del móvil
            if (!receivedOk && start.httpUrls.isNotEmpty()) {
                for (urlStr in start.httpUrls) {
                    if (!OtaInputGuard.isLocalPhoneUrl(urlStr)) {
                        AppLog.w("[CompanionBridge] OTA: skipping a non-local download address")
                        continue
                    }
                    val ok = runCatching {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 5_000
                            readTimeout = 30_000
                        }
                        try {
                            if (conn.responseCode !in 200..299) return@runCatching false
                            streamToFileWithProgress(conn.inputStream, tmpFile, start.sizeBytes) { pct ->
                                emitStatus("receiving", pct, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_apk_receiving, pct.toString()))
                            }
                        } finally {
                            conn.disconnect()
                        }
                    }.getOrDefault(false)
                    if (ok) {
                        receivedOk = true
                        break
                    }
                }
            }

            // Vía 3: Bluetooth RFCOMM de respaldo
            if (!receivedOk && btOtaServer != null) {
                emitStatus("receiving", 10, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_bt_start))
                val btSock = runCatching { btOtaServer.accept(35_000) }.getOrNull()
                if (btSock != null) {
                    btSock.use { s ->
                        val bis = BufferedInputStream(s.inputStream)
                        skipHeaderLine(bis)
                        receivedOk = streamToFileWithProgress(bis, tmpFile, start.sizeBytes) { pct ->
                            emitStatus("receiving", pct, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_bt, pct.toString()))
                        }
                    }
                }
            }

            if (!receivedOk || !tmpFile.isFile || tmpFile.length() <= 0L) {
                runCatching { tmpFile.delete() }
                emitStatus("error", 0, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_apk_incomplete), done = true, ok = false)
                return
            }

            emitStatus("verifying", 96, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_verifying))
            if (expectedSha.length == 64) {
                val actualSha = sha256Of(tmpFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    tmpFile.delete()
                    emitStatus("error", 0, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_sha_mismatch), done = true, ok = false)
                    return
                }
            }

            val savedWhere = saveApkToDownloads(app, tmpFile, safeFileName)
            trimOtaCache(app, keep = tmpFile)
            emitStatus(
                stage = "ready",
                pct = 100,
                msg = com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qy_apk_verified, safeFileName, savedWhere),
                done = true,
                ok = true,
            )
            mainHandler.post { CarFiles.openUpdatesFolder(app) }
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            emitStatus("error", 0, com.headqlink.unit.look.QStr.get(com.andrerinas.openheadunit.R.string.qt_ota_error, e.message ?: e.javaClass.simpleName), done = true, ok = false)
        } finally {
            runCatching { tcpOtaServer?.close() }
            runCatching { btOtaServer?.close() }
        }
    }

    /**
     * Copies of the APKs the Companion sent. The car copies each one to Downloads/QonectaUnit and
     * the user deletes it there, but this private copy stayed forever (1.5 GB on the C10 on 05/12).
     * Keeps only [keep], or the newest one when null, so re-sending the same APK stays instant.
     */
    internal fun trimOtaCache(app: Context, keep: File? = null): String =
        trimOtaDir(File(app.cacheDir, "ota_apks"), keep)

    internal fun trimOtaDir(dir: File, keep: File? = null): String {
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        val kept = keep ?: files.maxByOrNull { it.lastModified() }
        var removed = 0
        var freed = 0L
        for (f in files) {
            if (kept != null && f.absolutePath == kept.absolutePath) continue
            val len = f.length()
            if (runCatching { f.delete() }.getOrDefault(false)) {
                removed++
                freed += len
            }
        }
        val note = "[CompanionBridge] OTA cache: removed $removed old APK copies (${freed / (1024 * 1024)} MB), kept ${kept?.name ?: "none"}"
        if (removed > 0) AppLog.i(note)
        return note
    }

    /** An APK the car saved in Downloads/QonectaUnit for the installer. */
    internal data class SavedApk(val id: Long, val name: String, val addedSec: Long, val bytes: Long)

    /** The ones to remove: every .apk except the newest. Anything that isn't an .apk is left alone. */
    internal fun oldSavedApks(saved: List<SavedApk>): List<SavedApk> {
        val apks = saved.filter { it.name.endsWith(".apk", ignoreCase = true) }
        val newest = apks.maxWithOrNull(compareBy<SavedApk> { it.addedSec }.thenBy { it.id }) ?: return emptyList()
        return apks.filter { it.id != newest.id }
    }

    /**
     * Besides the private cache, the car leaves a visible copy of each APK in Downloads/QonectaUnit so the installer can
     * open it (~75 MB each), and the user had to delete those by hand in Files. At start-up this keeps the newest one
     * and removes the others. Only files this app saved there itself: Android doesn't let it touch anyone else's.
     */
    internal fun trimSavedApks(app: Context): String {
        var removed = 0
        var freed = 0L
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = app.contentResolver
            val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val folder = "${Environment.DIRECTORY_DOWNLOADS}/QonectaUnit"
            val found = ArrayList<SavedApk>()
            runCatching {
                resolver.query(
                    uri,
                    arrayOf(
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.SIZE,
                    ),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} IN (?, ?)",
                    arrayOf("$folder/", folder),
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        found += SavedApk(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getLong(3))
                    }
                }
            }.onFailure { AppLog.w("[CompanionBridge] saved APKs: could not list Downloads/QonectaUnit: ${it.message}") }
            for (a in oldSavedApks(found)) {
                val n = runCatching { resolver.delete(ContentUris.withAppendedId(uri, a.id), null, null) }.getOrDefault(0)
                if (n > 0) {
                    removed++
                    freed += a.bytes
                }
            }
        }
        // Android 9: saveApkToDownloads falls back to the app's own Downloads folder.
        val legacy = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, "QonectaUnit")
        if (legacy.isDirectory) {
            val before = legacy.listFiles()?.filter { it.isFile }.orEmpty()
            val bytesBefore = before.sumOf { it.length() }
            trimOtaDir(legacy)
            val after = legacy.listFiles()?.filter { it.isFile }.orEmpty()
            removed += before.size - after.size
            freed += bytesBefore - after.sumOf { it.length() }
        }
        val note = "[CompanionBridge] Downloads/QonectaUnit: removed $removed old APKs (${freed / (1024 * 1024)} MB), kept the newest"
        if (removed > 0) AppLog.i(note)
        return note
    }

    private fun skipHeaderLine(bis: BufferedInputStream) {
        val lineBuf = ByteArray(128)
        var i = 0
        while (i < lineBuf.size) {
            val b = bis.read()
            if (b == -1 || b == '\n'.code) break
            lineBuf[i++] = b.toByte()
        }
    }

    private fun streamToFileWithProgress(
        input: InputStream,
        dest: File,
        expectedBytes: Long,
        onPct: (Int) -> Unit,
    ): Boolean {
        val total = expectedBytes.coerceAtLeast(1L)
        var written = 0L
        var lastPct = -1
        val startedMs = android.os.SystemClock.elapsedRealtime()
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(32 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } > 0) {
                out.write(buf, 0, read)
                written += read
                val pct = ((written * 95L) / total).toInt().coerceIn(1, 95)
                if (pct >= lastPct + 10) {
                    lastPct = pct
                    onPct(pct)
                }
                if (expectedBytes > 0L && written >= expectedBytes) break
            }
            out.flush()
        }
        val tookMs = (android.os.SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L)
        AppLog.i("[CompanionBridge] OTA received $written/$expectedBytes bytes in $tookMs ms (${written / tookMs} KB/s)")
        return expectedBytes <= 0L || written >= expectedBytes
    }

    internal fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(32 * 1024)
            var r: Int
            while (fis.read(buf).also { r = it } > 0) md.update(buf, 0, r)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun saveApkToDownloads(app: Context, src: File, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val res = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/QonectaUnit")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = app.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore insert returned null")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { it.copyTo(out) }
                } ?: error("openOutputStream null")
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "${Environment.DIRECTORY_DOWNLOADS}/QonectaUnit/$fileName"
            }
            if (res.isSuccess) return res.getOrThrow()
        }
        val dir = File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, "QonectaUnit").apply { mkdirs() }
        val dst = File(dir, fileName)
        src.copyTo(dst, overwrite = true)
        return dst.absolutePath
    }

    private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val rowOffset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()

    private fun updateOtaMessage(msg: String) {
        _status.value = _status.value.copy(otaMessage = msg)
    }

    private fun refreshStatus() {
        val s = activeSession?.takeIf { !it.channel.isClosed }
        val pairedCount = registry?.pairedDevices()?.size ?: 0
        val phase = when {
            s != null -> Phase.CONNECTED
            pairingActive.get() -> Phase.PAIRING
            running.get() -> Phase.LISTENING
            else -> Phase.DISABLED
        }
        _status.value = _status.value.copy(
            phase = phase,
            transport = s?.transport.orEmpty(),
            deviceName = s?.deviceName.orEmpty(),
            pairedCount = pairedCount,
            dataRequestsServed = dataReqCounter.get(),
            lastError = lastErrorText,
            localIps = if (running.get()) collectLocalIpv4Addresses() else emptyList(),
            tcpListening = tcpReady,
            btListening = btReady,
        )
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }
}
