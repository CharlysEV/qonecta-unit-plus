package com.headqlink.unit.extended

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Sonda mínima y estrictamente de SOLO LECTURA para el Leapmotor C10 mediante
 * `com.leapmotor.autosdk.server.IAutoSdkService` + push `ICallback`.
 *
 * Garantías estrictas de seguridad LeapOS (ver diagnóstico forense):
 * - NUNCA se arranca desde `App.onCreate()`: solo vive mientras una pantalla visible llama a
 *   [acquire] y se desregistra + desvincula (`unbindService`) al instante cuando el contador vuelve a 0
 *   en [release] (`onStop`).
 * - SOLO usa una lista blanca pequeña de transacciones de lectura ya conocidas y probadas en el C10
 *   (batería, autonomía, estado de carga, velocidad calibrada, marcha, temperaturas e identidad del coche).
 * - Sin acceso a servicios de control del coche, barridos ciegos 1..64 ni escritura de clima o modos.
 * - Si el servicio no existe o una señal no llega, devuelve `NaN` (honesto: nunca inventa presiones ni km).
 */
object SafeLeapBatteryProbe {

    const val AUTOSDK_PACKAGE = "com.leapmotor.autosdk.server"
    const val AUTOSDK_ACTION = "com.leapmotor.autosdk.server.action.AUTOSDK_SERVICE"
    const val AUTOSDK_DESCRIPTOR = "com.leapmotor.autosdk.server.IAutoSdkService"
    const val AUTOSDK_CALLBACK_DESCRIPTOR = "com.leapmotor.autosdk.server.ICallback"

    private const val TX_REGISTER_CALLBACK = 1
    private const val TX_UNREGISTER_CALLBACK = 2
    private const val CB_SYSTEM_EVENT = 1
    private const val CB_NMEA_GPS = 23
    private const val SAFETY_POLL_INTERVAL_MS = 5_000L
    private const val TX_EXTERIOR_TEMP = 43
    private const val FAST_SPEED_POLL_INTERVAL_MS = 250L

    enum class ValueType { INT, FLOAT, STRING, BOOL }

    data class ProbeSpec(
        val txCode: Int,
        val cbCode: Int?,
        val key: String,
        val type: ValueType,
        val readOnce: Boolean = false,
    )

    data class ProbeFailure(
        val txCode: Int,
        val key: String,
        val reason: String,
    )

    data class NmeaFix(
        val lat: Double,
        val lon: Double,
        val altitudeM: Double = Double.NaN,
        val bearingDeg: Double = Double.NaN,
        val timestampMs: Long = System.currentTimeMillis(),
    )

    /**
     * Lista blanca estricta de sondas de SOLO LECTURA probadas en el C10 (28 códigos: 6 estáticos al
     * conectar + 22 de telemetría en vivo + push NMEA `cb 23`). Cero escrituras y cero códigos desconocidos.
     */
    val STATIC_PROBES: List<ProbeSpec> = listOf(
        ProbeSpec(txCode = 17, cbCode = null, key = "manufacturer", type = ValueType.STRING, readOnce = true),
        ProbeSpec(txCode = 18, cbCode = null, key = "model", type = ValueType.STRING, readOnce = true),
        ProbeSpec(txCode = 20, cbCode = null, key = "salesRegion", type = ValueType.INT, readOnce = true),
        ProbeSpec(txCode = 21, cbCode = null, key = "powertrainType", type = ValueType.INT, readOnce = true),
        ProbeSpec(txCode = 22, cbCode = null, key = "steeringWheelSide", type = ValueType.INT, readOnce = true),
        ProbeSpec(txCode = 23, cbCode = null, key = "nominalBatteryKwh", type = ValueType.FLOAT, readOnce = true),
    )

    val LIVE_PROBES: List<ProbeSpec> = listOf(
        ProbeSpec(txCode = 24, cbCode = 2, key = "driveMode", type = ValueType.INT),
        ProbeSpec(txCode = 25, cbCode = 3, key = "accelMode", type = ValueType.INT),
        ProbeSpec(txCode = 26, cbCode = 4, key = "regenMode", type = ValueType.INT),
        ProbeSpec(txCode = 27, cbCode = 5, key = "steeringMode", type = ValueType.INT),
        ProbeSpec(txCode = 28, cbCode = 6, key = "evRangeKm", type = ValueType.FLOAT),
        ProbeSpec(txCode = 29, cbCode = 7, key = "fuelRangeKm", type = ValueType.FLOAT),
        ProbeSpec(txCode = 30, cbCode = 8, key = "distanceUnit", type = ValueType.INT),
        ProbeSpec(txCode = 31, cbCode = 9, key = "socPct", type = ValueType.FLOAT),
        ProbeSpec(txCode = 32, cbCode = 10, key = "fuelPct", type = ValueType.FLOAT),
        ProbeSpec(txCode = 33, cbCode = 11, key = "dashboardSpeedKmh", type = ValueType.FLOAT),
        ProbeSpec(txCode = 34, cbCode = 12, key = "speedUnit", type = ValueType.INT),
        ProbeSpec(txCode = 35, cbCode = 13, key = "realSpeedKmh", type = ValueType.FLOAT),
        ProbeSpec(txCode = 36, cbCode = 14, key = "gear", type = ValueType.INT),
        ProbeSpec(txCode = 37, cbCode = 15, key = "useMiles", type = ValueType.BOOL),
        ProbeSpec(txCode = 38, cbCode = 16, key = "chargingStatus", type = ValueType.INT),
        ProbeSpec(txCode = 39, cbCode = 17, key = "acOn", type = ValueType.BOOL),
        ProbeSpec(txCode = 40, cbCode = 18, key = "tempLeftC", type = ValueType.FLOAT),
        ProbeSpec(txCode = 41, cbCode = 19, key = "tempRightC", type = ValueType.FLOAT),
        ProbeSpec(txCode = 42, cbCode = 20, key = "tempRearC", type = ValueType.FLOAT),
        ProbeSpec(txCode = 43, cbCode = 21, key = "tempExteriorC", type = ValueType.FLOAT),
        ProbeSpec(txCode = 44, cbCode = 22, key = "steeringAngleDeg", type = ValueType.FLOAT),
        ProbeSpec(txCode = 45, cbCode = 24, key = "screenOn", type = ValueType.BOOL),
    )

