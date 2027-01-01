package com.headqlink.unit.companion

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionWidgetUpdater
import com.headqlink.unit.companion.widget.CompanionCarOrders
import com.headqlink.unit.companion.widget.WidgetActionActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Monitor y notificación en tiempo real de la carga del coche:
 * - Canales `charging_live` (IMPORTANCE_LOW con barra de progreso, kW y ETA) y `charging_events` (fin de carga).
 * - Botones directos de acción en la notificación: 🔄 Actualizar y 🔌 Soltar cable.
 * - Programa sondeos adaptativos (45 s en CC, 90 s en CA, 5 min en espera) mediante AlarmManager + JobScheduler 15 min.
 */
object ChargingLiveMonitor {

    private const val PREFS = "qc_charge_monitor"
    private const val K_LAST_PHASE = "last_phase"

    const val CHANNEL_LIVE = "charging_live"
    const val CHANNEL_EVENTS = "charging_events"

    private const val NOTIF_ID_LIVE = 4101
    private const val NOTIF_ID_DONE = 4102
    private const val NOTIF_ID_TARGET_SOON = 4103
    private const val NOTIF_ID_TARGET_REACHED = 4104
    private const val JOB_ID_CHECK = 4110
    private const val RC_ALARM_POLL = 4120
    private const val RC_ACT_REFRESH = 4121
    private const val RC_ACT_CABLE = 4122
    private const val RC_OPEN_CAR = 4123
    private const val RC_ACT_CABLE_DONE = 4124
    private const val RC_OPEN_CAR_DONE = 4125
    private const val RC_OPEN_TARGET_SOON = 4126
    private const val RC_OPEN_TARGET_DONE = 4127
    private const val RC_ACT_CABLE_TARGET = 4128

    private const val COLOR_ACCENT = 0xFF00E5C7.toInt()
    private const val JOB_INTERVAL_MS = 15L * 60_000L

