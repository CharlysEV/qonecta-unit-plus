package com.headqlink.unit.companion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionWidgetUpdater
import kotlin.concurrent.thread

/**
 * Despierta el sondeo de carga en segundo plano cuando dispara AlarmManager o el botón «🔄 Actualizar»
 * de la notificación en tiempo real.
 */
class ChargingMonitorReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_POLL_ALARM = "com.headqlink.unit.companion.charging.POLL_ALARM"
        const val ACTION_REFRESH_NOW = "com.headqlink.unit.companion.charging.REFRESH_NOW"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != ACTION_POLL_ALARM && action != ACTION_REFRESH_NOW) return
        val app = context.applicationContext
        val pending = goAsync()
        thread(name = "qc-charge-poll", isDaemon = true) {
            try {
                CompanionI18n.init(app)
                CompanionCloud.init(app)
                ChargingLiveMonitor.init(app)
                TyrePressureAlertMonitor.init(app)
                VehicleSafetyAlertMonitor.init(app)
                val p = CompanionPrefs(app)
                if (p.anyBackgroundAlertEnabled && !CompanionCloud.unitIsMaster) {
                    CompanionCloud.readNowBlocking(app)
                    ChargingLiveMonitor.onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
                    TyrePressureAlertMonitor.onStateUpdated(app, CompanionCloud.current.data)
                    VehicleSafetyAlertMonitor.onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
                    CompanionWidgetUpdater.forceRefresh(app)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/**
 * Reprograma la comprobación periódica de carga tras reiniciar el teléfono.
 */
class ChargingBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        CompanionI18n.init(app)
        CompanionCloud.init(app)
        ChargingLiveMonitor.init(app)
        TyrePressureAlertMonitor.init(app)
        VehicleSafetyAlertMonitor.init(app)
        DepartureRoutineStore.scheduleNext(app)
        ChargingLiveMonitor.syncJobSchedule(app)
    }
}
