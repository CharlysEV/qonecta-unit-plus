package com.headqlink.unit.extended.plus

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.utils.AppLog
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Bus ligero en memoria para mostrar el porcentaje real de **batería del móvil** en el pie
 * de la barra lateral (`DriverSideRailView`).
 *
 * Combina dos fuentes pasivas sin sondeo periódico:
 * 1. Android Auto (`MESSAGE_BATTERY_STATUS_NOTIFICATION`, prioridad máxima mientras proyecta).
 * 2. Perfil Bluetooth HFP (`BATTERY_LEVEL_CHANGED` + lectura puntual bajo demanda al adjuntar
 *    o conectar ACL, válida tanto en Android como en iPhone/CarPlay emparejado por Bluetooth).
 */
object PlusPhoneBatteryBus {

    private const val BT_PROBE_COOLDOWN_MS = 30_000L
    private const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    @Volatile
    private var companionLevelPct: Int? = null

    @Volatile
    private var companionCharging: Boolean = false

    @Volatile
    private var aaLevelPct: Int? = null

    @Volatile
    private var aaCritical: Boolean = false

    @Volatile
    private var btLevelPct: Int? = null

    @Volatile
    private var lastBtProbeElapsedMs: Long = 0L

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun effectiveLevelPct(): Int? {
        val comp = companionLevelPct
        if (comp != null && comp in 0..100) return comp
        val aa = aaLevelPct
        if (aa != null && aa in 0..100) return aa
        val bt = btLevelPct
        if (bt != null && bt in 0..100) return bt
        return null
    }

    fun isCharging(): Boolean = companionCharging && (companionLevelPct in 0..100)

    fun isCritical(): Boolean = aaCritical && (aaLevelPct in 0..100)

    fun updateFromCompanion(levelPct: Int, charging: Boolean = false) {
        val normalized = if (levelPct in 0..100) levelPct else null
        if (normalized == null) return
        val changed = companionLevelPct != normalized || companionCharging != charging
        companionLevelPct = normalized
        companionCharging = charging
        if (changed) notifyListeners()
    }

    fun clearCompanion() {
        if (companionLevelPct == null && !companionCharging) return
        companionLevelPct = null
        companionCharging = false
        notifyListeners()
    }

    fun updateFromAndroidAuto(levelPct: Int, critical: Boolean = false) {
        val normalized = if (levelPct in 0..100) levelPct else null
        val changed = aaLevelPct != normalized || aaCritical != critical
        aaLevelPct = normalized
        aaCritical = critical && normalized != null
        if (changed) notifyListeners()
    }

    fun clearAndroidAuto() {
        if (aaLevelPct == null && !aaCritical) return
        aaLevelPct = null
        aaCritical = false
        notifyListeners()
    }

    fun updateFromBluetooth(levelPct: Int) {
        val normalized = if (levelPct in 0..100) levelPct else null
        if (normalized == null) return
        if (btLevelPct != normalized) {
            btLevelPct = normalized
            notifyListeners()
        }
    }

    fun clearBluetooth() {
        if (btLevelPct == null) return
        btLevelPct = null
        notifyListeners()
    }

    fun handleBluetoothIntentAction(action: String?, levelExtra: Int?, deviceConnected: Boolean?) {
        when (action) {
            ACTION_BATTERY_LEVEL_CHANGED -> {
                if (levelExtra != null && levelExtra in 0..100) {
                    updateFromBluetooth(levelExtra)
                }
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                if (deviceConnected == false) clearBluetooth()
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun probeBluetoothOnce(context: Context, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastBtProbeElapsedMs > 0L && (now - lastBtProbeElapsedMs) < BT_PROBE_COOLDOWN_MS) {
            return
        }
        lastBtProbeElapsedMs = now

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching {
            val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
            if (!adapter.isEnabled) return
            val devices = adapter.bondedDevices.orEmpty()
            var foundLevel: Int? = null
            for (dev in devices) {
                val lvl = invokeGetBatteryLevel(dev)
                if (lvl in 0..100) {
                    foundLevel = lvl
                    break
                }
            }
            if (foundLevel != null) {
                updateFromBluetooth(foundLevel)
            }
        }.onFailure { t ->
            AppLog.d("PlusPhoneBatteryBus: BT probe skipped (${t.message})")
        }
    }

    private fun invokeGetBatteryLevel(dev: BluetoothDevice): Int {
        return runCatching {
            val m = BluetoothDevice::class.java.getMethod("getBatteryLevel")
            (m.invoke(dev) as? Int) ?: -1
        }.getOrDefault(-1)
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun resetForTests() {
        companionLevelPct = null
        companionCharging = false
        aaLevelPct = null
        aaCritical = false
        btLevelPct = null
        lastBtProbeElapsedMs = 0L
        listeners.clear()
    }

    private fun notifyListeners() {
        for (l in listeners) {
            runCatching { l() }
        }
    }
}