    private val CALLBACK_TO_SPEC: Map<Int, ProbeSpec> =
        LIVE_PROBES.mapNotNull { spec -> spec.cbCode?.let { it to spec } }.toMap()

    private val FAST_SPEED_PROBES: List<ProbeSpec> =
        LIVE_PROBES.filter { it.txCode == 33 || it.txCode == 35 || it.txCode == 36 }

    enum class LinkState {
        IDLE,
        CONNECTING,
        CONNECTED,
        UNAVAILABLE,
    }

    data class VehicleSnapshot(
        val linkState: LinkState = LinkState.IDLE,
        val isDemo: Boolean = false,
        val manufacturer: String = "",
        val model: String = "",
        val salesRegion: Int = 0,
        val powertrainType: Int = 0,
        val steeringWheelSide: Int = 0,
        val nominalBatteryKwh: Double = Double.NaN,
        val socPct: Double = Double.NaN,
        val evRangeKm: Double = Double.NaN,
        val chargingStatus: Int = -1,
        val fuelPct: Double = Double.NaN,
        val fuelRangeKm: Double = Double.NaN,
        val speedKmh: Double = Double.NaN,
        val gear: Int = -1,
        val driveMode: Int = -1,
        val accelMode: Int = -1,
        val regenMode: Int = -1,
        val steeringMode: Int = -1,
        val steeringAngleDeg: Double = Double.NaN,
        val distanceUnit: Int = 0,
        val speedUnit: Int = 0,
        val useMiles: Boolean? = null,
        val acOn: Boolean? = null,
        val tempLeftC: Double = Double.NaN,
        val tempRightC: Double = Double.NaN,
        val tempRearC: Double = Double.NaN,
        val tempExteriorC: Double = Double.NaN,
        /** How old the car's outside reading is (it reports it only now and then), -1 if none. */
        val tempExteriorAgeMs: Long = -1L,
        val screenOn: Boolean? = null,
        val nmeaFix: NmeaFix? = null,
        val deviceSensors: SafeDeviceSensorsProbe.DeviceSensorSnapshot = SafeDeviceSensorsProbe.DeviceSensorSnapshot(),
        val vhal: SafeVhalReadOnlyProbe.VhalSnapshot = SafeVhalReadOnlyProbe.VhalSnapshot(),
        val lastCb1Event: Int = -1,
        val lastUpdateMs: Long = 0L,
        val lastPollDurationMs: Long = 0L,
        val activeLiveProbes: Int = 0,
        val totalLiveProbes: Int = LIVE_PROBES.size,
        val failedLiveProbes: List<ProbeFailure> = emptyList(),
        val failedStaticProbes: List<ProbeFailure> = emptyList(),
        val respondedLiveKeys: List<String> = emptyList(),
        val session: TripSessionTracker.SessionMetrics = TripSessionTracker.SessionMetrics(),
    ) {
        val hasBatteryData: Boolean
            get() = !socPct.isNaN() && socPct in 0.0..100.0

        val hasAnyCarData: Boolean
            get() = hasBatteryData || !evRangeKm.isNaN() || !speedKmh.isNaN() || gear >= 0

        val hasNmeaFix: Boolean
            get() = nmeaFix != null

        val prefersMiles: Boolean
            get() = useMiles == true || speedUnit == 1 || distanceUnit == 1

        val effectiveExteriorTempC: Double
            get() = when {
                !tempExteriorC.isNaN() -> tempExteriorC
                !vhal.outsideTempC.isNaN() -> vhal.outsideTempC
                !deviceSensors.ambientTempC.isNaN() -> deviceSensors.ambientTempC
                else -> com.headqlink.unit.extended.plus.PlusWeatherBus.latestTempC
            }

        val effectiveAltitudeM: Double
            get() = when {
                nmeaFix != null && !nmeaFix.altitudeM.isNaN() -> nmeaFix.altitudeM
                !deviceSensors.barometricAltitudeM.isNaN() -> deviceSensors.barometricAltitudeM
                else -> Double.NaN
            }

        val environmentalAlert: SafeDeviceSensorsProbe.EnvironmentalAlert
            get() = SafeDeviceSensorsProbe.detectEnvironmentalAlert(
                extTempC = effectiveExteriorTempC,
                cabinTempC = if (!tempLeftC.isNaN()) tempLeftC else tempRightC,
                humidityPct = deviceSensors.relativeHumidityPct,
            )

        val isReev: Boolean
            get() = powertrainType == 2 ||
                (!fuelPct.isNaN() && fuelPct > 0.0) ||
                (!fuelRangeKm.isNaN() && fuelRangeKm > 0.0)

        val usableBatteryKwh: Double
            get() = computeUsableKwh(socPct, nominalBatteryKwh)

        val displayModel: String
            get() {
                val mfr = manufacturer.trim()
                val mdl = model.trim()
                return when {
                    mfr.isNotEmpty() && mdl.isNotEmpty() ->
                        if (mdl.startsWith(mfr, ignoreCase = true)) mdl else "$mfr $mdl"
                    mdl.isNotEmpty() -> mdl
                    mfr.isNotEmpty() -> mfr
                    else -> "Leapmotor C10"
                }
            }

        val gearCode: String
            get() {
                if (!speedKmh.isNaN() && speedKmh >= 1.5 && gear != 1) return "D"
                return when (gear) {
                    0 -> "P"
                    1 -> "R"
                    2 -> "N"
                    3, 4 -> "D"
                    else -> PanelFormat.NONE
                }
            }

        val isMoving: Boolean
            get() = !speedKmh.isNaN() && speedKmh >= 1.0
    }

