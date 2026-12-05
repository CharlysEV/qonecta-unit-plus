package com.headqlink.unit.companion

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Recibe eventos de conexión/desconexión Bluetooth del coche (ACL, HFP y A2DP) y los reenvía a [CarBluetoothMonitor].
 */
class CarBluetoothReceiver : BroadcastReceiver() {

    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val device = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
        CarBluetoothMonitor.onBluetoothEvent(context.applicationContext, action, device, state)
    }
}
