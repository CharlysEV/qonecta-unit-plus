package com.headqlink.unit.companion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionCarOrders
import kotlin.math.roundToInt

/**
 * Alertas proactivas de seguridad y descuidos del Bloque A:
 * - A1: Coche aparcado y desatendido (>= 5 min) con puertas sin cerrar, ventanillas bajadas o maletero abierto (+ botones 🔒 Cerrar / 🪟 Subir).
 * - A2: Carga interrumpida inesperadamente antes del 80 % (pasa de cargando CA/CC a cable en pausa sin completar) (+ 🔄 Actualizar / 🔌 Soltar cable).
 * - A3: Clima encendido desenchufado (>= 15 min, o al instante con SoC < 25 %) (+ ⛔ Apagar clima) y reserva baja de batería HV (< 15 %) aparcado.
 */
object VehicleSafetyAlertMonitor {

    private const val PREFS = "qc_safety_monitor"
    private const val K_OPEN_FIRST_SIG = "open_first_sig"
    private const val K_OPEN_FIRST_MS = "open_first_ms"
    private const val K_OPEN_NOTIF_SIG = "open_notif_sig"
    private const val K_OPEN_NOTIF_MS = "open_notif_ms"
    private const val K_CHG_PREV_PHASE = "chg_prev_phase"
    private const val K_CLIM_FIRST_SIG = "clim_first_sig"
    private const val K_CLIM_FIRST_MS = "clim_first_ms"
    private const val K_CLIM_NOTIF_SIG = "clim_notif_sig"
    private const val K_CLIM_NOTIF_MS = "clim_notif_ms"
    private const val K_RESV_NOTIF_SIG = "resv_notif_sig"
    private const val K_RESV_NOTIF_MS = "resv_notif_ms"

    const val CHANNEL_VEHICLE_SAFETY = "vehicle_safety_alerts"
    private const val NOTIF_ID_OPEN = 4161
    private const val NOTIF_ID_CHARGE_INTERRUPTED = 4162
    private const val NOTIF_ID_CLIMATE_LEFT_ON = 4163
    private const val NOTIF_ID_LOW_RESERVE = 4164

    private const val RC_OPEN_APP = 4170
    private const val RC_ACT_LOCK = 4171
    private const val RC_ACT_WINDOWS_CLOSE = 4172
    private const val RC_ACT_CLIMATE_OFF = 4173
    private const val RC_ACT_CHG_REFRESH = 4174
    private const val RC_ACT_CHG_CABLE = 4175

    private const val COLOR_WARN = 0xFFFFB547.toInt()
    private const val COLOR_ALERT = 0xFFFF6B7A.toInt()

    const val OPEN_GRACE_MS = 5L * 60_000L
    const val OPEN_COOLDOWN_MS = 2L * 3600_000L
    const val CLIMATE_GRACE_MS = 15L * 60_000L
    const val CLIMATE_COOLDOWN_MS = 2L * 3600_000L
    const val RESERVE_COOLDOWN_MS = 12L * 3600_000L
    const val CHARGE_INTERRUPTED_MAX_SOC = 80.0
    const val CLIMATE_IMMEDIATE_SOC = 25.0
    const val RESERVE_ALERT_SOC = 15.0
    const val RESERVE_CLEAR_SOC = 18.0

    @Volatile
    private var initialized = false

    internal enum class GraceAction { RECORD_FIRST_SEEN, WAIT, NOTIFY, CLEAR }

    internal data class GraceDecision(val action: GraceAction, val firstSeenMs: Long)

    data class OpenCarEval(
        val unlocked: Boolean,
        val windowsOpen: Boolean,
        val doorsOpen: Boolean,
        val bootOpen: Boolean,
        val signature: String,
    ) {
        val hasIssue: Boolean get() = unlocked || windowsOpen || doorsOpen || bootOpen
    }

    data class ChargeInterruptedEval(
        val shouldAlert: Boolean,
        val shouldClear: Boolean,
        val wasDc: Boolean,
        val socPct: Double,
    )

    data class ClimateLeftOnEval(
        val shouldAlert: Boolean,
        val immediate: Boolean,
        val socPct: Double,
        val signature: String,
    )

