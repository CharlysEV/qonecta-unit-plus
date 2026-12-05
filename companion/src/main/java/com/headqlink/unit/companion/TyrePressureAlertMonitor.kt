package com.headqlink.unit.companion

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.CompanionCloud
import java.util.Locale

/**
 * Monitor y alerta móvil cuando alguna rueda baja por debajo de la presión recomendada en frío
 * o cuando el TPMS del vehículo marca aviso. Evita spam con firma de ruedas + enfriamiento de 6 h
 * y vuelve a alertar al instante si aparece otra rueda afectada o tras recuperarse y volver a caer.
 */
object TyrePressureAlertMonitor {

    private const val PREFS = "qc_tyre_monitor"
    private const val K_LAST_SIG = "last_sig"
    private const val K_LAST_MS = "last_ms"

    const val CHANNEL_TYRE_ALERTS = "tyre_pressure_alerts"
    private const val NOTIF_ID_TYRE_LOW = 4151
    private const val RC_OPEN_CAR_TYRES = 4152
    private const val COLOR_WARN = 0xFFFFB547.toInt()
    private const val COOLDOWN_MS = 6L * 3600_000L

    @Volatile
    private var initialized = false

    data class WheelIssue(
        val index: Int,
        val bar: Double,
        val recommendedBar: Double,
        val tpmsAlert: Boolean,
        val isLow: Boolean,
    )

    data class AlertEval(
        val issues: List<WheelIssue>,
        val signature: String,
    )

    internal fun evaluate(
        vin: String,
        cd: CompanionCloud.CarData?,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
    ): AlertEval {
        if (cd == null) return AlertEval(emptyList(), "")
        val issues = ArrayList<WheelIssue>(4)
        for (i in 0..3) {
            val bar = cd.tyreBars.getOrNull(i) ?: Double.NaN
            val tpmsAlert = cd.tyreWarn.getOrNull(i) == true
            val isLow = !bar.isNaN() && spec.tyreDeviationState(bar, i) < 0
            if (isLow || tpmsAlert) {
                issues += WheelIssue(
                    index = i,
                    bar = bar,
                    recommendedBar = spec.recommendedTyreBar(i),
                    tpmsAlert = tpmsAlert,
                    isLow = isLow,
                )
            }
        }
        val sig = if (issues.isEmpty()) {
            ""
        } else {
            val scope = vin.trim().ifBlank { "default" }
            "$scope|${issues.joinToString(",") { it.index.toString() }}"
        }
        return AlertEval(issues, sig)
    }

