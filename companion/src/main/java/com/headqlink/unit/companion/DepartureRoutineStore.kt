package com.headqlink.unit.companion

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.headqlink.unit.companion.CompanionI18n.tr
import com.headqlink.unit.companion.cloud.CarCloudStore
import com.headqlink.unit.companion.cloud.CompanionCloud
import com.headqlink.unit.companion.widget.CompanionCarOrders
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Rutina de salida programable: dispara un recordatorio 15 min antes de la hora configurada
 * con estado actual de batería/habitáculo y botones directos «❄️ Clima» y «🌫️ Desempañar».
 */
object DepartureRoutineStore {

    private const val PREFS = "qc_departure_routine"
    private const val K_ENABLED = "enabled"
    private const val K_HOUR = "hour"
    private const val K_MINUTE = "minute"
    private const val K_WEEKDAYS = "weekdays_only"

    const val ACTION_DEPARTURE_ROUTINE = "com.headqlink.unit.companion.DEPARTURE_ROUTINE"
    private const val RC_ALARM = 4184
    private const val RC_OPEN_APP = 4186
    private const val RC_ACT_CLIMATE = 4187
    private const val RC_ACT_DEFROST = 4188
    private const val NOTIF_ID_DEPARTURE = 4185
    private const val COLOR_ACCENT = 0xFF00E5C7.toInt()
    private const val LEAD_MIN = 15

    data class DepartureRoutine(
        val enabled: Boolean,
        val hour: Int,
        val minute: Int,
        val weekdaysOnly: Boolean,
    )