    /** Cloud data this much older than the read that should have refreshed it is not trusted. */
    const val STALE_CLOUD_READ_MS = 10L * 60_000L

    /** A car with climate running reports far more often than this. */
    const val CLIMATE_REPORT_MAX_AGE_MS = 20L * 60_000L

    internal fun isCloudReadFresh(fetchedAtMs: Long, nowMs: Long): Boolean =
        fetchedAtMs > 0L && nowMs - fetchedAtMs <= STALE_CLOUD_READ_MS

    /** Unknown report time (0) is accepted; a known one must be recent. */
    internal fun isClimateReportFresh(carTimeMs: Long, nowMs: Long): Boolean =
        carTimeMs <= 0L || nowMs - carTimeMs <= CLIMATE_REPORT_MAX_AGE_MS

    internal fun isUnattendedParked(cd: CompanionCloud.CarData?, unit: UnitTelemetry.Data?): Boolean {
        if (cd == null || unit != null) return false
        if (cd.powerOn == true) return false
        if (!cd.speedKmh.isNaN() && cd.speedKmh >= 1.0) return false
        if (cd.gear != null && cd.gear != 0) return false
        return true
    }

    internal fun shouldAlertAfterGrace(
        prevSig: String,
        prevFirstSeenMs: Long,
        prevNotifiedSig: String,
        prevNotifiedMs: Long,
        newSig: String,
        nowMs: Long,
        graceMs: Long,
        cooldownMs: Long,
    ): GraceDecision {
        if (newSig.isEmpty()) return GraceDecision(GraceAction.CLEAR, 0L)
        if (graceMs <= 0L) {
            val withinCooldown = prevNotifiedSig == newSig &&
                prevNotifiedMs > 0L &&
                (nowMs - prevNotifiedMs) < cooldownMs
            return if (withinCooldown) GraceDecision(GraceAction.WAIT, nowMs) else GraceDecision(GraceAction.NOTIFY, nowMs)
        }
        if (newSig != prevSig || prevFirstSeenMs <= 0L) {
            return GraceDecision(GraceAction.RECORD_FIRST_SEEN, nowMs)
        }
        if ((nowMs - prevFirstSeenMs) < graceMs) {
            return GraceDecision(GraceAction.WAIT, prevFirstSeenMs)
        }
        val withinCooldown = prevNotifiedSig == newSig &&
            prevNotifiedMs > 0L &&
            (nowMs - prevNotifiedMs) < cooldownMs
        return if (withinCooldown) GraceDecision(GraceAction.WAIT, prevFirstSeenMs) else GraceDecision(GraceAction.NOTIFY, prevFirstSeenMs)
    }

    internal fun evaluateOpenCar(
        vin: String,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
    ): OpenCarEval {
        if (!isUnattendedParked(cd, unit) || cd == null) {
            return OpenCarEval(false, false, false, false, "")
        }
        val unlocked = cd.locked == false
        val windowsOpen = cd.anyWindowOpen == true || cd.windowsOpen.any { it == true }
        val doorsOpen = cd.doorsOpen.any { it == true }
        val bootOpen = cd.bootOpen == true
        val parts = ArrayList<String>(4)
        if (unlocked) parts += "u"
        if (windowsOpen) parts += "w"
        if (doorsOpen) parts += "d"
        if (bootOpen) parts += "b"
        val scope = vin.trim().ifBlank { "default" }
        val sig = if (parts.isEmpty()) "" else "$scope|open|${parts.joinToString(",")}"
        return OpenCarEval(unlocked, windowsOpen, doorsOpen, bootOpen, sig)
    }