    internal fun shouldNotify(
        prevSig: String,
        prevNotifiedMs: Long,
        newSig: String,
        nowMs: Long,
        cooldownMs: Long = COOLDOWN_MS,
    ): Boolean {
        if (newSig.isEmpty()) return false
        if (newSig != prevSig) return true
        if (prevNotifiedMs <= 0L) return true
        return (nowMs - prevNotifiedMs) >= cooldownMs
    }

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        if (initialized) return
        initialized = true
        CompanionI18n.init(app)
        ensureChannel(app)
        CompanionCloud.addListener { snap ->
            onStateUpdated(app, snap.data)
        }
        onStateUpdated(app, CompanionCloud.current.data)
    }

    fun onStateUpdated(ctx: Context, cd: CompanionCloud.CarData?) {
        val app = ctx.applicationContext
        CompanionI18n.init(app)
        val prefs = CompanionPrefs(app)
        if (!prefs.tyreAlertNotificationsEnabled) {
            cancelNotification(app)
            return
        }

        val cloudStore = runCatching { CarCloudStore(app) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(
            prefs.vehicleProfileId,
            cloudStore?.carType(),
            cloudStore?.profile(),
        )
        val vin = runCatching { CompanionCloud.activeVin(app) }.getOrDefault("")
        val eval = evaluate(vin, cd, spec)

        if (eval.issues.isEmpty()) {
            cancelNotification(app)
            clearSavedSignature(app)
            return
        }

        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prevSig = p.getString(K_LAST_SIG, "") ?: ""
        val prevMs = p.getLong(K_LAST_MS, 0L)
        val nowMs = System.currentTimeMillis()
        if (!shouldNotify(prevSig, prevMs, eval.signature, nowMs)) return
        if (!hasPostPermission(app)) return

        ensureChannel(app)
        p.edit().putString(K_LAST_SIG, eval.signature).putLong(K_LAST_MS, nowMs).apply()
        postLowTyreNotification(app, spec, eval.issues)
    }

    private fun cancelNotification(ctx: Context) {
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID_TYRE_LOW)
        }
    }

    private fun clearSavedSignature(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(K_LAST_SIG)
            .apply()
    }

    private fun hasPostPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL_TYRE_ALERTS,
            tr(
                "Avisos de presión de neumáticos",
                "Tyre pressure alerts",
                "Reifendruck-Warnungen",
                "Avvisi pressione pneumatici",
                "Alertas de pressão dos pneus",
            ),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = tr(
                "Avisa cuando alguna rueda baja de su presión recomendada en frío o el TPMS marca alerta",
                "Notifies when any tyre drops below recommended cold pressure or triggers a TPMS alert",
                "Benachrichtigt bei zu niedrigem Reifendruck oder TPMS-Warnung",
                "Avvisa quando uno pneumatico scende sotto la pressione consigliata o il TPMS segnala anomalia",
                "Avisa quando algum pneu baixa da pressão recomendada a frio ou o TPMS dá alerta",
            )
        }
        nm.createNotificationChannel(ch)
    }

    private fun postLowTyreNotification(
        ctx: Context,
        spec: LeapmotorVehicleCatalog.VehicleSpec,
        issues: List<WheelIssue>,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val wheelTags = arrayOf(
            tr("Del. izq.", "Front left", "Vorne links", "Ant. sin.", "Diant. esq."),
            tr("Del. der.", "Front right", "Vorne rechts", "Ant. des.", "Diant. dir."),
            tr("Tras. izq.", "Rear left", "Hinten links", "Post. sin.", "Tras. esq."),
            tr("Tras. der.", "Rear right", "Hinten rechts", "Post. des.", "Tras. dir."),
        )

        val details = issues.joinToString("\n") { w ->
            val name = wheelTags.getOrElse(w.index) { "R${w.index + 1}" }
            val actual = if (w.bar.isNaN()) "—" else String.format(Locale.getDefault(), "%.2f bar", w.bar)
            val rec = String.format(Locale.getDefault(), "%.1f bar", w.recommendedBar)
            tr(
                "• $name: $actual (rec. en frío $rec)",
                "• $name: $actual (cold target $rec)",
                "• $name: $actual (Soll kalt $rec)",
                "• $name: $actual (cons. a freddo $rec)",
                "• $name: $actual (rec. a frio $rec)",
            )
        }

        val first = issues.first()
        val firstName = wheelTags.getOrElse(first.index) { "R${first.index + 1}" }
        val summary = if (issues.size == 1) {
            val actual = if (first.bar.isNaN()) "TPMS" else String.format(Locale.getDefault(), "%.2f bar", first.bar)
            val rec = String.format(Locale.getDefault(), "%.1f bar", first.recommendedBar)
            tr(
                "$firstName a $actual (recomendado $rec)",
                "$firstName at $actual (target $rec)",
                "$firstName bei $actual (Soll $rec)",
                "$firstName a $actual (consigliato $rec)",
                "$firstName a $actual (recomendado $rec)",
            )
        } else {
            tr(
                "${issues.size} neumáticos por revisar (${spec.family})",
                "${issues.size} tyres need attention (${spec.family})",
                "${issues.size} Reifen prüfen (${spec.family})",
                "${issues.size} pneumatici da controllare (${spec.family})",
                "${issues.size} pneus a verificar (${spec.family})",
            )
        }

        val title = tr(
            "⚠️ Presión baja de neumáticos · ${spec.family}",
            "⚠️ Low tyre pressure · ${spec.family}",
            "⚠️ Niedriger Reifendruck · ${spec.family}",
            "⚠️ Pressione pneumatici bassa · ${spec.family}",
            "⚠️ Pressão baixa nos pneus · ${spec.family}",
        )
        val note = tr(
            "Revisa y ajusta en frío según la pegatina del pilar B.",
            "Check and top up cold tyres per your B-pillar sticker.",
            "Kalt prüfen und laut B-Säulen-Aufkleber korrigieren.",
            "Controlla e ripristina a freddo secondo l'adesivo sul montante B.",
            "Verifica e ajusta a frio segundo o autocolante do pilar B.",
        )

        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            ctx,
            RC_OPEN_CAR_TYRES,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_TYRE_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_WARN)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$details\n$note"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openPending)

        runCatching { nm.notify(NOTIF_ID_TYRE_LOW, builder.build()) }
    }
}
