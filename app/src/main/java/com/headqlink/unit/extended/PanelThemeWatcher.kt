package com.headqlink.unit.extended

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.utils.Settings

/**
 * Keeps the panel's day/night up to date while it is on screen, so the Automatic theme follows the
 * car without reopening the panel: Android Auto switching day/night, the car's own night UI
 * (headlights, tunnel, garage arrive as a configuration change) and sunset (checked every minute).
 *
 * [onThemeChanged] repaints the owner's views. It runs only when the palette really flips, and
 * [noteShown] tells the watcher when the owner has repainted by itself.
 */
class PanelThemeWatcher(
    private val context: Context,
    private val settings: Settings,
    private val onThemeChanged: () -> Unit,
) {
    private var registered = false
    private var shownNight = PanelFormat.isNight
    private val handler = Handler(Looper.getMainLooper())
    private val recheckSoon = Runnable { check() }
    private val recheckLater = Runnable { check() }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            check()
            // The configuration-changed broadcast can arrive before this process sees the car's new
            // night mode (tested: one change behind), so look again once it has been applied.
            handler.removeCallbacks(recheckSoon)
            handler.removeCallbacks(recheckLater)
            handler.postDelayed(recheckSoon, 1_500L)
            handler.postDelayed(recheckLater, 5_000L)
        }
    }

    fun start() {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction(AapService.ACTION_NIGHT_MODE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
        }
        check()
    }

    fun stop() {
        handler.removeCallbacks(recheckSoon)
        handler.removeCallbacks(recheckLater)
        if (!registered) return
        registered = false
        runCatching { context.unregisterReceiver(receiver) }
    }

    fun noteShown() {
        shownNight = PanelFormat.isNight
    }

    private fun check() {
        if (PanelTheme.desiredIsNight(settings) != PanelFormat.isNight) {
            PanelTheme.syncFromSettings(context, settings)
        }
        if (PanelFormat.isNight != shownNight) {
            shownNight = PanelFormat.isNight
            onThemeChanged()
        }
    }
}