    internal fun evaluateChargeInterrupted(
        prevPhase: ChargingUiFormatter.Phase,
        current: ChargingUiFormatter.ChargingViewState,
        maxTargetSoc: Double = CHARGE_INTERRUPTED_MAX_SOC,
    ): ChargeInterruptedEval {
        val wasCharging = prevPhase == ChargingUiFormatter.Phase.CHARGING_AC ||
            prevPhase == ChargingUiFormatter.Phase.CHARGING_DC
        val wasDc = prevPhase == ChargingUiFormatter.Phase.CHARGING_DC
        if (wasCharging && current.phase == ChargingUiFormatter.Phase.PLUGGED_PAUSED) {
            val lowSoc = current.socPct.isNaN() || current.socPct < maxTargetSoc
            return ChargeInterruptedEval(shouldAlert = lowSoc, shouldClear = !lowSoc, wasDc = wasDc, socPct = current.socPct)
        }
        val clear = current.phase == ChargingUiFormatter.Phase.CHARGING_AC ||
            current.phase == ChargingUiFormatter.Phase.CHARGING_DC ||
            current.phase == ChargingUiFormatter.Phase.COMPLETED ||
            current.phase == ChargingUiFormatter.Phase.UNPLUGGED
        return ChargeInterruptedEval(shouldAlert = false, shouldClear = clear, wasDc = wasDc, socPct = current.socPct)
    }

    internal fun evaluateClimateLeftOn(
        vin: String,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        remoteClimateActive: Boolean,
    ): ClimateLeftOnEval {
        if (!isUnattendedParked(cd, unit) || cd == null || cd.pluggedIn) {
            return ClimateLeftOnEval(false, false, cd?.socPct ?: Double.NaN, "")
        }
        val active = cd.climateActive == true || (cd.climateActive == null && remoteClimateActive)
        if (!active) return ClimateLeftOnEval(false, false, cd.socPct, "")
        val immediate = !cd.socPct.isNaN() && cd.socPct < CLIMATE_IMMEDIATE_SOC
        val scope = vin.trim().ifBlank { "default" }
        return ClimateLeftOnEval(
            shouldAlert = true,
            immediate = immediate,
            socPct = cd.socPct,
            signature = "$scope|climate",
        )
    }

