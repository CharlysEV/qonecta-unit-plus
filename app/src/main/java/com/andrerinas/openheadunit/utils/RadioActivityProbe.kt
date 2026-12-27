package com.andrerinas.openheadunit.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * Logs what else uses the car's Wi-Fi radio during a projection session.
 *
 * On the C10 the projected picture drops from ~27 to ~13 fps every 10 s exactly, with frames
 * arriving up to 900 ms late, while nothing in Qonecta Unit runs on that cadence. A Wi-Fi scan or a
 * Wi-Fi Direct peer discovery started by another app takes the radio off the projection channel,
 * and the system announces both to anyone listening: this receiver only listens and logs, so the
 * timestamps can be laid next to the throughput windows.
 */
object RadioActivityProbe {
    private var registered: Context? = null
    private var lastScanMs = 0L
    private var lastDiscoveryStartMs = 0L

    private var scans = 0
    private const val SWEEP_EVERY = 6

    /**
     * How long the sweep took and which channels it visited, from when each network was last heard. Only channels,
     * times and counts: no network names or addresses are read into the log.
     */
    @Suppress("DEPRECATION")
    private fun logSweep(context: Context) {
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val nowUs = SystemClock.elapsedRealtimeNanos() / 1000
            val heard = wifi.scanResults.orEmpty().map { it.frequency to (it.timestamp - nowUs) / 1000 }.filter { it.second > -9_000 }
            val order = heard.groupBy({ it.first }, { it.second }).map { (f, t) -> Triple(f, t.maxOrNull() ?: 0L, t.size) }.sortedBy { it.second }
            val info = wifi.connectionInfo
            val throttled = if (android.os.Build.VERSION.SDK_INT >= 30) wifi.isScanThrottleEnabled.toString() else "?"
            AppLog.i(
                "RadioProbe: sweep heard ${heard.size} networks on ${order.size} channels, " +
                    "MHz@ms(count)=${order.joinToString(" ") { "${it.first}@${it.second}(${it.third})" }}; " +
                    "station ${info?.frequency} MHz rssi=${info?.rssi} link=${info?.linkSpeed} Mbps; scanThrottle=$throttled"
            )
        }.onFailure { AppLog.w("RadioProbe: sweep not readable (${it.javaClass.simpleName})") }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.elapsedRealtime()
            when (intent.action) {
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> {
                    val since = if (lastScanMs > 0L) " (+${now - lastScanMs} ms since last)" else ""
                    lastScanMs = now
                    val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                    AppLog.i("RadioProbe: car Wi-Fi scan finished, updated=$updated$since")
                    if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) {
                        LinkMeter.snapshot()?.let { AppLog.i("LinkMeter: 10 s up to the scan's end, $it") }
                        if (scans++ % SWEEP_EVERY == 0) logSweep(context)
                    }
                }
                WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_DISCOVERY_STATE, -1)
                    if (state == WifiP2pManager.WIFI_P2P_DISCOVERY_STARTED) {
                        val since = if (lastDiscoveryStartMs > 0L) " (+${now - lastDiscoveryStartMs} ms since last)" else ""
                        lastDiscoveryStartMs = now
                        AppLog.i("RadioProbe: Wi-Fi Direct peer discovery STARTED on the car$since")
                    } else if (state == WifiP2pManager.WIFI_P2P_DISCOVERY_STOPPED) {
                        AppLog.i("RadioProbe: Wi-Fi Direct peer discovery stopped")
                    }
                }
            }
        }
    }

    @Synchronized
    fun start(context: Context) {
        if (registered != null) return
        val app = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_DISCOVERY_CHANGED_ACTION)
        }
        runCatching {
            ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = app
            AppLog.i("RadioProbe: started")
            if (com.andrerinas.openheadunit.BuildConfig.CAR_LAB) WifiScanCallers.logOnce(app)
        }.onFailure { AppLog.w("RadioProbe: cannot register: ${it.message}") }
    }

    @Synchronized
    fun stop() {
        val ctx = registered ?: return
        runCatching { ctx.unregisterReceiver(receiver) }
        registered = null
    }
}
