package com.headqlink.unit.companion

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Supervisa las conexiones Bluetooth activas del móvil para arrancar [BridgeService] solo cuando
 * el coche aparece por Bluetooth y detener el escaneo en cuanto desaparece, evitando la notificación
 * constante «Buscando el coche…» cuando el usuario está fuera del vehículo.
 */
object CarBluetoothMonitor {

    private val CAR_KEYWORDS = listOf("leap", "c10", "c16", "b10", "b05", "b03", "t03", "qonecta")

    private val connectedAddresses = CopyOnWriteArraySet<String>()
    private val connectedNames = ConcurrentHashMap<String, String>()
    private val lastEventMs = ConcurrentHashMap<String, Long>()
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var initialized = false

    fun hasBluetoothPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun isCarDeviceName(name: String?, preferredName: String?): Boolean {
        val raw = name?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val lower = raw.lowercase(Locale.ROOT)
        val pref = preferredName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (pref.isNotEmpty() && (lower == pref || lower.contains(pref) || pref.contains(lower))) {
            return true
        }
        return CAR_KEYWORDS.any { lower.contains(it) }
    }

    fun matchesCarAddressOrName(
        savedAddress: String?,
        deviceAddress: String?,
        deviceName: String?,
        preferredName: String?,
        isCarAudioClass: Boolean,
    ): Boolean {
        val saved = savedAddress?.trim().orEmpty()
        if (saved.isNotEmpty()) {
            return !deviceAddress.isNullOrBlank() && saved.equals(deviceAddress.trim(), ignoreCase = true)
        }
        return isCarDeviceName(deviceName, preferredName) || isCarAudioClass
    }

    @SuppressLint("MissingPermission")
    fun isCarDevice(ctx: Context, device: BluetoothDevice, prefs: CompanionPrefs): Boolean {
        val name: String?
        val isCarAudioClass: Boolean
        if (hasBluetoothPermission(ctx)) {
            name = runCatching { device.name }.getOrNull()
            val devClass = runCatching { device.bluetoothClass?.deviceClass ?: 0 }.getOrDefault(0)
            isCarAudioClass = devClass == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
                devClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
        } else {
            name = null
            isCarAudioClass = false
        }
        return matchesCarAddressOrName(
            savedAddress = prefs.carBtAddress,
            deviceAddress = device.address,
            deviceName = name,
            preferredName = prefs.carBtName ?: prefs.carName,
            isCarAudioClass = isCarAudioClass,
        )
    }