    internal fun evaluateLowReserve(
        vin: String,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
    ): String {
        if (!isUnattendedParked(cd, unit) || cd == null || cd.pluggedIn || cd.charging) return ""
        if (cd.socPct.isNaN()) return ""
        val scope = vin.trim().ifBlank { "default" }
        return if (cd.socPct < RESERVE_ALERT_SOC) "$scope|reserve" else ""
    }

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        if (initialized) return
        initialized = true
        CompanionI18n.init(app)
        ensureChannel(app)
        CompanionCloud.addListener { snap ->
            onStateUpdated(app, snap.data, UnitTelemetry.current)
        }
        UnitTelemetry.addListener { unit ->
            onStateUpdated(app, CompanionCloud.current.data, unit)
        }
        onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
    }

    fun onStateUpdated(ctx: Context, cd: CompanionCloud.CarData?, unit: UnitTelemetry.Data?) {
        val app = ctx.applicationContext
        CompanionI18n.init(app)
        val prefs = CompanionPrefs(app)
        val cloudStore = runCatching { CarCloudStore(app) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(
            prefs.vehicleProfileId,
            cloudStore?.carType(),
            cloudStore?.profile(),
        )
        val vin = runCatching { CompanionCloud.activeVin(app) }.getOrDefault("")
        val sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val nowMs = System.currentTimeMillis()

        // The cloud data a failed read leaves behind is the last state ever cached - typically the
        // moment the car was parked, climate still on and doors not yet locked. Alerting on it raised
        // false alarms while the official app already showed the car locked. Wait for a fresh read;
        // nothing is cleared either, so a real alert already shown stays until fresh data settles it.
        if (unit == null && cd != null && !isCloudReadFresh(CompanionCloud.current.fetchedAtMs, nowMs)) {
            android.util.Log.i("VehicleSafetyAlerts", "skipping alerts: cloud data is stale (fetchedAt=${CompanionCloud.current.fetchedAtMs})")
            return
        }

        handleOpenCar(app, prefs, sp, vin, spec, cd, unit, nowMs)
        handleChargeInterrupted(app, prefs, sp, spec, cd, unit)
        handleClimateAndReserve(app, prefs, sp, vin, spec, cd, unit, nowMs)
    }

    private fun handleOpenCar(
        ctx: Context,
        prefs: CompanionPrefs,
        sp: SharedPreferences,
        vin: String,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        nowMs: Long,
    ) {
        if (!prefs.safetyOpenAlertsEnabled) {
            cancelNotification(ctx, NOTIF_ID_OPEN)
            clearGraceState(sp, K_OPEN_FIRST_SIG, K_OPEN_FIRST_MS, K_OPEN_NOTIF_SIG)
            return
        }
        val eval = evaluateOpenCar(vin, cd, unit)
        val decision = shouldAlertAfterGrace(
            prevSig = sp.getString(K_OPEN_FIRST_SIG, "") ?: "",
            prevFirstSeenMs = sp.getLong(K_OPEN_FIRST_MS, 0L),
            prevNotifiedSig = sp.getString(K_OPEN_NOTIF_SIG, "") ?: "",
            prevNotifiedMs = sp.getLong(K_OPEN_NOTIF_MS, 0L),
            newSig = eval.signature,
            nowMs = nowMs,
            graceMs = OPEN_GRACE_MS,
            cooldownMs = OPEN_COOLDOWN_MS,
        )
        when (decision.action) {
            GraceAction.CLEAR -> {
                cancelNotification(ctx, NOTIF_ID_OPEN)
                clearGraceState(sp, K_OPEN_FIRST_SIG, K_OPEN_FIRST_MS, K_OPEN_NOTIF_SIG)
            }
            GraceAction.RECORD_FIRST_SEEN -> {
                sp.edit().putString(K_OPEN_FIRST_SIG, eval.signature).putLong(K_OPEN_FIRST_MS, decision.firstSeenMs).apply()
            }
            GraceAction.WAIT -> Unit
            GraceAction.NOTIFY -> {
                if (!hasPostPermission(ctx)) return
                ensureChannel(ctx)
                sp.edit().putString(K_OPEN_NOTIF_SIG, eval.signature).putLong(K_OPEN_NOTIF_MS, nowMs).apply()
                postOpenCarNotification(ctx, spec, eval)
            }
        }
    }

    private fun handleChargeInterrupted(
        ctx: Context,
        prefs: CompanionPrefs,
        sp: SharedPreferences,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
    ) {
        if (cd == null) {
            if (!prefs.chargeInterruptedAlertsEnabled) cancelNotification(ctx, NOTIF_ID_CHARGE_INTERRUPTED)
            return
        }
        val viewState = ChargingUiFormatter.resolve(cd, unit)
        val prevName = sp.getString(K_CHG_PREV_PHASE, ChargingUiFormatter.Phase.UNPLUGGED.name)
        val prevPhase = runCatching { ChargingUiFormatter.Phase.valueOf(prevName ?: "") }
            .getOrDefault(ChargingUiFormatter.Phase.UNPLUGGED)
        sp.edit().putString(K_CHG_PREV_PHASE, viewState.phase.name).apply()

        if (!prefs.chargeInterruptedAlertsEnabled) {
            cancelNotification(ctx, NOTIF_ID_CHARGE_INTERRUPTED)
            return
        }
        val eval = evaluateChargeInterrupted(prevPhase, viewState, prefs.chargeTargetPct.toDouble())
        if (eval.shouldClear) {
            cancelNotification(ctx, NOTIF_ID_CHARGE_INTERRUPTED)
        } else if (eval.shouldAlert && hasPostPermission(ctx)) {
            ensureChannel(ctx)
            postChargeInterruptedNotification(ctx, spec, eval)
        }
    }

    private fun handleClimateAndReserve(
        ctx: Context,
        prefs: CompanionPrefs,
        sp: SharedPreferences,
        vin: String,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
        nowMs: Long,
    ) {
        if (!prefs.climateLeftOnAlertsEnabled) {
            cancelNotification(ctx, NOTIF_ID_CLIMATE_LEFT_ON)
            cancelNotification(ctx, NOTIF_ID_LOW_RESERVE)
            clearGraceState(sp, K_CLIM_FIRST_SIG, K_CLIM_FIRST_MS, K_CLIM_NOTIF_SIG)
            sp.edit().remove(K_RESV_NOTIF_SIG).apply()
            return
        }
        val remoteClimate = CompanionCarOrders.activeClimateMode(ctx) != null
        val rawClimEval = evaluateClimateLeftOn(vin, cd, unit, remoteClimate)
        // A running climate keeps the car awake and reporting; "on" in a report older than that is the
        // last word of a car that has since gone to sleep, not a climate that is still running.
        val climEval = if (rawClimEval.shouldAlert && !isClimateReportFresh(cd?.carTimeMs ?: 0L, nowMs)) {
            ClimateLeftOnEval(false, false, rawClimEval.socPct, "")
        } else {
            rawClimEval
        }
        val climDecision = shouldAlertAfterGrace(
            prevSig = sp.getString(K_CLIM_FIRST_SIG, "") ?: "",
            prevFirstSeenMs = sp.getLong(K_CLIM_FIRST_MS, 0L),
            prevNotifiedSig = sp.getString(K_CLIM_NOTIF_SIG, "") ?: "",
            prevNotifiedMs = sp.getLong(K_CLIM_NOTIF_MS, 0L),
            newSig = climEval.signature,
            nowMs = nowMs,
            graceMs = if (climEval.immediate) 0L else CLIMATE_GRACE_MS,
            cooldownMs = CLIMATE_COOLDOWN_MS,
        )
        when (climDecision.action) {
            GraceAction.CLEAR -> {
                cancelNotification(ctx, NOTIF_ID_CLIMATE_LEFT_ON)
                clearGraceState(sp, K_CLIM_FIRST_SIG, K_CLIM_FIRST_MS, K_CLIM_NOTIF_SIG)
            }
            GraceAction.RECORD_FIRST_SEEN -> {
                sp.edit().putString(K_CLIM_FIRST_SIG, climEval.signature).putLong(K_CLIM_FIRST_MS, climDecision.firstSeenMs).apply()
            }
            GraceAction.WAIT -> Unit
            GraceAction.NOTIFY -> {
                if (hasPostPermission(ctx)) {
                    ensureChannel(ctx)
                    sp.edit().putString(K_CLIM_NOTIF_SIG, climEval.signature).putLong(K_CLIM_NOTIF_MS, nowMs).apply()
                    postClimateLeftOnNotification(ctx, spec, climEval)
                }
            }
        }

        val resvSig = evaluateLowReserve(vin, cd, unit)
        if (resvSig.isEmpty()) {
            val clearReserve = cd == null || cd.pluggedIn || cd.charging || (!cd.socPct.isNaN() && cd.socPct >= RESERVE_CLEAR_SOC)
            if (clearReserve) {
                cancelNotification(ctx, NOTIF_ID_LOW_RESERVE)
                sp.edit().remove(K_RESV_NOTIF_SIG).apply()
            }
        } else {
            val prevResvSig = sp.getString(K_RESV_NOTIF_SIG, "") ?: ""
            val prevResvMs = sp.getLong(K_RESV_NOTIF_MS, 0L)
            val resvDue = prevResvSig != resvSig || prevResvMs <= 0L || (nowMs - prevResvMs) >= RESERVE_COOLDOWN_MS
            if (resvDue && hasPostPermission(ctx)) {
                ensureChannel(ctx)
                sp.edit().putString(K_RESV_NOTIF_SIG, resvSig).putLong(K_RESV_NOTIF_MS, nowMs).apply()
                postLowReserveNotification(ctx, spec, cd!!.socPct)
            }
        }
    }

    private fun clearGraceState(sp: SharedPreferences, kSig: String, kMs: String, kNotifSig: String) {
        sp.edit().remove(kSig).remove(kMs).remove(kNotifSig).apply()
    }

    private fun postOpenCarNotification(
        ctx: Context,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        eval: OpenCarEval,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val items = ArrayList<String>(4)
        if (eval.unlocked) items += tr("puertas sin bloquear", "doors unlocked", "Türen entriegelt", "porte sbloccate", "portas destrancadas")
        if (eval.windowsOpen) items += tr("ventanillas bajadas", "windows open", "Fenster offen", "finestrini aperti", "vidros abertos")
        if (eval.doorsOpen) items += tr("alguna puerta abierta", "a door open", "eine Tür offen", "una porta aperta", "uma porta aberta")
        if (eval.bootOpen) items += tr("maletero abierto", "trunk open", "Kofferraum offen", "bagagliaio aperto", "bagageira aberta")

        val title = tr(
            "🔓 ${spec.family} sin cerrar o abierto",
            "🔓 ${spec.family} left open or unlocked",
            "🔓 ${spec.family} unverschlossen / offen",
            "🔓 ${spec.family} lasciato aperto o sbloccato",
            "🔓 ${spec.family} aberto ou destrancado",
        )
        val summary = items.joinToString(" · ").replaceFirstChar { it.uppercaseChar() }
        val body = tr(
            "Lleva varios minutos aparcado con: ${items.joinToString(", ")}.",
            "Parked for several minutes with: ${items.joinToString(", ")}.",
            "Steht seit mehreren Minuten geparkt mit: ${items.joinToString(", ")}.",
            "Parcheggiata da diversi minuti con: ${items.joinToString(", ")}.",
            "Estacionado há vários minutos com: ${items.joinToString(", ")}.",
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_WARN)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx))

        if (CompanionCloud.canSendOrders(ctx)) {
            if (eval.unlocked) {
                builder.addAction(
                    0,
                    tr("🔒 Cerrar", "🔒 Lock", "🔒 Schließen", "🔒 Chiudi", "🔒 Fechar"),
                    CompanionCarOrders.tapOrderPending(ctx, "lock", RC_ACT_LOCK),
                )
            }
            if (eval.windowsOpen) {
                builder.addAction(
                    0,
                    tr("🪟 Subir ventanillas", "🪟 Close windows", "🪟 Fenster schließen", "🪟 Chiudi finestrini", "🪟 Fechar vidros"),
                    CompanionCarOrders.tapOrderPending(ctx, "windows_close", RC_ACT_WINDOWS_CLOSE),
                )
            }
        }
        runCatching { nm.notify(NOTIF_ID_OPEN, builder.build()) }
    }

    private fun postChargeInterruptedNotification(
        ctx: Context,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        eval: ChargeInterruptedEval,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val kind = if (eval.wasDc) "DC" else "AC"
        val socStr = if (eval.socPct.isNaN()) "" else " (${eval.socPct.roundToInt()} %)"
        val title = tr(
            "⚠️ Carga $kind interrumpida$socStr",
            "⚠️ $kind charging interrupted$socStr",
            "⚠️ $kind-Laden unterbrochen$socStr",
            "⚠️ Ricarica $kind interrotta$socStr",
            "⚠️ Carregamento $kind interrompido$socStr",
        )
        val body = tr(
            "El cable sigue conectado en tu ${spec.family}, pero el flujo se ha detenido antes del objetivo.",
            "The cable is still plugged into your ${spec.family}, but charging stopped unexpectedly.",
            "Das Kabel steckt noch in deinem ${spec.family}, aber der Ladevorgang wurde gestoppt.",
            "Il cavo è ancora collegato alla tua ${spec.family}, ma la ricarica si è interrotta.",
            "O cabo continua ligado ao teu ${spec.family}, mas o carregamento parou antes do esperado.",
        )

        val refreshIntent = Intent(ctx, ChargingMonitorReceiver::class.java).apply {
            action = ChargingMonitorReceiver.ACTION_REFRESH_NOW
        }
        val refreshPending = PendingIntent.getBroadcast(
            ctx,
            RC_ACT_CHG_REFRESH,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ALERT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx))
            .addAction(0, tr("🔄 Actualizar", "🔄 Refresh", "🔄 Aktualisieren", "🔄 Aggiorna", "🔄 Atualizar"), refreshPending)

        if (CompanionCarOrders.isCableSupported(ctx) && CompanionCloud.canSendOrders(ctx)) {
            builder.addAction(
                0,
                tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
                CompanionCarOrders.tapOrderPending(ctx, "cable", RC_ACT_CHG_CABLE),
            )
        }
        runCatching { nm.notify(NOTIF_ID_CHARGE_INTERRUPTED, builder.build()) }
    }

    private fun postClimateLeftOnNotification(
        ctx: Context,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        eval: ClimateLeftOnEval,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val socStr = if (eval.socPct.isNaN()) "" else " (${eval.socPct.roundToInt()} %)"
        val title = tr(
            "❄️ Clima activo sin cable · ${spec.family}$socStr",
            "❄️ Climate running unplugged · ${spec.family}$socStr",
            "❄️ Klima ohne Kabel aktiv · ${spec.family}$socStr",
            "❄️ Clima attivo senza cavo · ${spec.family}$socStr",
            "❄️ Clima ligado sem cabo · ${spec.family}$socStr",
        )
        val body = if (eval.immediate) {
            tr(
                "El climatizador está consumiendo batería desenchufado con menos del 25 %. Apágalo para conservar autonomía.",
                "Climate is draining battery unplugged below 25%. Turn it off to save range.",
                "Die Klimaanlage entlädt den Akku unter 25 % ohne Kabel.",
                "Il clima sta scaricando la batteria sotto il 25 % senza cavo.",
                "O ar condicionado está a gastar bateria abaixo de 25 % sem cabo.",
            )
        } else {
            tr(
                "El climatizador lleva encendido más de 15 minutos con el coche aparcado y desenchufado.",
                "Climate has been running for over 15 minutes while parked and unplugged.",
                "Die Klimaanlage läuft seit über 15 Minuten geparkt und ohne Kabel.",
                "Il clima è acceso da oltre 15 minuti ad auto parcheggiata e scollegata.",
                "O ar condicionado está ligado há mais de 15 minutos parado e sem cabo.",
            )
        }

        val builder = NotificationCompat.Builder(ctx, CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_WARN)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx))

        if (CompanionCloud.canSendOrders(ctx)) {
            builder.addAction(
                0,
                tr("⛔ Apagar clima", "⛔ Climate off", "⛔ Klima aus", "⛔ Spegni clima", "⛔ Desligar clima"),
                CompanionCarOrders.tapOrderPending(ctx, "climate_off", RC_ACT_CLIMATE_OFF),
            )
        }
        runCatching { nm.notify(NOTIF_ID_CLIMATE_LEFT_ON, builder.build()) }
    }

    private fun postLowReserveNotification(
        ctx: Context,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        socPct: Double,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val pct = socPct.roundToInt()
        val title = tr(
            "🪫 Batería baja aparcado · ${spec.family} ($pct %)",
            "🪫 Low battery while parked · ${spec.family} ($pct%)",
            "🪫 Niedriger Akkustand · ${spec.family} ($pct %)",
            "🪫 Batteria bassa in sosta · ${spec.family} ($pct%)",
            "🪫 Bateria baixa estacionado · ${spec.family} ($pct %)",
        )
        val body = tr(
            "Tu ${spec.family} está al $pct % desenchufado. Conviene cargarlo pronto para evitar que baje más en reposo.",
            "Your ${spec.family} is at $pct% unplugged. Consider plugging in soon.",
            "Dein ${spec.family} steht ohne Kabel bei $pct %. Bald nachladen.",
            "La tua ${spec.family} è al $pct% scollegata. Meglio ricaricarla presto.",
            "O teu ${spec.family} está a $pct % sem cabo. Convém carregar em breve.",
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ALERT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx))
        runCatching { nm.notify(NOTIF_ID_LOW_RESERVE, builder.build()) }
    }

    private fun openCarPending(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(ctx, RC_OPEN_APP, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelNotification(ctx: Context, id: Int) {
        runCatching {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return@runCatching
            if (nm.activeNotifications.any { it.id == id }) {
                nm.cancel(id)
            }
        }
    }

    private fun hasPostPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL_VEHICLE_SAFETY,
            tr(
                "Seguridad y descuidos del coche",
                "Vehicle safety & oversight alerts",
                "Fahrzeug-Sicherheitshinweise",
                "Avvisi sicurezza auto",
                "Alertas de segurança do carro",
            ),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = tr(
                "Avisos de puertas/ventanillas abiertas, carga interrumpida, clima olvidado y batería baja",
                "Alerts for unlocked/open car, interrupted charging, climate left on and low battery",
                "Warnungen bei offenem Fahrzeug, Ladeabbruch, aktiver Klimaanlage und niedrigem Akku",
                "Avvisi per auto aperta, ricarica interrotta, clima acceso e batteria bassa",
                "Alertas de carro aberto, carregamento interrompido, clima ligado e bateria baixa",
            )
        }
        nm.createNotificationChannel(ch)
    }
}
