package com.headqlink.unit.companion

import android.app.job.JobParameters
import android.app.job.JobService
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionWidgetUpdater
import kotlin.concurrent.thread

/**
 * Comprobación periódica en segundo plano (~15 min) para detectar automáticamente cuando el C10 empieza a
 * cargar y lanzar el monitor de notificación en tiempo real + actualizar el widget.
 */
class ChargeCheckJobService : JobService() {

    @Volatile
    private var cancelled = false

    override fun onStartJob(params: JobParameters?): Boolean {
        val app = applicationContext
        cancelled = false
        thread(name = "qc-charge-job", isDaemon = true) {
            try {
                CompanionI18n.init(app)
                CompanionCloud.init(app)
                ChargingLiveMonitor.init(app)
                TyrePressureAlertMonitor.init(app)
                VehicleSafetyAlertMonitor.init(app)
                val p = CompanionPrefs(app)
                if (!cancelled && (p.anyBackgroundAlertEnabled || CompanionWidgetUpdater.hasWidgets(app)) && !CompanionCloud.unitIsMaster) {
                    CompanionCloud.readNowBlocking(app)
                    ChargingLiveMonitor.onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
                    TyrePressureAlertMonitor.onStateUpdated(app, CompanionCloud.current.data)
                    VehicleSafetyAlertMonitor.onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
                    CompanionWidgetUpdater.forceRefresh(app)
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        cancelled = true
        return false
    }
}