    private val refCount = AtomicInteger(0)
    private val _snapshot = MutableStateFlow(VehicleSnapshot())
    val snapshot: StateFlow<VehicleSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var boundService: Boolean = false

    @Volatile
    private var autoSdkBinder: IBinder? = null

    @Volatile
    private var workerThread: HandlerThread? = null

    @Volatile
    private var workerHandler: Handler? = null

    private val rawValues = ConcurrentHashMap<Int, Any>()
    private val respondedLiveCodes = ConcurrentHashMap.newKeySet<Int>()
    private val liveFailureReasons = ConcurrentHashMap<Int, String>()
    private val staticFailureReasons = ConcurrentHashMap<Int, String>()
    private val tracker = TripSessionTracker()

    @Volatile
    private var loggedProbeAuditOnce: Boolean = false

    @Volatile
    private var lastPollDurationMs: Long = 0L

    @Volatile
    private var lastDataWallMs: Long = 0L

    @Volatile
    private var lastNmeaFix: NmeaFix? = null

    @Volatile
    private var lastCb1EventCode: Int = -1

    private val outsideTemp = CarOutsideTemp()

    @Volatile
    private var outsideTempSavedMs: Long = 0L

    @Volatile
    private var outsideTempLoggedC: Double = Double.NaN

    @Volatile
    private var fastSpeedPollScheduled: Boolean = false

