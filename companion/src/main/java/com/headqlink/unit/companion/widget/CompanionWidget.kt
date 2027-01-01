package com.headqlink.unit.companion.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.headqlink.unit.companion.BridgePrefsMode
import com.headqlink.unit.companion.BridgeService
import com.headqlink.unit.companion.BridgeState
import com.headqlink.unit.companion.ChargingLiveMonitor
import com.headqlink.unit.companion.CompanionI18n
import com.headqlink.unit.companion.CompanionPrefs

/**
 * Widget «Qonecta Companion» para la pantalla de inicio (4×3, 4×2 y 2×2).
 * No exportado: Android (AppWidgetService) entrega las actualizaciones y los toques internos llegan
 * mediante PendingIntent propios.
 */
class CompanionWidget : AppWidgetProvider() {

    companion object {
        const val ACTION_TRANSPORT = "com.headqlink.unit.companion.widget.TRANSPORT"
        const val ACTION_CYCLE = "com.headqlink.unit.companion.widget.CYCLE"
        const val EXTRA_VALUE = "value"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == ACTION_TRANSPORT || action == ACTION_CYCLE) {
            CompanionI18n.init(context)
            val prefs = CompanionPrefs(context)
            val current = BridgePrefsMode.from(prefs.useBluetooth, prefs.useWifi)
            val next = if (action == ACTION_CYCLE) {
                current.next()
            } else {
                runCatching { BridgePrefsMode.valueOf(intent.getStringExtra(EXTRA_VALUE) ?: "") }
                    .getOrDefault(current)
            }
            prefs.useBluetooth = next.useBluetooth
            prefs.useWifi = next.useWifi
            if (prefs.isPaired && prefs.enabled && BridgeState.current.phase != BridgeState.Phase.STOPPED) {
                BridgeService.reconnectNow(context)
            }
            CompanionWidgetUpdater.forceRefresh(context)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        CompanionWidgetUpdater.onWidgetsChanged()
        CompanionWidgetUpdater.render(context, appWidgetManager, appWidgetIds, CompanionWidgetViews.capture(context))
        val pending = goAsync()
        if (!CompanionWidgetUpdater.readIfOld(context) { pending.finish() }) pending.finish()
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?,
    ) {
        CompanionWidgetUpdater.render(context, appWidgetManager, intArrayOf(appWidgetId), CompanionWidgetViews.capture(context))
    }

    override fun onEnabled(context: Context) {
        CompanionWidgetUpdater.onWidgetsChanged()
        CompanionWidgetUpdater.forceRefresh(context)
        ChargingLiveMonitor.syncJobSchedule(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        CompanionWidgetUpdater.onWidgetsChanged()
    }

    override fun onDisabled(context: Context) {
        CompanionWidgetUpdater.onWidgetsChanged()
    }
}
