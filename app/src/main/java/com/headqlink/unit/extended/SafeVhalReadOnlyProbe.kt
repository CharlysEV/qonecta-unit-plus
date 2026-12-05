package com.headqlink.unit.extended

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import com.andrerinas.openheadunit.utils.AppLog
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Sonda estrictamente de **SOLO LECTURA** sobre `android.car.CarPropertyManager` (VHAL Android 11)
 * mediante reflexión segura con lista blanca cerrada de 19 propiedades estándar.
 *
 * Garantías de seguridad LeapOS:
 * - CERO escrituras (`setProperty` / `set*` nunca se invocan).
 * - Solo consulta `getPropertyList()` al conectar para filtrar qué IDs expone el sistema con permiso
 *   de lectura (`access == 1 || access == 3`), e intersecta con [READ_ONLY_WHITELIST].
 * - Si una propiedad concreta lanza `SecurityException`, se marca en `deniedKeys` y no se vuelve a
 *   reintentar en la sesión.
 * - Ciclo de vida acoplado al conteo `acquire()` / `release()` de [SafeLeapBatteryProbe].
 */
object SafeVhalReadOnlyProbe {

    private const val POLL_INTERVAL_MS = 5_000L

    enum class PropType { FLOAT, INT, BOOL }

    data class VhalPropSpec(
        val id: Int,
        val key: String,
        val type: PropType,
    )

    data class VhalSnapshot(
        val available: Boolean = false,
        val exposedCount: Int = 0,
        val readableKeys: List<String> = emptyList(),
        val deniedKeys: List<String> = emptyList(),
        val instantPowerKw: Double = Double.NaN,
        val evBatteryWh: Double = Double.NaN,
        val rangeKm: Double = Double.NaN,
        val chargePortOpen: Boolean? = null,
        val chargePortConnected: Boolean? = null,
        val steeringAngleDeg: Double = Double.NaN,
        val odometerKm: Double = Double.NaN,
        val parkingBrakeOn: Boolean? = null,
        val gearSelection: Int = -1,
        val currentGear: Int = -1,
        val nightMode: Boolean? = null,
        val headlightsState: Int = -1,
        val highBeamState: Int = -1,
        val turnSignalState: Int = -1,
        val outsideTempC: Double = Double.NaN,
        val hvacCurrentTempC: Double = Double.NaN,
        val tyresBar: DoubleArray = DoubleArray(4) { Double.NaN },
        val doorsOpen: BooleanArray = BooleanArray(4),
        val doorsLocked: Boolean? = null,
        val lastUpdateMs: Long = 0L,
    )

    const val PROP_PERF_ODOMETER = 0x11600204
    const val PROP_PERF_STEERING_ANGLE = 0x11600209
    const val PROP_RANGE_REMAINING = 0x11600308
    const val PROP_EV_BATTERY_LEVEL = 0x11600309
    const val PROP_EV_CHARGE_PORT_OPEN = 0x1120030A
    const val PROP_EV_CHARGE_PORT_CONNECTED = 0x1120030B
    const val PROP_EV_BATTERY_INSTANTANEOUS_CHARGE_RATE = 0x1160030C
    const val PROP_GEAR_SELECTION = 0x11400400
    const val PROP_CURRENT_GEAR = 0x11400401
    const val PROP_PARKING_BRAKE_ON = 0x11200402
    const val PROP_NIGHT_MODE = 0x11200407
    const val PROP_TURN_SIGNAL_STATE = 0x11400408
    const val PROP_HVAC_TEMPERATURE_CURRENT = 0x15600502
    const val PROP_ENV_OUTSIDE_TEMPERATURE = 0x11600703
    const val PROP_DOOR_POS = 0x16400B00
    const val PROP_DOOR_LOCK = 0x16200B02
    const val PROP_HEADLIGHTS_STATE = 0x11400E00
    const val PROP_HIGH_BEAM_LIGHTS_STATE = 0x11400E01
    const val PROP_TIRE_PRESSURE = 0x17600309