    private val autoSdkCallback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(AUTOSDK_CALLBACK_DESCRIPTOR)
                return true
            }
            if (code == CB_SYSTEM_EVENT) {
                return try {
                    data.enforceInterface(AUTOSDK_CALLBACK_DESCRIPTOR)
                    lastCb1EventCode = data.readInt()
                    reply?.writeNoException()
                    true
                } catch (_: Throwable) {
                    false
                }
            }
            if (code == CB_NMEA_GPS) {
                return try {
                    data.enforceInterface(AUTOSDK_CALLBACK_DESCRIPTOR)
                    val sentence = data.readString().orEmpty()
                    val fix = parseNmeaSentence(sentence)
                    if (fix != null) {
                        val prev = lastNmeaFix
                        lastNmeaFix = if (prev != null && fix.timestampMs - prev.timestampMs in 0..5_000L) {
                            fix.copy(
                                altitudeM = if (!fix.altitudeM.isNaN()) fix.altitudeM else prev.altitudeM,
                                bearingDeg = if (!fix.bearingDeg.isNaN()) fix.bearingDeg else prev.bearingDeg,
                            )
                        } else {
                            fix
                        }
                        lastDataWallMs = System.currentTimeMillis()
                        publishSnapshot(LinkState.CONNECTED, speedSampleFresh = false)
                    }
                    reply?.writeNoException()
                    true
                } catch (_: Throwable) {
                    false
                }
            }
            val spec = CALLBACK_TO_SPEC[code]
                ?: return super.onTransact(code, data, reply, flags)
            return try {
                data.enforceInterface(AUTOSDK_CALLBACK_DESCRIPTOR)
                val value: Any? = when (spec.type) {
                    ValueType.INT -> data.readInt()
                    ValueType.BOOL -> data.readInt() != 0
                    ValueType.FLOAT -> decodeSmartFloatBits(data.readInt())
                    ValueType.STRING -> data.readString().orEmpty()
                }
                if (value != null) {
                    rawValues[spec.txCode] = value
                    respondedLiveCodes.add(spec.txCode)
                    lastDataWallMs = System.currentTimeMillis()
                    if (spec.txCode == TX_EXTERIOR_TEMP) {
                        val pushed = (value as? Number)?.toDouble() ?: Double.NaN
                        noteCarOutsideTemp(normalizeExteriorTemp(pushed, allZeroStub = false), lastDataWallMs, pushedByCar = true)
                    }
                    val isSpeedCb = spec.txCode == 33 || spec.txCode == 35
                    publishSnapshot(LinkState.CONNECTED, speedSampleFresh = isSpeedCb)
                    if (isSpeedCb || spec.txCode == 36) {
                        workerHandler?.post { scheduleFastSpeedPollIfDriving() }
                    }
                }
                reply?.writeNoException()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (refCount.get() <= 0) {
                // Desvinculado mientras llegaba onServiceConnected: soltar enseguida.
                appContext?.let { ctx -> runCatching { ctx.unbindService(this) } }
                return
            }
            autoSdkBinder = service
            AppLog.i("[QU-Probe] Connected read-only to AutoSdkService: $name")
            if (service != null) {
                workerHandler?.post {
                    if (refCount.get() <= 0) return@post
                    registerCallback(service, register = true)
                    readStaticProbes(service)
                    pollLiveProbesOnce(service)
                    scheduleNextPoll()
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            autoSdkBinder = null
            AppLog.i("[QU-Probe] Disconnected from AutoSdkService: $name")
            if (refCount.get() > 0) {
                publishSnapshot(LinkState.CONNECTING)
            }
        }
    }

    private val safetyPollRunnable = Runnable {
        if (refCount.get() <= 0) return@Runnable
        val binder = autoSdkBinder
        if (binder != null && binder.isBinderAlive) {
            pollLiveProbesOnce(binder)
            scheduleNextPoll()
        }
    }

    private val fastSpeedPollRunnable = Runnable {
        fastSpeedPollScheduled = false
        if (refCount.get() <= 0) return@Runnable
        val binder = autoSdkBinder
        if (binder != null && binder.isBinderAlive && isDrivingConditionActive()) {
            pollFastSpeedOnce(binder)
            scheduleFastSpeedPollIfDriving(forceReschedule = true)
        }
    }

    /** Adquiere una sesión activa de telemetría solo mientras la vista del coche/rail está visible. */
    fun acquire(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val count = refCount.incrementAndGet()
        if (count == 1) {
            runCatching { outsideTemp.restore(ctx) }
            startInternal(ctx)
        }
    }

    /** Libera la sesión; al llegar a 0, desregistra callback, desvincula el servicio y detiene el hilo. */
    fun release() {
        val remaining = refCount.decrementAndGet()
        if (remaining <= 0) {
            refCount.set(0)
            stopInternal()
        }
    }

    private fun startInternal(ctx: Context) {
        tracker.ensureLoaded(ctx)
        SafeDeviceSensorsProbe.acquire(ctx)
        val thread = HandlerThread("qu-safe-battery-probe").apply { start() }
        workerThread = thread
        val handler = Handler(thread.looper)
        workerHandler = handler
        publishSnapshot(LinkState.CONNECTING)
        handler.post {
            if (refCount.get() <= 0) return@post
            try {
                val intent = Intent(AUTOSDK_ACTION).setPackage(AUTOSDK_PACKAGE)
                val ok = ctx.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                boundService = ok
                if (!ok) {
                    AppLog.i("[QU-Probe] AutoSdkService not available on this unit (bindService=false)")
                    publishSnapshot(LinkState.UNAVAILABLE)
                }
            } catch (t: Throwable) {
                boundService = false
                AppLog.i("[QU-Probe] AutoSdkService unavailable: ${t.message}")
                publishSnapshot(LinkState.UNAVAILABLE)
            }
        }
    }

    private fun stopInternal() {
        loggedProbeAuditOnce = false
        fastSpeedPollScheduled = false
        SafeDeviceSensorsProbe.release()
        workerHandler?.removeCallbacksAndMessages(null)
        val binder = autoSdkBinder
        autoSdkBinder = null
        val ctx = appContext
        val wasBound = boundService
        boundService = false
        val handler = workerHandler
        val thread = workerThread
        workerHandler = null
        workerThread = null
        if (handler != null) {
            handler.post {
                if (binder != null) {
                    registerCallback(binder, register = false)
                }
                if (wasBound && ctx != null) {
                    runCatching { ctx.unbindService(serviceConnection) }
                }
                thread?.quitSafely()
            }
        } else {
            if (wasBound && ctx != null) {
                runCatching { ctx.unbindService(serviceConnection) }
            }
            thread?.quitSafely()
        }
        AppLog.i("[QU-Probe] Stopped and unbound AutoSdkService cleanly")
    }

    private fun scheduleNextPoll() {
        val h = workerHandler ?: return
        h.removeCallbacks(safetyPollRunnable)
        if (refCount.get() > 0) {
            h.postDelayed(safetyPollRunnable, SAFETY_POLL_INTERVAL_MS)
        }
    }

    private fun isDrivingConditionActive(): Boolean {
        val gear = (rawValues[36] as? Number)?.toInt() ?: -1
        if (gear != 0 && gear != -1) return true
        val dash = (rawValues[33] as? Number)?.toDouble() ?: Double.NaN
        val real = (rawValues[35] as? Number)?.toDouble() ?: Double.NaN
        val speed = calibrateSpeedKmh(dash, real)
        return !speed.isNaN() && speed >= 0.5
    }

    private fun scheduleFastSpeedPollIfDriving(forceReschedule: Boolean = false) {
        val h = workerHandler ?: return
        val binder = autoSdkBinder
        if (refCount.get() <= 0 || binder == null || !binder.isBinderAlive || !isDrivingConditionActive()) {
            h.removeCallbacks(fastSpeedPollRunnable)
            fastSpeedPollScheduled = false
            return
        }
        if (forceReschedule || !fastSpeedPollScheduled) {
            h.removeCallbacks(fastSpeedPollRunnable)
            fastSpeedPollScheduled = h.postDelayed(fastSpeedPollRunnable, FAST_SPEED_POLL_INTERVAL_MS)
        }
    }

    private fun pollFastSpeedOnce(binder: IBinder) {
        var anyRead = false
        for (spec in FAST_SPEED_PROBES) {
            val (v, _) = transactValueDetailed(binder, spec)
            if (v != null) {
                rawValues[spec.txCode] = v
                respondedLiveCodes.add(spec.txCode)
                liveFailureReasons.remove(spec.txCode)
                anyRead = true
            }
        }
        if (anyRead) {
            lastDataWallMs = System.currentTimeMillis()
            publishSnapshot(LinkState.CONNECTED, speedSampleFresh = true)
        }
    }

    private fun registerCallback(binder: IBinder, register: Boolean) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(AUTOSDK_DESCRIPTOR)
            data.writeStrongBinder(autoSdkCallback)
            val tx = if (register) TX_REGISTER_CALLBACK else TX_UNREGISTER_CALLBACK
            if (binder.transact(tx, data, reply, 0)) {
                reply.readException()
            }
        } catch (t: Throwable) {
            AppLog.d("[QU-Probe] Callback register=$register skipped: ${t.message}")
        } finally {
            runCatching { reply.recycle() }
            runCatching { data.recycle() }
        }
    }

    private fun readStaticProbes(binder: IBinder) {
        for (spec in STATIC_PROBES) {
            val (v, err) = transactValueDetailed(binder, spec)
            if (v != null) {
                rawValues[spec.txCode] = v
                staticFailureReasons.remove(spec.txCode)
            } else {
                staticFailureReasons[spec.txCode] = err ?: "null"
            }
        }
    }

    private fun pollLiveProbesOnce(binder: IBinder) {
        val t0 = SystemClock.elapsedRealtime()
        var anyRead = false
        for (spec in LIVE_PROBES) {
            val (v, err) = transactValueDetailed(binder, spec)
            if (v != null) {
                rawValues[spec.txCode] = v
                respondedLiveCodes.add(spec.txCode)
                liveFailureReasons.remove(spec.txCode)
                anyRead = true
            } else if (!respondedLiveCodes.contains(spec.txCode)) {
                liveFailureReasons[spec.txCode] = err ?: "null"
            }
        }
        lastPollDurationMs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
        if (!loggedProbeAuditOnce) {
            loggedProbeAuditOnce = true
            val missingLive = LIVE_PROBES.mapNotNull { spec ->
                liveFailureReasons[spec.txCode]?.let { "tx=${spec.txCode}(${spec.key})[$it]" }
            }
            val missingStatic = STATIC_PROBES.mapNotNull { spec ->
                staticFailureReasons[spec.txCode]?.let { "tx=${spec.txCode}(${spec.key})[$it]" }
            }
            AppLog.i(
                "[QU-Probe] Audit: live=${respondedLiveCodes.size}/${LIVE_PROBES.size} " +
                    "missingLive=${if (missingLive.isEmpty()) "none" else missingLive.joinToString(", ")} " +
                    "missingStatic=${if (missingStatic.isEmpty()) "none" else missingStatic.joinToString(", ")}",
            )
        }
        if (anyRead) {
            lastDataWallMs = System.currentTimeMillis()
        }
        publishSnapshot(LinkState.CONNECTED, speedSampleFresh = true)
        scheduleFastSpeedPollIfDriving()
    }

    private fun transactValueDetailed(binder: IBinder, spec: ProbeSpec): Pair<Any?, String?> {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(AUTOSDK_DESCRIPTOR)
            if (!binder.transact(spec.txCode, data, reply, 0)) {
                return null to "transact=false (código no implementado)"
            }
            reply.readException()
            val value: Any? = when (spec.type) {
                ValueType.INT -> reply.readInt()
                ValueType.BOOL -> reply.readInt() != 0
                ValueType.FLOAT -> decodeSmartFloatBits(reply.readInt())
                ValueType.STRING -> reply.readString().orEmpty()
            }
            value to if (value == null) "decoded=null" else null
        } catch (t: Throwable) {
            val detail = t.message?.trim()?.take(80)?.takeIf { it.isNotEmpty() } ?: "sin detalle"
            null to "${t.javaClass.simpleName}: $detail"
        } finally {
            runCatching { reply.recycle() }
            runCatching { data.recycle() }
        }
    }

    /** Degrees of the steering wheel and gear, read right now (for a game, with the car in P). Null: the car is not there. */
    fun wheelNow(context: Context): Pair<Double, Int>? {
        if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) {
            // Without a car: `settings put global qu_wheel_test <degrees>` in the emulator.
            android.provider.Settings.Global.getString(context.contentResolver, "qu_wheel_test")?.toDoubleOrNull()?.let { return it to 0 }
        }
        val binder = autoSdkBinder?.takeIf { it.isBinderAlive } ?: return null
        fun read(tx: Int) = LIVE_PROBES.firstOrNull { it.txCode == tx }?.let { transactValueDetailed(binder, it).first as? Number }
        val angle = read(44)?.toDouble()?.takeIf { it in -720.0..720.0 } ?: Double.NaN
        return angle to (read(36)?.toInt() ?: -1)
    }

    private fun noteCarOutsideTemp(readingC: Double, wallMs: Long, pushedByCar: Boolean) {
        val forecast = com.headqlink.unit.extended.plus.PlusWeatherBus.latestTempC
        if (!outsideTemp.offer(readingC, wallMs, forecast, pushedByCar)) return
        val changed = readingC != outsideTempLoggedC
        if (changed) {
            outsideTempLoggedC = readingC
            AppLog.i(
                "[QU-Probe] Car outside temperature $readingC °C " +
                    "(${if (pushedByCar) "pushed" else "poll"}, forecast $forecast °C)",
            )
        }
        val ctx = appContext ?: return
        if (changed || wallMs - outsideTempSavedMs >= CarOutsideTemp.SAVE_EVERY_MS) {
            outsideTempSavedMs = wallMs
            runCatching { outsideTemp.save(ctx) }
        }
    }

    private fun publishSnapshot(state: LinkState, speedSampleFresh: Boolean = true) {
        fun floatOf(tx: Int): Double = (rawValues[tx] as? Number)?.toDouble() ?: Double.NaN
        fun intOf(tx: Int, fallback: Int): Int = (rawValues[tx] as? Number)?.toInt() ?: fallback
        fun boolOf(tx: Int): Boolean? = rawValues[tx] as? Boolean
        fun strOf(tx: Int): String = (rawValues[tx] as? String)?.trim().orEmpty()

        val rawSoc = floatOf(31)
        val soc = if (!rawSoc.isNaN() && rawSoc in 0.0..100.0) rawSoc else Double.NaN

        val rawEvRange = floatOf(28)
        val evRange = if (!rawEvRange.isNaN() && rawEvRange in 0.0..1500.0) rawEvRange else Double.NaN

        val rawNominalKwh = floatOf(23)
        val nominalKwh = if (!rawNominalKwh.isNaN() && rawNominalKwh in 15.0..160.0) rawNominalKwh else Double.NaN

        val rawFuelPct = floatOf(32)
        val fuelPct = if (!rawFuelPct.isNaN() && rawFuelPct in 0.0..100.0 && rawFuelPct > 0.0) rawFuelPct else Double.NaN

        val rawFuelRange = floatOf(29)
        val fuelRange = if (!rawFuelRange.isNaN() && rawFuelRange in 1.0..2000.0) rawFuelRange else Double.NaN

        val dashSpeed = floatOf(33)
        val realSpeed = floatOf(35)
        val speed = calibrateSpeedKmh(dashSpeed, realSpeed)

        val rawTLeft = floatOf(40)
        val rawTRight = floatOf(41)
        val rawTRear = floatOf(42)
        val rawTOut = floatOf(43)
        val allTempsZero = (rawTLeft.isNaN() || rawTLeft == 0.0) &&
            (rawTRight.isNaN() || rawTRight == 0.0) &&
            (rawTOut.isNaN() || rawTOut == 0.0)

        val tLeft = normalizeCabinTemp(rawTLeft)
        val tRight = normalizeCabinTemp(rawTRight)
        val tRear = normalizeCabinTemp(rawTRear)
        // The car only reports its outside temperature now and then: keep its last real reading
        // instead of letting the 0.0 of the next poll hand the panel over to the internet forecast.
        val nowWall = System.currentTimeMillis()
        noteCarOutsideTemp(normalizeExteriorTemp(rawTOut, allTempsZero), nowWall, pushedByCar = false)
        val tOut = outsideTemp.current(nowWall)

        val rawSteer = floatOf(44)
        val steerDeg = if (!rawSteer.isNaN() && rawSteer in -720.0..720.0) rawSteer else Double.NaN
        val gearVal = intOf(36, -1)
        val driveModeVal = normalizeDriveMode(intOf(24, -1))
        val accelModeVal = normalizeDriveMode(intOf(25, -1))
        val regenModeVal = normalizeRegenMode(intOf(26, -1))
        val steeringModeVal = normalizeSteeringMode(intOf(27, -1))
        val rawAcOn = boolOf(39)
        // En el C10 europeo, AutoSDK devuelve tx 39=false junto con tx 40/41/43=0.0 cuando el bus
        // de clima no está expuesto: nunca mentir diciendo "AC OFF" si las sondas de clima están a cero.
        val acOnVal = if (rawAcOn == false && allTempsZero) null else rawAcOn
        val screenOnVal = boolOf(45)
        val hwSnap = SafeDeviceSensorsProbe.snapshot()
        val vhalSnap = SafeVhalReadOnlyProbe.snapshot()
        val nmea = lastNmeaFix

        val cloud = com.headqlink.unit.bridgehost.CompanionBridgeHost.cloudEnrich.value?.takeIf { it.isFresh() }
        val effExt = when {
            !tOut.isNaN() -> tOut
            !vhalSnap.outsideTempC.isNaN() -> vhalSnap.outsideTempC
            !hwSnap.ambientTempC.isNaN() -> hwSnap.ambientTempC
            else -> com.headqlink.unit.extended.plus.PlusWeatherBus.latestTempC
        }
        val effCabin = when {
            !tLeft.isNaN() -> tLeft
            !tRight.isNaN() -> tRight
            cloud != null && !cloud.interiorTempC.isNaN() -> cloud.interiorTempC
            else -> Double.NaN
        }
        val effAlt = when {
            nmea != null && !nmea.altitudeM.isNaN() -> nmea.altitudeM
            !hwSnap.barometricAltitudeM.isNaN() -> hwSnap.barometricAltitudeM
            else -> Double.NaN
        }

        val sessionMetrics = tracker.onSample(
            context = appContext,
            elapsedMs = SystemClock.elapsedRealtime(),
            wallMs = System.currentTimeMillis(),
            speedKmh = speed,
            socPct = soc,
            gear = gearVal,
            cabinTempC = effCabin,
            extTempC = effExt,
            acOn = acOnVal,
            altitudeM = effAlt,
            gpsLat = nmea?.lat ?: Double.NaN,
            gpsLon = nmea?.lon ?: Double.NaN,
            speedSampleFresh = speedSampleFresh,
        )

        _snapshot.value = VehicleSnapshot(
            linkState = state,
            isDemo = false,
            manufacturer = strOf(17),
            model = strOf(18),
            salesRegion = intOf(20, 0),
            powertrainType = intOf(21, 0),
            steeringWheelSide = intOf(22, 0),
            nominalBatteryKwh = nominalKwh,
            socPct = soc,
            evRangeKm = evRange,
            chargingStatus = intOf(38, -1),
            fuelPct = fuelPct,
            fuelRangeKm = fuelRange,
            speedKmh = speed,
            gear = gearVal,
            driveMode = driveModeVal,
            accelMode = accelModeVal,
            regenMode = regenModeVal,
            steeringMode = steeringModeVal,
            steeringAngleDeg = steerDeg,
            distanceUnit = intOf(30, 0),
            speedUnit = intOf(34, 0),
            useMiles = boolOf(37),
            acOn = acOnVal,
            tempLeftC = tLeft,
            tempRightC = tRight,
            tempRearC = tRear,
            tempExteriorC = tOut,
            tempExteriorAgeMs = outsideTemp.ageMs(nowWall),
            screenOn = screenOnVal,
            nmeaFix = nmea,
            deviceSensors = hwSnap,
            vhal = vhalSnap,
            lastCb1Event = lastCb1EventCode,
            lastUpdateMs = lastDataWallMs,
            lastPollDurationMs = lastPollDurationMs,
            activeLiveProbes = respondedLiveCodes.size,
            totalLiveProbes = LIVE_PROBES.size,
            failedLiveProbes = LIVE_PROBES.mapNotNull { spec ->
                liveFailureReasons[spec.txCode]?.let { ProbeFailure(spec.txCode, spec.key, it) }
            },
            failedStaticProbes = STATIC_PROBES.mapNotNull { spec ->
                staticFailureReasons[spec.txCode]?.let { ProbeFailure(spec.txCode, spec.key, it) }
            },
            respondedLiveKeys = LIVE_PROBES.filter { respondedLiveCodes.contains(it.txCode) }.map { it.key },
            session = sessionMetrics,
        )
    }

    // ------------------------------------------------------------------ Helpers puros (testeables en JVM)

    /**
     * Decodifica valores float de `IAutoSdkService`: el servicio a veces escribe enteros pequeños con
     * `writeInt` en lugar de `writeFloat` (en IEEE-754 esos bits serían subnormales ~1e-40).
     */
    fun decodeSmartFloatBits(rawBits: Int): Float {
        if (rawBits == 0) return 0f
        if (rawBits in -200_000..200_000) return rawBits.toFloat()
        val f = java.lang.Float.intBitsToFloat(rawBits)
        return if (f.isNaN() || f.isInfinite() || abs(f) < 1e-6f) 0f else f
    }

    /**
     * Calibra la velocidad del Leapmotor C10 (`tx 33` aplica +3,333% = 31/30 sobre el velocímetro del cuadro:
     * 124,0 → 120,0 km/h exactos). Devuelve `NaN` si ninguna sonda de velocidad ha respondido.
     */
    fun calibrateSpeedKmh(dashSpeed: Double, realSpeed: Double): Double {
        val raw = when {
            !dashSpeed.isNaN() && dashSpeed >= 0.0 -> dashSpeed * (120.0 / 124.0)
            !realSpeed.isNaN() && realSpeed >= 0.0 -> realSpeed * (120.0 / 124.0)
            else -> return Double.NaN
        }
        return if (raw < 0.8) 0.0 else raw
    }

    fun computeUsableKwh(socPct: Double, nominalKwh: Double): Double {
        if (socPct.isNaN() || nominalKwh.isNaN() || socPct !in 0.0..100.0 || nominalKwh <= 0.0) {
            return Double.NaN
        }
        return (socPct / 100.0) * nominalKwh
    }

    fun normalizeCabinTemp(raw: Double): Double {
        if (raw.isNaN()) return Double.NaN
        if (raw in 14.0..34.0) return raw
        if (raw in 140.0..340.0) return raw / 10.0
        if (raw in 54.0..74.0) return raw - 40.0
        return Double.NaN
    }

    fun normalizeExteriorTemp(raw: Double, allZeroStub: Boolean): Double {
        if (raw.isNaN()) return Double.NaN
        if (raw == 0.0 && allZeroStub) return Double.NaN
        if (raw in -45.0..60.0) return raw
        if (raw in -450.0..600.0) return raw / 10.0
        return Double.NaN
    }

    /**
     * En el Leapmotor C10 europeo, `IAutoSdkService` devuelve `0` en `tx 24` (`driveMode`) y `tx 26`
     * (`regenMode`) cuando la señal no está poblada en el bus (p. ej. circulando en Sport real devuelve 0).
     * Por honestidad (igual que con temperaturas = 0.0), `0` se normaliza a `-1` (`—`) para nunca mentir
     * diciendo «Confort» mientras el coche va en «Sport», y se admiten códigos reales 1..4 (1=Confort,
     * 2=Eco, 3=Sport, 4=Personal).
     */
    fun normalizeDriveMode(raw: Int): Int = if (raw in 1..4) raw else -1

    /** Igual que [normalizeDriveMode]: `0` sin poblar → `-1` (`—`), 1=Suave, 2=Estándar, 3=Fuerte. */
    fun normalizeRegenMode(raw: Int): Int = if (raw in 1..3) raw else -1

    /** Igual que [normalizeDriveMode]: `0` sin poblar → `-1` (`—`), 1=Confort, 2=Estándar, 3=Deportivo. */
    fun normalizeSteeringMode(raw: Int): Int = if (raw in 1..3) raw else -1

    /**
     * Parsea sentencias NMEA estándar `$GPGGA` / `$GNGGA` / `$GPRMC` / `$GNRMC` enviadas por
     * `ICallback cb 23` de AutoSDK. Devuelve `null` si no hay fix válido.
     */
    fun parseNmeaSentence(sentence: String, nowMs: Long = System.currentTimeMillis()): NmeaFix? {
        val clean = sentence.trim().substringBefore('*')
        if (!clean.startsWith("$") || clean.length < 20) return null
        val parts = clean.split(',')
        val head = parts[0].uppercase()
        return when {
            head.endsWith("GGA") && parts.size >= 10 -> {
                val quality = parts[6].toIntOrNull() ?: 0
                if (quality <= 0) return null
                val lat = parseNmeaCoord(parts[2], parts[3]) ?: return null
                val lon = parseNmeaCoord(parts[4], parts[5]) ?: return null
                val alt = parts[9].toDoubleOrNull() ?: Double.NaN
                NmeaFix(lat = lat, lon = lon, altitudeM = alt, timestampMs = nowMs)
            }
            head.endsWith("RMC") && parts.size >= 7 -> {
                if (!parts[2].equals("A", ignoreCase = true)) return null
                val lat = parseNmeaCoord(parts[3], parts[4]) ?: return null
                val lon = parseNmeaCoord(parts[5], parts[6]) ?: return null
                val course = parts.getOrNull(8)?.toDoubleOrNull()?.takeIf { it in 0.0..360.0 } ?: Double.NaN
                NmeaFix(lat = lat, lon = lon, altitudeM = Double.NaN, bearingDeg = course, timestampMs = nowMs)
            }
            else -> null
        }
    }

    private fun parseNmeaCoord(raw: String, hemi: String): Double? {
        if (raw.isBlank() || hemi.isBlank()) return null
        val dot = raw.indexOf('.')
        if (dot < 3) return null
        val degLen = dot - 2
        val deg = raw.substring(0, degLen).toDoubleOrNull() ?: return null
        val min = raw.substring(degLen).toDoubleOrNull() ?: return null
        var value = deg + (min / 60.0)
        val h = hemi.trim().uppercase()
        if (h == "S" || h == "W") value = -value
        return if (value in -180.0..180.0) value else null
    }

    /** Elimina viajes guardados sincronizados con Companion y refresca el snapshot activo. */
    fun deleteSavedTrips(context: Context, startTimes: Set<Long>) {
        if (startTimes.isEmpty()) return
        val app = context.applicationContext
        if (tracker.deleteTripsByStartTime(app, startTimes)) {
            val cur = _snapshot.value
            val updatedTrips = tracker.currentSavedTrips(app)
            _snapshot.value = cur.copy(
                session = cur.session.copy(
                    savedTrips = updatedTrips,
                    dailyKm14 = TripSessionTracker.computeDailyKm14(
                        updatedTrips,
                        cur.session.tripDistanceKm,
                        System.currentTimeMillis(),
                    ),
                ),
            )
        }
    }

    /** Foto DEMO explícita solo cuando el usuario activa «DEMO» en Ajustes (nunca por defecto). */
    fun demoSnapshot(
        nowMs: Long = System.currentTimeMillis(),
        profile: ChargeLogEngine.VehicleChargeProfile = ChargeLogEngine.PROFILE_C10_PROMAX,
    ): VehicleSnapshot = VehicleSnapshot(
        linkState = LinkState.CONNECTED,
        isDemo = true,
        manufacturer = "Leapmotor",
        model = "C10",
        salesRegion = 1,
        powertrainType = if (profile.isReev) 2 else 1,
        steeringWheelSide = 1,
        nominalBatteryKwh = profile.nominalKwh,
        socPct = 82.0,
        evRangeKm = if (profile.isReev) 119.0 else (0.82 * profile.wltpRangeKm),
        chargingStatus = 0,
        fuelPct = if (profile.isReev) 76.0 else Double.NaN,
        fuelRangeKm = if (profile.isReev) 680.0 else Double.NaN,
        speedKmh = 92.0,
        gear = 4,
        driveMode = 3,
        accelMode = 2,
        regenMode = 2,
        steeringMode = 2,
        steeringAngleDeg = 4.0,
        distanceUnit = 0,
        speedUnit = 0,
        useMiles = false,
        acOn = true,
        tempLeftC = 22.0,
        tempRightC = 22.0,
        tempRearC = 21.5,
        tempExteriorC = 19.0,
        screenOn = true,
        deviceSensors = SafeDeviceSensorsProbe.demoSnapshot(),
        lastUpdateMs = nowMs - 4_000L,
        lastPollDurationMs = 12L,
        activeLiveProbes = 18,
        totalLiveProbes = LIVE_PROBES.size,
        session = TripSessionTracker.demoMetrics(nowMs),
    )
}