    fun init(ctx: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
        }
        val app = ctx.applicationContext
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            val receiver = CarBluetoothReceiver()
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                app.registerReceiver(receiver, filter)
            }
        }
        refreshConnectedProfiles(app, null)
    }

    @SuppressLint("MissingPermission")
    fun isCarBtConnectedSync(ctx: Context, prefs: CompanionPrefs): Boolean {
        val saved = prefs.carBtAddress?.trim().orEmpty()
        if (saved.isNotEmpty()) {
            val upper = saved.uppercase(Locale.ROOT)
            if (upper in connectedAddresses) return true
            if (!hasBluetoothPermission(ctx)) return false
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
            if (!adapter.isEnabled) return false
            val dev = runCatching { adapter.getRemoteDevice(saved) }.getOrNull() ?: return false
            if (isDeviceConnectedHiddenApi(dev)) {
                connectedAddresses.add(upper)
                runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                    connectedNames[upper] = it
                }
                return true
            }
            return false
        }

        val preferred = prefs.carBtName ?: prefs.carName
        for (addr in connectedAddresses) {
            if (isCarDeviceName(connectedNames[addr], preferred)) return true
        }
        if (!hasBluetoothPermission(ctx)) return false
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return false
        if (!adapter.isEnabled) return false
        val bonded = runCatching { adapter.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        for (dev in bonded) {
            if (isCarDevice(ctx, dev, prefs) && isDeviceConnectedHiddenApi(dev)) {
                val upper = dev.address.uppercase(Locale.ROOT)
                connectedAddresses.add(upper)
                runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() }?.let {
                    connectedNames[upper] = it
                }
                return true
            }
        }
        return false
    }

    @SuppressLint("MissingPermission")
    fun findConnectedCarDevice(ctx: Context, prefs: CompanionPrefs): Pair<String, String?>? {
        if (!hasBluetoothPermission(ctx)) return null
        val preferred = prefs.carBtName ?: prefs.carName
        val saved = prefs.carBtAddress?.trim().orEmpty()
        for (addr in connectedAddresses) {
            val name = connectedNames[addr]
            if (saved.isNotEmpty() && saved.equals(addr, ignoreCase = true)) {
                return addr to name
            }
            if (saved.isEmpty() && isCarDeviceName(name, preferred)) {
                return addr to name
            }
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val bonded = runCatching { adapter.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
        for (dev in bonded) {
            if (isCarDevice(ctx, dev, prefs) && (dev.address.uppercase(Locale.ROOT) in connectedAddresses || isDeviceConnectedHiddenApi(dev))) {
                val name = runCatching { dev.name }.getOrNull()
                return dev.address to name
            }
        }
        return null
    }

    fun checkCarConnectedAsync(ctx: Context, prefs: CompanionPrefs, onResult: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        if (isCarBtConnectedSync(app, prefs)) {
            mainHandler.post { onResult(true) }
            return
        }
        val done = AtomicBoolean(false)
        val finish: (Boolean) -> Unit = { value ->
            if (done.compareAndSet(false, true)) {
                mainHandler.post { onResult(value) }
            }
        }
        mainHandler.postDelayed({ finish(isCarBtConnectedSync(app, prefs)) }, 1_200L)
        refreshConnectedProfiles(app) {
            if (isCarBtConnectedSync(app, prefs)) {
                finish(true)
            }
        }
    }

    internal fun shouldSuppressDuplicateEvent(
        key: String,
        nowMs: Long,
        windowMs: Long = 2_000L,
    ): Boolean {
        var suppress = false
        lastEventMs.compute(key) { _, prev ->
            if (prev != null && nowMs - prev in 0L until windowMs) {
                suppress = true
                prev
            } else {
                nowMs
            }
        }
        return suppress
    }

    internal fun resetDuplicateTrackerForTest() {
        lastEventMs.clear()
    }

    @SuppressLint("MissingPermission")
    fun onBluetoothEvent(ctx: Context, action: String?, device: BluetoothDevice?, profileState: Int) {
        if (device == null) return
        val app = ctx.applicationContext
        val addr = device.address?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (addr.isEmpty()) return

        val isConnected = action == BluetoothDevice.ACTION_ACL_CONNECTED ||
            ((action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ||
                action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) &&
                profileState == BluetoothProfile.STATE_CONNECTED)

        val isDisconnected = action == BluetoothDevice.ACTION_ACL_DISCONNECTED ||
            ((action == BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ||
                action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) &&
                profileState == BluetoothProfile.STATE_DISCONNECTED)

        if (!isConnected && !isDisconnected) return
        if (shouldSuppressDuplicateEvent("$addr:${if (isConnected) "C" else "D"}", android.os.SystemClock.elapsedRealtime())) return

        val devName = if (hasBluetoothPermission(app)) runCatching { device.name }.getOrNull() else null
        if (isConnected) {
            connectedAddresses.add(addr)
            if (!devName.isNullOrBlank()) connectedNames[addr] = devName
        } else if (action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            connectedAddresses.remove(addr)
        } else if (isDisconnected && !isDeviceConnectedHiddenApi(device)) {
            connectedAddresses.remove(addr)
        }

        val prefs = CompanionPrefs(app)
        if (isConnected && prefs.isPaired && prefs.enabled && prefs.useBluetooth && isCarDevice(app, device, prefs)) {
            if (prefs.carBtAddress.isNullOrBlank()) {
                prefs.carBtAddress = device.address
                if (!devName.isNullOrBlank()) prefs.carBtName = devName
            }
            if (BridgeState.current.phase == BridgeState.Phase.STOPPED) {
                CompanionLogStore.appendSessionEvent(app, "BT car connected (${device.address}) -> auto-starting bridge scan")
                BridgeService.startOnCarBluetooth(app)
            }
        } else if (isDisconnected &&
            action == BluetoothDevice.ACTION_ACL_DISCONNECTED &&
            prefs.bluetoothTriggeredScan &&
            prefs.useBluetooth &&
            isCarDevice(app, device, prefs)
        ) {
            CompanionLogStore.appendSessionEvent(app, "BT car disconnected (${device.address})")
            BridgeService.onCarBluetoothDisconnected(app)
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshConnectedProfiles(ctx: Context, onProfileLoaded: (() -> Unit)?) {
        if (!hasBluetoothPermission(ctx)) {
            onProfileLoaded?.invoke()
            return
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            onProfileLoaded?.invoke()
            return
        }
        val profiles = listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        for (profile in profiles) {
            runCatching {
                adapter.getProfileProxy(ctx, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        runCatching {
                            for (dev in proxy.connectedDevices) {
                                val addr = dev.address?.trim()?.uppercase(Locale.ROOT).orEmpty()
                                if (addr.isNotEmpty()) {
                                    connectedAddresses.add(addr)
                                    val name = runCatching { dev.name }.getOrNull()
                                    if (!name.isNullOrBlank()) connectedNames[addr] = name
                                }
                            }
                        }
                        runCatching { adapter.closeProfileProxy(p, proxy) }
                        onProfileLoaded?.invoke()
                    }

                    override fun onServiceDisconnected(p: Int) {}
                }, profile)
            }
        }
    }

    private fun isDeviceConnectedHiddenApi(device: BluetoothDevice): Boolean = runCatching {
        device.javaClass.getMethod("isConnected").invoke(device) as? Boolean == true
    }.getOrDefault(false)
}