    val READ_ONLY_WHITELIST: List<VhalPropSpec> = listOf(
        VhalPropSpec(PROP_EV_BATTERY_INSTANTANEOUS_CHARGE_RATE, "EV_BATTERY_INSTANTANEOUS_CHARGE_RATE", PropType.FLOAT),
        VhalPropSpec(PROP_EV_BATTERY_LEVEL, "EV_BATTERY_LEVEL", PropType.FLOAT),
        VhalPropSpec(PROP_RANGE_REMAINING, "RANGE_REMAINING", PropType.FLOAT),
        VhalPropSpec(PROP_EV_CHARGE_PORT_OPEN, "EV_CHARGE_PORT_OPEN", PropType.BOOL),
        VhalPropSpec(PROP_EV_CHARGE_PORT_CONNECTED, "EV_CHARGE_PORT_CONNECTED", PropType.BOOL),
        VhalPropSpec(PROP_PERF_STEERING_ANGLE, "PERF_STEERING_ANGLE", PropType.FLOAT),
        VhalPropSpec(PROP_PERF_ODOMETER, "PERF_ODOMETER", PropType.FLOAT),
        VhalPropSpec(PROP_PARKING_BRAKE_ON, "PARKING_BRAKE_ON", PropType.BOOL),
        VhalPropSpec(PROP_GEAR_SELECTION, "GEAR_SELECTION", PropType.INT),
        VhalPropSpec(PROP_CURRENT_GEAR, "CURRENT_GEAR", PropType.INT),
        VhalPropSpec(PROP_NIGHT_MODE, "NIGHT_MODE", PropType.BOOL),
        VhalPropSpec(PROP_HEADLIGHTS_STATE, "HEADLIGHTS_STATE", PropType.INT),
        VhalPropSpec(PROP_HIGH_BEAM_LIGHTS_STATE, "HIGH_BEAM_LIGHTS_STATE", PropType.INT),
        VhalPropSpec(PROP_TURN_SIGNAL_STATE, "TURN_SIGNAL_STATE", PropType.INT),
        VhalPropSpec(PROP_ENV_OUTSIDE_TEMPERATURE, "ENV_OUTSIDE_TEMPERATURE", PropType.FLOAT),
        VhalPropSpec(PROP_HVAC_TEMPERATURE_CURRENT, "HVAC_TEMPERATURE_CURRENT", PropType.FLOAT),
        VhalPropSpec(PROP_TIRE_PRESSURE, "TIRE_PRESSURE", PropType.FLOAT),
        VhalPropSpec(PROP_DOOR_POS, "DOOR_POS", PropType.INT),
        VhalPropSpec(PROP_DOOR_LOCK, "DOOR_LOCK", PropType.BOOL),
    )

    private val WHITELIST_BY_ID = READ_ONLY_WHITELIST.associateBy { it.id }

    private val refCount = AtomicInteger(0)

    @Volatile
    private var currentSnapshot = VhalSnapshot()

    @Volatile
    private var workerThread: HandlerThread? = null

    @Volatile
    private var workerHandler: Handler? = null

    @Volatile
    private var carObj: Any? = null

    @Volatile
    private var propMgr: Any? = null

    private var activeTargets: List<Pair<VhalPropSpec, IntArray>> = emptyList()
    private val deniedIds = ConcurrentHashMap.newKeySet<Int>()
    private val readableKeysSet = ConcurrentHashMap.newKeySet<String>()
    private val deniedKeysSet = ConcurrentHashMap.newKeySet<String>()
    private val rawValues = ConcurrentHashMap<Int, Any>()
    private val indexedTyres = DoubleArray(4) { Double.NaN }
    private val indexedDoors = BooleanArray(4)

    @Volatile
    private var exposedCount = 0