    internal fun nextTriggerAtMs(
        routine: DepartureRoutine,
        nowMs: Long,
        tz: TimeZone = TimeZone.getDefault(),
    ): Long {
        if (!routine.enabled) return 0L
        val h = routine.hour.coerceIn(0, 23)
        val m = routine.minute.coerceIn(0, 59)
        for (dayOffset in 0..8) {
            val cal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMs
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, dayOffset)
                set(Calendar.HOUR_OF_DAY, h)
                set(Calendar.MINUTE, m)
                add(Calendar.MINUTE, -LEAD_MIN)
            }
            if (cal.timeInMillis <= nowMs + 15_000L) continue
            // El día de salida es el día correspondiente a hour:minute (antes de restar LEAD_MIN si fuera 00:05, pero usamos día de salida real)
            val depCal = Calendar.getInstance(tz).apply {
                timeInMillis = cal.timeInMillis + LEAD_MIN * 60_000L
            }
            val dow = depCal.get(Calendar.DAY_OF_WEEK)
            if (routine.weekdaysOnly && (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY)) continue
            return cal.timeInMillis
        }
        return 0L
    }

    fun load(ctx: Context): DepartureRoutine {
        val sp = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return DepartureRoutine(
            enabled = sp.getBoolean(K_ENABLED, false),
            hour = sp.getInt(K_HOUR, 7).coerceIn(0, 23),
            minute = sp.getInt(K_MINUTE, 45).coerceIn(0, 59),
            weekdaysOnly = sp.getBoolean(K_WEEKDAYS, true),
        )
    }

    fun save(ctx: Context, routine: DepartureRoutine) {
        val app = ctx.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(K_ENABLED, routine.enabled)
            .putInt(K_HOUR, routine.hour.coerceIn(0, 23))
            .putInt(K_MINUTE, routine.minute.coerceIn(0, 59))
            .putBoolean(K_WEEKDAYS, routine.weekdaysOnly)
            .apply()
        scheduleNext(app)
    }

    fun scheduleNext(ctx: Context) {
        val app = ctx.applicationContext
        val routine = load(app)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmPending(app)
        runCatching { am.cancel(pi) }
        val nextMs = nextTriggerAtMs(routine, System.currentTimeMillis())
        if (nextMs <= 0L) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMs, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, nextMs, pi)
            }
        }
    }

    private fun alarmPending(ctx: Context): PendingIntent {
        val i = Intent(ctx, DepartureRoutineReceiver::class.java).setAction(ACTION_DEPARTURE_ROUTINE)
        return PendingIntent.getBroadcast(
            ctx,
            RC_ALARM,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Text of the reminder when the car's battery or cabin temperature is known, all of it in the app's language (#223). */
    internal fun bodyWithCarData(family: String, metaParts: List<String>): String {
        val data = metaParts.joinToString(" · ")
        return tr(
            "$family: $data. Toca para encender el clima o desempañar.",
            "$family: $data. Tap to start climate or defrost.",
            "$family: $data. Tippe, um Klima oder Entfrosten zu starten.",
            "$family: $data. Tocca per avviare il clima o lo sbrinamento.",
            "$family: $data. Toca para ligar o clima ou o desembaciamento.",
            "$family：$data。点按即可打开空调或除雾。",
        )
    }

    internal fun onAlarmFired(ctx: Context) {
        val app = ctx.applicationContext
        CompanionI18n.init(app)
        CompanionCloud.init(app)
        scheduleNext(app)
        val routine = load(app)
        if (!routine.enabled) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val prefs = CompanionPrefs(app)
        val cloudStore = runCatching { CarCloudStore(app) }.getOrNull()
        val spec = LeapmotorVehicleCatalog.resolveEffective(prefs.vehicleProfileId, cloudStore?.carType(), cloudStore?.profile())
        val cd = CompanionCloud.current.data

        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                VehicleSafetyAlertMonitor.CHANNEL_VEHICLE_SAFETY,
                tr("Seguridad y descuidos del coche", "Vehicle safety & oversight alerts", "Fahrzeug-Sicherheitshinweise", "Avvisi sicurezza auto", "Alertas de segurança do carro"),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )

        val timeStr = String.format(Locale.getDefault(), "%02d:%02d", routine.hour, routine.minute)
        val title = tr(
            "⏰ Salida a las $timeStr · ¿Pre-climatizar?",
            "⏰ Leaving at $timeStr · Pre-climate?",
            "⏰ Abfahrt $timeStr · Vorklimatisieren?",
            "⏰ Partenza alle $timeStr · Pre-climatizzare?",
            "⏰ Saída às $timeStr · Pré-climatizar?",
            "⏰ $timeStr 出发 · 提前开空调？",
        )
        val metaParts = ArrayList<String>(2)
        if (cd != null && !cd.socPct.isNaN()) metaParts += "SoC ${cd.socPct.roundToInt()} %"
        if (cd != null && !cd.interiorTempC.isNaN()) {
            metaParts += tr("Interior ${cd.interiorTempC.roundToInt()} °C", "Cabin ${cd.interiorTempC.roundToInt()}°C", "Innen ${cd.interiorTempC.roundToInt()} °C", "Interno ${cd.interiorTempC.roundToInt()} °C", "Habitáculo ${cd.interiorTempC.roundToInt()} °C", "车内 ${cd.interiorTempC.roundToInt()} °C")
        }
        val body = if (metaParts.isNotEmpty()) {
            bodyWithCarData(spec.family, metaParts)
        } else {
            tr(
                "Activa la climatización o desempañado de tu ${spec.family} antes de salir.",
                "Start cabin climate or defrost for your ${spec.family} before leaving.",
                "Starte Klima oder Entfrosten vor der Abfahrt.",
                "Attiva clima o sbrinamento prima di partire.",
                "Liga o clima ou desembaciamento antes de sair.",
                "出发前为 ${spec.family} 打开空调或除雾。",
            )
        }

        val openPending = PendingIntent.getActivity(
            app,
            RC_OPEN_APP,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(app, VehicleSafetyAlertMonitor.CHANNEL_VEHICLE_SAFETY)
            .setSmallIcon(R.drawable.ic_stat_charge)
            .setColor(COLOR_ACCENT)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openPending)

        if (CompanionCloud.canSendOrders(app)) {
            builder.addAction(
                0,
                tr("❄️ Clima", "❄️ Climate", "❄️ Klima", "❄️ Clima", "❄️ Clima", "❄️ 空调"),
                CompanionCarOrders.tapOrderPending(app, "climate", RC_ACT_CLIMATE),
            )
            builder.addAction(
                0,
                tr("🌫️ Desempañar", "🌫️ Defrost", "🌫️ Entfrosten", "🌫️ Sbrina", "🌫️ Desembaciar", "🌫️ 除雾"),
                CompanionCarOrders.tapOrderPending(app, "defrost", RC_ACT_DEFROST),
            )
        }
        runCatching { nm.notify(NOTIF_ID_DEPARTURE, builder.build()) }
    }
}

class DepartureRoutineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DepartureRoutineStore.ACTION_DEPARTURE_ROUTINE) return
        DepartureRoutineStore.onAlarmFired(context)
    }
}
