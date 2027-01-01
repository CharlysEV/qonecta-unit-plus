package com.headqlink.unit.companion.widget

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.BridgeState
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.UnitTelemetry
import com.headqlink.unit.companion.cloud.CompanionCloud
import kotlin.concurrent.thread

/**
 * Mantiene actualizado el widget de pantalla de inicio cuando cambia el estado del puente, la telemetría
 * del coche, la cuenta Leapmotor o una orden remota (agrupando repintados a 200 ms y sin hacer nada si no
 * hay widgets colocados).
 */
object CompanionWidgetUpdater {

    private const val COALESCE_MS = 200L

    @Volatile
    private var lastTry = 0L
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var appCtx: Context? = null
    @Volatile
    private var initialized = false
    @Volatile
    private var cachedIds: IntArray? = null
    @Volatile
    private var lastKey: String = ""

    private val flushRunnable = Runnable { flush() }

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        if (initialized) return
        initialized = true
        BridgeState.addListener { schedule(app) }
        UnitTelemetry.addListener { schedule(app) }
        CompanionCloud.addListener { snap ->
            CompanionCarOrders.observeCloud(app, snap.data)
            schedule(app)
        }
        main.postDelayed({ forceRefresh(app) }, 1_000L)
        // Android holds back the periodic reading while the phone sleeps: catch up when the driver unlocks it (#246).
        runCatching {
            ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    readIfOld(app)
                }
            }, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    fun hasWidgets(ctx: Context): Boolean = ids(ctx.applicationContext).isNotEmpty()

    /**
     * Reads the car from the account when a widget shows something older than [WidgetReading.MAX_AGE_MS]. False: nothing to do,
     * and [done] is not called.
     */
    fun readIfOld(ctx: Context, done: () -> Unit = {}): Boolean {
        val app = ctx.applicationContext
        if (!hasWidgets(app) || CompanionCloud.unitIsMaster || !CompanionCloud.canPollStatus(app)) return false
        val now = SystemClock.elapsedRealtime()
        if (!WidgetReading.isOld(System.currentTimeMillis(), CompanionCloud.current.fetchedAtMs, now, lastTry)) return false
        lastTry = now
        thread(name = "qc-widget-read", isDaemon = true) {
            try {
                CompanionCloud.readNowBlocking(app)
                main.post { forceRefresh(app) }
            } finally {
                done()
            }
        }
        return true
    }

    fun onWidgetsChanged() {
        cachedIds = null
        lastKey = ""
    }

    fun poke(ctx: Context? = appCtx) {
        val app = ctx?.applicationContext ?: appCtx ?: return
        appCtx = app
        schedule(app)
    }

    fun forceRefresh(ctx: Context) {
        val app = ctx.applicationContext
        appCtx = app
        lastKey = ""
        val ids = ids(app)
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(app) ?: return
        val snap = CompanionWidgetViews.capture(app)
        lastKey = snap.key()
        render(app, mgr, ids, snap)
    }

    internal fun render(c: Context, mgr: AppWidgetManager?, ids: IntArray?, snap: CompanionWidgetViews.Snapshot) {
        if (mgr == null || ids == null || ids.isEmpty()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                mgr.updateAppWidget(ids, CompanionWidgetViews.responsive(c, snap))
            } else {
                for (id in ids) {
                    mgr.updateAppWidget(id, CompanionWidgetViews.forOptions(c, snap, mgr.getAppWidgetOptions(id)))
                }
            }
        }
    }

    private fun schedule(app: Context) {
        if (ids(app).isEmpty()) return
        main.removeCallbacks(flushRunnable)
        main.postDelayed(flushRunnable, COALESCE_MS)
    }

    private fun flush() {
        val app = appCtx ?: return
        val ids = ids(app)
        if (ids.isEmpty()) return
        val snap = CompanionWidgetViews.capture(app)
        val key = snap.key()
        if (key == lastKey) return
        lastKey = key
        render(app, AppWidgetManager.getInstance(app), ids, snap)
    }

    private fun ids(c: Context): IntArray {
        cachedIds?.let { return it }
        val result = runCatching {
            val mgr = AppWidgetManager.getInstance(c)
            mgr?.getAppWidgetIds(ComponentName(c, CompanionWidget::class.java)) ?: IntArray(0)
        }.getOrDefault(IntArray(0))
        cachedIds = result
        return result
    }

    /** Pide al launcher añadir el widget en 1 toque (Android 8+), o explica cómo ponerlo manualmente. */
    fun requestPin(activity: Activity) {
        var asked = false
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching {
                val mgr = AppWidgetManager.getInstance(activity)
                if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
                    asked = mgr.requestPinAppWidget(ComponentName(activity, CompanionWidget::class.java), null, null)
                }
            }
        }
        if (asked) return
        AlertDialog.Builder(activity)
            .setTitle(tr("Añadir widget a la pantalla de inicio", "Add widget to home screen", "Widget zum Startbildschirm hinzufügen", "Aggiungi widget alla schermata Home", "Adicionar widget ao ecrã inicial"))
            .setMessage(
                tr(
                    "Mantén pulsado un hueco libre de tu pantalla de inicio → Widgets → busca «Qonecta Companion» y arrástralo (4×3 incluye los botones de control del coche, y puedes redimensionarlo a 4×2 o 2×2).",
                    "Long-press an empty area on your home screen → Widgets → find 'Qonecta Companion' and drag it out (4×3 includes remote car buttons, and you can resize it to 4×2 or 2×2).",
                    "Halte eine freie Stelle auf dem Startbildschirm gedrückt → Widgets → suche „Qonecta Companion“ und ziehe es heraus (4×3 enthält Fahrzeug-Fernbefehle; skalierbar auf 4×2 oder 2×2).",
                    "Mantém premido um espaço livre no ecrã inicial → Widgets → procura «Qonecta Companion» e arrasta-o (4×3 inclui controlos do carro, redimensionável para 4×2 ou 2×2).",
                ),
            )
            .setPositiveButton(tr("Entendido", "OK", "Verstanden", "OK", "Entendido"), null)
            .show()
    }
}
