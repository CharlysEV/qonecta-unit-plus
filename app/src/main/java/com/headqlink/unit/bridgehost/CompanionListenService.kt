package com.headqlink.unit.bridgehost

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings

/**
 * #157: Companion could only reach the car while Qonecta Unit+ was open (the app, Android Auto or the panel). After
 * the car slept, the phone joined the car's Bluetooth and Companion kept «searching» until the driver opened Unit+,
 * which looked like a lost pairing (re-scanning the QR «fixed» it only because it opened Unit+).
 *
 * Now, when any phone joins the car's Bluetooth, Unit+ starts listening for Companion on its own, but only for
 * drivers who asked for it: the Companion bridge switched on and at least one phone paired. It just holds the
 * bridge open ([CompanionBridgeHost.acquire]); it never opens a screen or starts Android Auto or CarPlay.
 */
class CompanionListenService : Service() {

    private var acquired = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        }.onFailure { AppLog.w("[CompanionBridge] auto-listen: foreground refused (${it.message})") }.isSuccess
        if (!ok || !shouldListen(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!acquired) {
            CompanionBridgeHost.acquire(this)
            acquired = true
            AppLog.i("[CompanionBridge] auto-listen: phone on the car's Bluetooth, waiting for Companion")
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (acquired) {
            acquired = false
            runCatching { CompanionBridgeHost.release() }
        }
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 157,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, App.defaultChannel)
            .setSmallIcon(R.drawable.ic_stat_aa)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.qu_companion_listen_notif))
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 4157

        /** Pure: listen on our own only for drivers who switched the Companion bridge on and paired a phone. */
        fun shouldListen(bridgeEnabled: Boolean, pairedPhones: Int): Boolean = bridgeEnabled && pairedPhones > 0

        fun shouldListen(context: Context): Boolean = runCatching {
            shouldListen(
                Settings(context).btCompanionEnabled,
                CompanionBridgeHost.pairedDevices(context).size,
            )
        }.getOrDefault(false)

        /** Stops listening on our own once the driver switches the bridge off or forgets every phone. */
        fun syncWithSettings(context: Context) {
            if (!shouldListen(context)) runCatching { context.stopService(Intent(context, CompanionListenService::class.java)) }
        }

        fun start(context: Context) {
            if (!shouldListen(context)) return
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, CompanionListenService::class.java))
            }.onFailure { AppLog.w("[CompanionBridge] auto-listen: could not start (${it.message})") }
        }
    }
}

/** Wakes [CompanionListenService] when a phone joins the car's Bluetooth (ACL_CONNECTED may reach manifest receivers). */
class CompanionWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        CompanionListenService.start(context.applicationContext)
    }
}
