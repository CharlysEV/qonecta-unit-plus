package com.headqlink.unit.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * An update kills the Companion, and nothing used to bring it back: the car link stayed down until
 * the app was opened by hand. MY_PACKAGE_REPLACED is one of the broadcasts Android lets start a
 * foreground service from the background, so the bridge resumes right after an update (including
 * one pushed from the app itself), and presence observation is re-armed for the associated car.
 */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val prefs = CompanionPrefs(app)
        CompanionLogStore.appendSessionEvent(app, "Companion updated -> resuming car link")
        prefs.carBtAddress?.takeIf { it.isNotBlank() }?.let { CarAssociation.ensureObserving(app, it) }
        if (!prefs.isPaired || !prefs.enabled) return
        if (!prefs.bluetoothTriggeredScan || !prefs.useBluetooth) {
            BridgeService.start(app)
            return
        }
        // The check answers asynchronously; keep the broadcast alive until it does.
        val pending = goAsync()
        CarBluetoothMonitor.checkCarConnectedAsync(app, prefs) { connected ->
            try {
                if (connected) BridgeService.startOnCarBluetooth(app)
            } finally {
                pending.finish()
            }
        }
    }
}
