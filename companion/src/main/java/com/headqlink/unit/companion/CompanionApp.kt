package com.headqlink.unit.companion

import android.app.Application
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionWidgetUpdater

/** Arranca i18n, estado de la nube y observador del widget al iniciar el proceso (también desde el widget). */
class CompanionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CompanionI18n.init(this)
        CompanionUnits.init(this)
        CompanionCloud.init(this)
        CompanionWidgetUpdater.init(this)
        ChargingLiveMonitor.init(this)
        TyrePressureAlertMonitor.init(this)
        VehicleSafetyAlertMonitor.init(this)
        DepartureRoutineStore.scheduleNext(this)
        CarBluetoothMonitor.init(this)
    }
}