    @Volatile
    private var loggedSummaryOnce = false

    private val pollRunnable = Runnable {
        if (refCount.get() <= 0) return@Runnable
        pollAllAllowedOnce()
        workerHandler?.postDelayed(this.pollRunnableImpl, POLL_INTERVAL_MS)
    }

    private val pollRunnableImpl: Runnable get() = pollRunnable

    fun snapshot(): VhalSnapshot = currentSnapshot

    fun acquire(context: Context) {
        val ctx = context.applicationContext
        if (refCount.incrementAndGet() == 1) {
            startInternal(ctx)
        }
    }

    fun release() {
        if (refCount.decrementAndGet() <= 0) {
            refCount.set(0)
            stopInternal()
        }
    }

    private fun startInternal(ctx: Context) {
        deniedIds.clear()
        readableKeysSet.clear()
        deniedKeysSet.clear()
        rawValues.clear()
        for (i in 0 until 4) {
            indexedTyres[i] = Double.NaN
            indexedDoors[i] = false
        }
        exposedCount = 0
        loggedSummaryOnce = false
        activeTargets = emptyList()

        val thread = HandlerThread("qu-safe-vhal-probe").apply { start() }
        workerThread = thread
        val handler = Handler(thread.looper)
        workerHandler = handler
        handler.post {
            if (refCount.get() <= 0) return@post
            connectAndDiscover(ctx)
            if (activeTargets.isNotEmpty() && refCount.get() > 0) {
                pollAllAllowedOnce()
                handler.postDelayed(pollRunnable, POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopInternal() {
        workerHandler?.removeCallbacksAndMessages(null)
        val car = carObj
        carObj = null
        propMgr = null
        activeTargets = emptyList()
        val handler = workerHandler
        val thread = workerThread
        workerHandler = null
        workerThread = null
        if (handler != null) {
            handler.post {
                if (car != null) {
                    runCatching { car.javaClass.getMethod("disconnect").invoke(car) }
                }
                thread?.quitSafely()
            }
        } else {
            thread?.quitSafely()
        }
    }

    private fun connectAndDiscover(ctx: Context) {
        try {
            val carCls = Class.forName("android.car.Car")
            val createCar = carCls.getMethod("createCar", Context::class.java)
            val car = createCar.invoke(null, ctx) ?: run {
                currentSnapshot = VhalSnapshot(available = false)
                return
            }
            carObj = car
            val mgr = carCls.getMethod("getCarManager", String::class.java).invoke(car, "property") ?: run {
                currentSnapshot = VhalSnapshot(available = false)
                return
            }
            propMgr = mgr
            val listRaw = mgr.javaClass.getMethod("getPropertyList").invoke(mgr) as? Collection<*> ?: emptyList<Any>()
            exposedCount = listRaw.size

            val targets = ArrayList<Pair<VhalPropSpec, IntArray>>()
            for (cfg in listRaw) {
                if (cfg == null) continue
                val id = runCatching { cfg.javaClass.getMethod("getPropertyId").invoke(cfg) as? Int }.getOrNull() ?: continue
                val spec = WHITELIST_BY_ID[id] ?: continue
                val access = runCatching { cfg.javaClass.getMethod("getAccess").invoke(cfg) as? Int }.getOrNull() ?: -1
                if (access != 1 && access != 3) continue
                val areaIds = runCatching {
                    (cfg.javaClass.getMethod("getAreaIds").invoke(cfg) as? IntArray)?.takeIf { it.isNotEmpty() }
                }.getOrNull() ?: intArrayOf(0)
                targets.add(spec to areaIds)
            }
            activeTargets = targets
            currentSnapshot = VhalSnapshot(available = true, exposedCount = exposedCount)
            AppLog.i("[QU-VHAL] Connected read-only: exposed=$exposedCount whitelistMatches=${targets.size}")
        } catch (t: Throwable) {
            val cause = (t as? InvocationTargetException)?.targetException ?: t
            AppLog.i("[QU-VHAL] Not available on this unit (${cause.javaClass.simpleName})")
            currentSnapshot = VhalSnapshot(available = false)
        }
    }

    private fun pollAllAllowedOnce() {
        val mgr = propMgr ?: return
        val getPropMethod = resolveGetPropertyMethod(mgr.javaClass)
        val getFloatMethod = resolveTypedGetter(mgr.javaClass, "getFloatProperty")
        val getIntMethod = resolveTypedGetter(mgr.javaClass, "getIntProperty")
        val getBoolMethod = resolveTypedGetter(mgr.javaClass, "getBooleanProperty")

        var anyUpdate = false
        for ((spec, areas) in activeTargets) {
            if (spec.id in deniedIds) continue
            for (idx in areas.indices) {
                val areaId = areas[idx]
                val res = readOneProperty(mgr, spec, areaId, getPropMethod, getFloatMethod, getIntMethod, getBoolMethod)
                if (res.denied) {
                    deniedIds.add(spec.id)
                    deniedKeysSet.add(spec.key)
                    break
                }
                val v = res.value ?: continue
                readableKeysSet.add(spec.key)
                anyUpdate = true
                when (spec.id) {
                    PROP_TIRE_PRESSURE -> if (idx in 0..3 && v is Number) {
                        val bar = normalizeTyrePressureBar(v.toDouble())
                        if (!bar.isNaN()) indexedTyres[idx] = bar
                    }
                    PROP_DOOR_POS -> if (idx in 0..3 && v is Number) {
                        indexedDoors[idx] = v.toInt() > 0
                    }
                    else -> if (idx == 0) {
                        rawValues[spec.id] = v
                    }
                }
            }
        }

        if (!loggedSummaryOnce) {
            loggedSummaryOnce = true
            AppLog.i("[QU-VHAL] Audit readable=${readableKeysSet.size} denied=${deniedKeysSet.size}")
        }

        if (anyUpdate || currentSnapshot.available) {
            publishSnapshot()
        }
    }

    private data class ReadResult(val value: Any? = null, val denied: Boolean = false)

    private fun readOneProperty(
        mgr: Any,
        spec: VhalPropSpec,
        areaId: Int,
        getPropMethod: Method?,
        getFloatMethod: Method?,
        getIntMethod: Method?,
        getBoolMethod: Method?,
    ): ReadResult {
        return try {
            val raw: Any? = if (getPropMethod != null) {
                val propVal = getPropMethod.invoke(mgr, spec.id, areaId)
                propVal?.javaClass?.getMethod("getValue")?.invoke(propVal)
            } else {
                when (spec.type) {
                    PropType.FLOAT -> getFloatMethod?.invoke(mgr, spec.id, areaId)
                    PropType.INT -> getIntMethod?.invoke(mgr, spec.id, areaId)
                    PropType.BOOL -> getBoolMethod?.invoke(mgr, spec.id, areaId)
                }
            }
            ReadResult(value = raw, denied = false)
        } catch (ite: InvocationTargetException) {
            val target = ite.targetException
            if (target is SecurityException) {
                ReadResult(denied = true)
            } else {
                ReadResult()
            }
        } catch (_: SecurityException) {
            ReadResult(denied = true)
        } catch (_: Throwable) {
            ReadResult()
        }
    }

    private fun resolveGetPropertyMethod(cls: Class<*>): Method? =
        runCatching {
            cls.getMethod("getProperty", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        }.getOrNull()

    private fun resolveTypedGetter(cls: Class<*>, name: String): Method? =
        runCatching {
            cls.getMethod(name, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        }.getOrNull()

    private fun publishSnapshot() {
        fun num(id: Int): Double = (rawValues[id] as? Number)?.toDouble() ?: Double.NaN
        fun intVal(id: Int): Int = (rawValues[id] as? Number)?.toInt() ?: -1
        fun boolVal(id: Int): Boolean? = rawValues[id] as? Boolean

        val rawSteer = num(PROP_PERF_STEERING_ANGLE)
        val steer = if (!rawSteer.isNaN() && abs(rawSteer) <= 720.0) rawSteer else Double.NaN
        val rawOdo = num(PROP_PERF_ODOMETER)
        val odo = if (!rawOdo.isNaN() && rawOdo in 0.0..2_000_000.0) rawOdo else Double.NaN
        val rawOutTemp = num(PROP_ENV_OUTSIDE_TEMPERATURE)
        val outTemp = if (!rawOutTemp.isNaN() && rawOutTemp in -45.0..70.0) rawOutTemp else Double.NaN
        val rawHvacTemp = num(PROP_HVAC_TEMPERATURE_CURRENT)
        val hvacTemp = if (!rawHvacTemp.isNaN() && rawHvacTemp in -20.0..60.0) rawHvacTemp else Double.NaN
        val rawWh = num(PROP_EV_BATTERY_LEVEL)
        val evWh = if (!rawWh.isNaN() && rawWh in 0.0..300_000.0) rawWh else Double.NaN

        currentSnapshot = VhalSnapshot(
            available = true,
            exposedCount = exposedCount,
            readableKeys = readableKeysSet.toList().sorted(),
            deniedKeys = deniedKeysSet.toList().sorted(),
            instantPowerKw = normalizeChargeRateKw(num(PROP_EV_BATTERY_INSTANTANEOUS_CHARGE_RATE)),
            evBatteryWh = evWh,
            rangeKm = normalizeRangeKm(num(PROP_RANGE_REMAINING)),
            chargePortOpen = boolVal(PROP_EV_CHARGE_PORT_OPEN),
            chargePortConnected = boolVal(PROP_EV_CHARGE_PORT_CONNECTED),
            steeringAngleDeg = steer,
            odometerKm = odo,
            parkingBrakeOn = boolVal(PROP_PARKING_BRAKE_ON),
            gearSelection = intVal(PROP_GEAR_SELECTION),
            currentGear = intVal(PROP_CURRENT_GEAR),
            nightMode = boolVal(PROP_NIGHT_MODE),
            headlightsState = intVal(PROP_HEADLIGHTS_STATE),
            highBeamState = intVal(PROP_HIGH_BEAM_LIGHTS_STATE),
            turnSignalState = intVal(PROP_TURN_SIGNAL_STATE),
            outsideTempC = outTemp,
            hvacCurrentTempC = hvacTemp,
            tyresBar = indexedTyres.copyOf(),
            doorsOpen = indexedDoors.copyOf(),
            doorsLocked = boolVal(PROP_DOOR_LOCK),
            lastUpdateMs = System.currentTimeMillis(),
        )
    }

    /** VHAL `EV_BATTERY_INSTANTANEOUS_CHARGE_RATE` se reporta en mW; convierte a kW validados. */
    fun normalizeChargeRateKw(rawMw: Double): Double {
        if (rawMw.isNaN()) return Double.NaN
        val kw = rawMw / 1_000_000.0
        return if (abs(kw) <= 500.0) kw else Double.NaN
    }

    /** VHAL `TIRE_PRESSURE` se reporta en kPa; convierte a bar validados. */
    fun normalizeTyrePressureBar(rawKpa: Double): Double {
        if (rawKpa.isNaN()) return Double.NaN
        val bar = rawKpa / 100.0
        return if (bar in 0.5..6.0) bar else Double.NaN
    }

    /** VHAL `RANGE_REMAINING` se reporta en metros; convierte a km validados. */
    fun normalizeRangeKm(rawMeters: Double): Double {
        if (rawMeters.isNaN()) return Double.NaN
        val km = rawMeters / 1000.0
        return if (km in 0.0..2000.0) km else Double.NaN
    }
}