    @Volatile
    private var initialized = false

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        if (initialized) return
        initialized = true
        CompanionI18n.init(app)
        ensureChannels(app)
        CompanionCloud.addListener { snap ->
            onStateUpdated(app, snap.data, UnitTelemetry.current)
        }
        UnitTelemetry.addListener { unit ->
            onStateUpdated(app, CompanionCloud.current.data, unit)
        }
        syncJobSchedule(app)
        onStateUpdated(app, CompanionCloud.current.data, UnitTelemetry.current)
    }

    fun onStateUpdated(
        ctx: Context,
        cd: CompanionCloud.CarData?,
        unit: UnitTelemetry.Data?,
    ) {
        val app = ctx.applicationContext
        CompanionI18n.init(app)
        val prefs = CompanionPrefs(app)
        val state = ChargingUiFormatter.resolve(cd, unit)
        val targetEval = ChargeSessionJournal.onChargingState(app, state)

        if (state.phase == ChargingUiFormatter.Phase.UNPLUGGED) {
            cancelTargetNotifications(app)
        } else if (prefs.chargeTargetAlertEnabled) {
            if (targetEval.notifySoon) {
                postTargetSoonNotification(app, state, prefs.chargeTargetPct, targetEval.etaMinToTarget)
            }
            if (targetEval.notifyReached) {
                cancelNotification(app, NOTIF_ID_TARGET_SOON)
                postTargetReachedNotification(app, state, prefs.chargeTargetPct)
            }
        }

        if (!prefs.chargeNotificationsEnabled) {
            cancelAllMonitoring(app)
            saveLastPhase(app, ChargingUiFormatter.Phase.UNPLUGGED)
            return
        }

        syncJobSchedule(app)
        val prevPhase = readLastPhase(app)
        val action = ChargingUiFormatter.evaluateTransition(prevPhase, state.phase)
        saveLastPhase(app, state.phase)

        when (action) {
            ChargingUiFormatter.TransitionAction.SHOW_LIVE,
            ChargingUiFormatter.TransitionAction.SHOW_PAUSED -> {
                postLiveNotification(app, state)
            }
            ChargingUiFormatter.TransitionAction.NOTIFY_COMPLETED -> {
                cancelLiveNotification(app)
                postCompletedNotification(app, state)
            }
            ChargingUiFormatter.TransitionAction.CANCEL_LIVE -> {
                cancelLiveNotification(app)
            }
            ChargingUiFormatter.TransitionAction.NONE -> {
                // Sin cambios activos
            }
        }

        val nextDelay = if (CompanionCloud.unitIsMaster) 0L else ChargingUiFormatter.nextPollDelayMs(state.phase)
        scheduleFastAlarm(app, nextDelay)
    }

    fun syncJobSchedule(ctx: Context) {
        val app = ctx.applicationContext
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        val prefs = CompanionPrefs(app)
        // The home screen widget needs the reading too, alerts or not.
        val enabled = prefs.anyBackgroundAlertEnabled || CompanionWidgetUpdater.hasWidgets(app)
        val hasSession = CompanionCloud.canPollStatus(app)

        if (!enabled || !hasSession) {
            runCatching { js.cancel(JOB_ID_CHECK) }
            return
        }

        val alreadyScheduled = js.allPendingJobs.any { it.id == JOB_ID_CHECK }
        if (alreadyScheduled) return

        val info = JobInfo.Builder(JOB_ID_CHECK, ComponentName(app, ChargeCheckJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(JOB_INTERVAL_MS)
            .setPersisted(true)
            .build()
        runCatching { js.schedule(info) }
    }

    private fun cancelAllMonitoring(ctx: Context) {
        cancelLiveNotification(ctx)
        scheduleFastAlarm(ctx, 0L)
        if (!CompanionPrefs(ctx).anyBackgroundAlertEnabled && !CompanionWidgetUpdater.hasWidgets(ctx)) {
            runCatching { ctx.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID_CHECK) }
        }
    }

    private fun cancelLiveNotification(ctx: Context) {
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID_LIVE)
        }
    }

    private fun hasPostPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val liveChannel = NotificationChannel(
            CHANNEL_LIVE,
            tr(
                "Carga del coche en tiempo real",
                "Live car charging",
                "Echtzeit-Ladeanzeige",
                "Ricarica auto in tempo reale",
                "Carregamento do carro em direto",
            ),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val eventsChannel = NotificationChannel(
            CHANNEL_EVENTS,
            tr(
                "Avisos de carga completada",
                "Charging completed alerts",
                "Ladeende-Benachrichtigungen",
                "Avvisi di fine ricarica",
                "Alertas de fim de carregamento",
            ),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(eventsChannel)
    }

    private fun postLiveNotification(ctx: Context, s: ChargingUiFormatter.ChargingViewState) {
        if (!hasPostPermission(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        val socText = if (!s.socPct.isNaN()) "${s.socPct.roundToInt()}%" else ""
        val kwText = ChargingUiFormatter.formatPowerKw(s.powerKw)
        val titleParts = ArrayList<String>()
        titleParts += when (s.phase) {
            ChargingUiFormatter.Phase.CHARGING_DC -> tr(
                "⚡ Cargando CC",
                "⚡ DC Charging",
                "⚡ DC-Laden",
                "⚡ Ricarica DC",
                "⚡ Carregamento CC",
            )
            ChargingUiFormatter.Phase.CHARGING_AC -> tr(
                "⚡ Cargando CA",
                "⚡ AC Charging",
                "⚡ AC-Laden",
                "⚡ Ricarica CA",
                "⚡ Carregamento CA",
            )
            else -> tr(
                "🔌 Cable conectado",
                "🔌 Cable plugged in",
                "🔌 Kabel angesteckt",
                "🔌 Cavo collegato",
                "🔌 Cabo ligado",
            )
        }
        if (kwText.isNotEmpty()) titleParts += kwText
        if (socText.isNotEmpty()) titleParts += socText
        val title = titleParts.joinToString(" · ")

        val lineParts = ArrayList<String>()
        if (!s.rangeKm.isNaN()) lineParts += CompanionUnits.distText(s.rangeKm)
        val dur = ChargingUiFormatter.formatDurationMin(s.remainMin)
        val eta = ChargingUiFormatter.formatEtaClock(s.remainMin, System.currentTimeMillis())
        if (dur.isNotEmpty()) {
            lineParts += if (eta.isNotEmpty()) {
                tr(
                    "$dur restantes (~$eta)",
                    "$dur left (~$eta)",
                    "noch $dur (~$eta)",
                    "$dur rimanenti (~$eta)",
                    "$dur restantes (~$eta)",
                )
            } else {
                tr("$dur restantes", "$dur left", "noch $dur", "$dur rimanenti", "$dur restantes")
            }
        } else if (s.phase == ChargingUiFormatter.Phase.PLUGGED_PAUSED) {
            lineParts += tr(
                "En espera / sin flujo activo",
                "Waiting / paused",
                "Wartend / pausiert",
                "In attesa / in pausa",
                "Em espera / em pausa",
            )
        }
        val summaryLine = lineParts.joinToString(" · ").ifBlank { "Leapmotor C10" }

        val detailExtra = ArrayList<String>()
        val va = ChargingUiFormatter.formatVoltsAmps(s.voltageV, s.currentA)
        if (va.isNotEmpty()) detailExtra += va
        if (!s.minBatteryTempC.isNaN()) {
            val t = String.format(Locale.getDefault(), "%.0f °C", s.minBatteryTempC)
            detailExtra += tr("Bat HV $t", "HV Bat $t", "HV-Bat $t", "Bat HV $t", "Bat HV $t")
        }
        val updateTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(
            Date(s.updatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()),
        )
        detailExtra += tr("Act. $updateTime", "Upd. $updateTime", "Akt. $updateTime", "Agg. $updateTime", "Atu. $updateTime")
        val bigText = if (detailExtra.isNotEmpty()) {
            "$summaryLine\n${detailExtra.joinToString(" · ")}"
        } else {
            summaryLine
        }

        val builder = NotificationCompat.Builder(ctx, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ACCENT)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setOngoing(s.isCharging)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openCarPending(ctx, RC_OPEN_CAR))
            .addAction(
                0,
                tr("🔄 Actualizar", "🔄 Refresh", "🔄 Aktualisieren", "🔄 Aggiorna", "🔄 Atualizar"),
                refreshPending(ctx),
            )

        if (!s.socPct.isNaN()) {
            builder.setProgress(100, s.socPct.roundToInt().coerceIn(0, 100), false)
        }

        if (CompanionCarOrders.isCableSupported(ctx) && CompanionCloud.canSendOrders(ctx)) {
            builder.addAction(
                0,
                tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
                CompanionCarOrders.tapOrderPending(ctx, "cable", RC_ACT_CABLE),
            )
        }

        runCatching { nm.notify(NOTIF_ID_LIVE, builder.build()) }
    }

    private fun postCompletedNotification(ctx: Context, s: ChargingUiFormatter.ChargingViewState) {
        if (!hasPostPermission(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        val socText = if (!s.socPct.isNaN()) "${s.socPct.roundToInt()}%" else "100%"
        val rangeText = if (!s.rangeKm.isNaN()) " (${CompanionUnits.distText(s.rangeKm)})" else ""
        val title = tr(
            "✅ Carga completada · $socText$rangeText",
            "✅ Charging complete · $socText$rangeText",
            "✅ Ladevorgang beendet · $socText$rangeText",
            "✅ Ricarica completata · $socText$rangeText",
            "✅ Carregamento concluído · $socText$rangeText",
        )
        val body = tr(
            "Tu Leapmotor C10 ha finalizado la carga. Puedes desbloquear el cable directamente desde aquí.",
            "Your Leapmotor C10 finished charging. You can unlock the charging cable right here.",
            "Dein Leapmotor C10 ist fertig geladen. Du kannst das Ladekabel direkt hier entriegeln.",
            "La tua Leapmotor C10 ha terminato la ricarica. Puoi sbloccare il cavo direttamente da qui.",
            "O teu Leapmotor C10 terminou de carregar. Podes libertar o cabo diretamente aqui.",
        )

        val builder = NotificationCompat.Builder(ctx, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ACCENT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx, RC_OPEN_CAR_DONE))

        if (CompanionCarOrders.isCableSupported(ctx) && CompanionCloud.canSendOrders(ctx)) {
            builder.addAction(
                0,
                tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
                CompanionCarOrders.tapOrderPending(ctx, "cable", RC_ACT_CABLE_DONE),
            )
        }

        runCatching { nm.notify(NOTIF_ID_DONE, builder.build()) }
    }

    private fun postTargetSoonNotification(
        ctx: Context,
        s: ChargingUiFormatter.ChargingViewState,
        targetPct: Int,
        etaMin: Int,
    ) {
        if (!hasPostPermission(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val cur = if (s.socPct.isNaN()) "" else "${s.socPct.roundToInt()}% · "
        val title = tr(
            "⏳ Faltan ~$etaMin min para el $targetPct %",
            "⏳ ~$etaMin min to $targetPct% target",
            "⏳ Noch ~$etaMin Min. bis $targetPct %",
            "⏳ ~$etaMin min al target $targetPct%",
            "⏳ ~$etaMin min até aos $targetPct %",
        )
        val body = tr(
            "Batería actual ${cur}cargando. Prepárate para desconectar si estás en cargador público.",
            "Battery at ${cur}charging. Get ready to unplug if you are at a public charger.",
            "Aktuell ${cur}lädt. Bereit machen zum Abstecken am öffentlichen Lader.",
            "Batteria al ${cur}in carica. Preparati a scollegare se sei a una colonnina pubblica.",
            "Bateria a ${cur}a carregar. Prepara-te para desligar em carregador público.",
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ACCENT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx, RC_OPEN_TARGET_SOON))
        runCatching { nm.notify(NOTIF_ID_TARGET_SOON, builder.build()) }
    }

    private fun postTargetReachedNotification(
        ctx: Context,
        s: ChargingUiFormatter.ChargingViewState,
        targetPct: Int,
    ) {
        if (!hasPostPermission(ctx)) return
        ensureChannels(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val socStr = if (s.socPct.isNaN()) "$targetPct %" else "${s.socPct.roundToInt()} %"
        val title = tr(
            "🎯 Objetivo alcanzado ($socStr / $targetPct %)",
            "🎯 Charge target reached ($socStr / $targetPct%)",
            "🎯 Ladeziel erreicht ($socStr / $targetPct %)",
            "🎯 Obiettivo raggiunto ($socStr / $targetPct%)",
            "🎯 Objetivo atingido ($socStr / $targetPct %)",
        )
        val body = tr(
            "Tu Leapmotor ha alcanzado tu límite configurado del $targetPct %. Puedes desbloquear el cable aquí.",
            "Your Leapmotor reached your $targetPct% target. You can unlock the charging cable here.",
            "Dein Leapmotor hat dein Ladeziel von $targetPct % erreicht.",
            "La tua Leapmotor ha raggiunto l'obiettivo del $targetPct%. Puoi sbloccare il cavo qui.",
            "O teu Leapmotor atingiu o limite de $targetPct %. Podes libertar o cabo aqui.",
        )
        val builder = NotificationCompat.Builder(ctx, CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ACCENT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openCarPending(ctx, RC_OPEN_TARGET_DONE))
        if (CompanionCarOrders.isCableSupported(ctx) && CompanionCloud.canSendOrders(ctx)) {
            builder.addAction(
                0,
                tr("🔌 Soltar cable", "🔌 Unlock cable", "🔌 Kabel lösen", "🔌 Sblocca cavo", "🔌 Soltar cabo"),
                CompanionCarOrders.tapOrderPending(ctx, "cable", RC_ACT_CABLE_TARGET),
            )
        }
        runCatching { nm.notify(NOTIF_ID_TARGET_REACHED, builder.build()) }
    }

    private fun cancelTargetNotifications(ctx: Context) {
        cancelNotification(ctx, NOTIF_ID_TARGET_SOON)
        cancelNotification(ctx, NOTIF_ID_TARGET_REACHED)
    }

    private fun cancelNotification(ctx: Context, id: Int) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(id) }
    }

    private fun scheduleFastAlarm(ctx: Context, delayMs: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmPending(ctx)
        if (delayMs <= 0L) {
            runCatching { am.cancel(pi) }
            return
        }
        val triggerAt = System.currentTimeMillis() + delayMs
        runCatching {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    private fun alarmPending(ctx: Context): PendingIntent {
        val i = Intent(ctx, ChargingMonitorReceiver::class.java).setAction(ChargingMonitorReceiver.ACTION_POLL_ALARM)
        return PendingIntent.getBroadcast(
            ctx,
            RC_ALARM_POLL,
            i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun refreshPending(ctx: Context): PendingIntent {
        val i = Intent(ctx, ChargingMonitorReceiver::class.java).setAction(ChargingMonitorReceiver.ACTION_REFRESH_NOW)
        return PendingIntent.getBroadcast(
            ctx,
            RC_ACT_REFRESH,
            i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun openCarPending(ctx: Context, rc: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_CAR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            ctx,
            rc,
            i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun readLastPhase(ctx: Context): ChargingUiFormatter.Phase {
        val name = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_LAST_PHASE, null)
        return runCatching {
            if (name.isNullOrBlank()) ChargingUiFormatter.Phase.UNPLUGGED
            else ChargingUiFormatter.Phase.valueOf(name)
        }.getOrDefault(ChargingUiFormatter.Phase.UNPLUGGED)
    }

    private fun saveLastPhase(ctx: Context, phase: ChargingUiFormatter.Phase) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_LAST_PHASE, phase.name).apply()
    }
}
